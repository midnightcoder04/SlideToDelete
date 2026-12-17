package app.slidetodelete.data.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.slidetodelete.MainActivity
import app.slidetodelete.R
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.storage.DeviceStorageRepository
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.ui.components.formatSize
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Optional reminders (all off by default): one periodic WorkManager check, no exact alarms. It only ever posts a
 * notification that opens a screen; it never stages, commits or deletes anything. WorkManager keeps the schedule
 * across reboots and app updates; [ReminderScheduler.sync] also runs on every app start.
 */
@HiltWorker
class ReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val preferences: UserPreferencesRepository,
    private val storage: DeviceStorageRepository,
    private val notifications: ReminderNotifications,
    private val clock: Clock,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val settings = preferences.reminderSettings.first()
        if (!settings.anyEnabled) return Result.success()
        val free = if (settings.lowStorageEnabled) runCatching { storage.read().freeBytes }.getOrNull() else null
        var shown: ReminderKind? = null
        preferences.updateReminderState { state ->
            val decision = ReminderPlanner.decide(settings, state, clock.millis(), clock.zone, free)
            shown = decision.show
            decision.state
        }
        shown?.let { notifications.show(it, free, clock) }
        return Result.success()
    }
}

@Singleton
class ReminderScheduler @Inject constructor(
    private val workManager: WorkManager,
) {
    /** Enqueues the hourly check when any reminder is on, cancels it otherwise. Safe to call on every start. */
    fun sync(settings: ReminderSettings) {
        if (settings.anyEnabled) {
            workManager.enqueueUniquePeriodicWork(
                UNIQUE,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.HOURS, 20, TimeUnit.MINUTES).build(),
            )
        } else {
            workManager.cancelUniqueWork(UNIQUE)
        }
    }

    private companion object {
        const val UNIQUE = "reminders"
    }
}

/** The reminders channel (separate from compression) and the three notifications. */
@Singleton
class ReminderNotifications @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    fun ensureChannel() {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.reminder_channel_name), NotificationManager.IMPORTANCE_LOW)
            .apply { description = context.getString(R.string.reminder_channel_body) }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    fun canPost(): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun show(kind: ReminderKind, freeBytes: Long?, clock: Clock) {
        if (!canPost()) return
        ensureChannel()
        val (title, text, open) = when (kind) {
            ReminderKind.LOW_STORAGE -> Triple(
                context.getString(R.string.reminder_low_title),
                context.getString(R.string.reminder_low_body, formatSize(context.resources, freeBytes ?: 0L)),
                MainActivity.openIntent(context, MainActivity.OPEN_SMART, kind),
            )
            ReminderKind.WEEKLY_SWIPE -> Triple(
                context.getString(R.string.reminder_weekly_title),
                context.getString(R.string.reminder_weekly_body),
                MainActivity.openIntent(context, MainActivity.OPEN_SWIPE, kind),
            )
            ReminderKind.MONTHLY_REVIEW -> {
                val last = Instant.ofEpochMilli(clock.millis()).atZone(clock.zone).toLocalDate().minusMonths(1)
                Triple(
                    context.getString(R.string.reminder_monthly_title),
                    context.getString(R.string.reminder_monthly_body),
                    MainActivity.openIntent(context, MainActivity.OPEN_DECK, kind, DeckId.Month(last.year, last.monthValue).key),
                )
            }
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(
                PendingIntent.getActivity(context, kind.ordinal, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
            .setDeleteIntent(
                PendingIntent.getBroadcast(
                    context,
                    kind.ordinal,
                    Intent(context, ReminderDismissReceiver::class.java).putExtra(EXTRA_KIND, kind.name),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the post: nothing to show.
        }
    }

    companion object {
        const val CHANNEL = "reminders"
        /** One id for every reminder: a new one replaces an old one instead of stacking. */
        const val NOTIFICATION_ID = 6001
        const val EXTRA_KIND = "app.slidetodelete.reminder.KIND"
    }
}

/** A reminder was swiped away. Not exported; only our delete PendingIntent reaches it. */
class ReminderDismissReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun preferences(): UserPreferencesRepository
        fun clock(): Clock
    }

    override fun onReceive(context: Context, intent: Intent) {
        val kind = ReminderKind.entries.firstOrNull { it.name == intent.getStringExtra(ReminderNotifications.EXTRA_KIND) } ?: return
        val deps = EntryPointAccessors.fromApplication(context.applicationContext, Dependencies::class.java)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                deps.preferences().updateReminderState { ReminderPlanner.onDismissed(it, kind, deps.clock().millis()) }
            } finally {
                pending.finish()
            }
        }
    }
}
