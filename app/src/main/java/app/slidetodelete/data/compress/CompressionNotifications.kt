package app.slidetodelete.data.compress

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
import app.slidetodelete.MainActivity
import app.slidetodelete.R
import app.slidetodelete.ui.components.formatSize
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.NumberFormat
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** Compression notifications: ongoing progress (with pause and cancel), stopped, and finished. */
@Singleton
class CompressionNotifications @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val manager = NotificationManagerCompat.from(context)

    fun ensureChannel() {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.compress_channel_name), NotificationManager.IMPORTANCE_LOW)
            .apply { description = context.getString(R.string.compress_channel_body) }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    fun progressNotification(name: String?, fraction: Float, total: Int): android.app.Notification =
        NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_compress)
            .setContentTitle(context.getString(R.string.compress_notification_title))
            .setContentText(
                when {
                    name == null -> context.getString(R.string.compress_notification_preparing)
                    total > 1 -> context.getString(R.string.compress_notification_item_of, name, NumberFormat.getIntegerInstance().format(total))
                    else -> name
                },
            )
            .setProgress(100, (fraction * 100).roundToInt().coerceIn(0, 100), name == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp())
            .addAction(R.drawable.ic_pause, context.getString(R.string.compress_action_pause), action(ACTION_PAUSE))
            .addAction(R.drawable.ic_close, context.getString(R.string.action_cancel), action(ACTION_CANCEL))
            .build()

    fun updateProgress(name: String, fraction: Float, total: Int) = notify(PROGRESS_ID, progressNotification(name, fraction, total))

    fun showStopped(lowSpace: Boolean) {
        val text = context.getString(if (lowSpace) R.string.compress_notification_low_space else R.string.compress_notification_paused)
        notify(
            RESULT_ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_compress)
                .setContentTitle(context.getString(R.string.compress_notification_stopped_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .build(),
        )
    }

    fun showFinished(count: Int, savedBytes: Long) {
        val text = context.resources.getQuantityString(
            R.plurals.compress_notification_finished,
            count,
            NumberFormat.getIntegerInstance().format(count),
            formatSize(context.resources, savedBytes),
        )
        notify(
            RESULT_ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_compress)
                .setContentTitle(context.getString(R.string.compress_notification_done_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .build(),
        )
    }

    /**
     * The one summary of a night's auto-shrink: what was shrunk and what to do about the originals ([action]). Tapping
     * it opens the Compress screen (see [AutoShrinkPlanner.originalAction]).
     */
    fun showAutoSummary(count: Int, savedBytes: Long, action: AutoOriginalAction) {
        val nf = NumberFormat.getIntegerInstance()
        val size = formatSize(context.resources, savedBytes)
        val text = when (action) {
            AutoOriginalAction.KEEP -> context.resources.getQuantityString(R.plurals.auto_shrink_summary_kept, count, nf.format(count), size)
            AutoOriginalAction.TRASH_ON_OPEN -> context.resources.getQuantityString(R.plurals.auto_shrink_summary_tap_trash, count, nf.format(count), size)
            AutoOriginalAction.REVIEW -> context.resources.getQuantityString(R.plurals.auto_shrink_summary_review, count, nf.format(count), size)
        }
        notify(
            AUTO_SUMMARY_ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_compress)
                .setContentTitle(context.getString(R.string.auto_shrink_summary_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(openApp(MainActivity.OPEN_COMPRESS_AUTO))
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun notify(id: Int, notification: android.app.Notification) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (allowed) manager.notify(id, notification)
    }

    private fun openApp(open: String = MainActivity.OPEN_COMPRESS): PendingIntent = PendingIntent.getActivity(
        context,
        open.hashCode(),
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, open)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(name: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        name.hashCode(),
        Intent(context, CompressionActionReceiver::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val CHANNEL = "compression"
        const val PROGRESS_ID = 5001
        const val RESULT_ID = 5002
        const val AUTO_SUMMARY_ID = 5003
        const val ACTION_PAUSE = "app.slidetodelete.compress.PAUSE"
        const val ACTION_CANCEL = "app.slidetodelete.compress.CANCEL"
    }
}

/** Pause and cancel buttons of the progress notification. Not exported; only our PendingIntents reach it. */
class CompressionActionReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun compressionRepository(): CompressionRepository
    }

    override fun onReceive(context: Context, intent: Intent) {
        val repository = EntryPointAccessors.fromApplication(context.applicationContext, Dependencies::class.java).compressionRepository()
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                when (intent.action) {
                    CompressionNotifications.ACTION_PAUSE -> repository.pause()
                    CompressionNotifications.ACTION_CANCEL -> repository.cancel()
                }
            } finally {
                pending.finish()
            }
        }
    }
}
