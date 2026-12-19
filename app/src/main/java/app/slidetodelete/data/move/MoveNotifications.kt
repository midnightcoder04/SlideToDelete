package app.slidetodelete.data.move

import android.Manifest
import android.app.Notification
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

/** Move notifications: ongoing progress (pause, cancel), paused, finished. Every one opens the Moves screen. */
@Singleton
class MoveNotifications @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val manager = NotificationManagerCompat.from(context)

    fun ensureChannel() {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.move_channel_name), NotificationManager.IMPORTANCE_LOW)
            .apply { description = context.getString(R.string.move_channel_body) }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    fun progress(name: String?, fraction: Float, total: Int): Notification =
        NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_drive_file_move)
            .setContentTitle(context.getString(R.string.move_notification_title))
            .setContentText(
                when {
                    name == null -> context.getString(R.string.move_notification_preparing)
                    total > 1 -> context.getString(R.string.move_notification_item_of, name, NumberFormat.getIntegerInstance().format(total))
                    else -> name
                },
            )
            .setProgress(100, (fraction * 100).roundToInt().coerceIn(0, 100), name == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openMoves())
            .addAction(R.drawable.ic_pause, context.getString(R.string.compress_action_pause), action(ACTION_PAUSE))
            .addAction(R.drawable.ic_close, context.getString(R.string.action_cancel), action(ACTION_CANCEL))
            .build()

    fun updateProgress(name: String, fraction: Float, total: Int) = notify(PROGRESS_ID, progress(name, fraction, total))

    fun showPaused(reason: MovePauseReason) {
        val text = context.getString(
            when (reason) {
                MovePauseReason.NO_SPACE -> R.string.move_paused_no_space
                MovePauseReason.DESTINATION_UNAVAILABLE -> R.string.move_paused_unavailable
                MovePauseReason.NO_DESTINATION -> R.string.move_paused_no_destination
                MovePauseReason.USER -> R.string.move_paused_user
            },
        )
        result(context.getString(R.string.move_notification_paused_title), text)
    }

    /** [moved] files fully moved; [awaiting] media whose phone copies wait for the user's confirmation. */
    fun showFinished(moved: Int, movedBytes: Long, awaiting: Int, awaitingBytes: Long) {
        if (moved == 0 && awaiting == 0) return
        val nf = NumberFormat.getIntegerInstance()
        val parts = buildList {
            if (moved > 0) add(context.resources.getQuantityString(R.plurals.move_notification_moved, moved, nf.format(moved), formatSize(context.resources, movedBytes)))
            if (awaiting > 0) {
                add(context.resources.getQuantityString(R.plurals.move_notification_awaiting, awaiting, nf.format(awaiting), formatSize(context.resources, awaitingBytes)))
            }
        }
        result(context.getString(R.string.move_notification_done_title), parts.joinToString(" "))
    }

    private fun result(title: String, text: String) = notify(
        RESULT_ID,
        NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_drive_file_move)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openMoves())
            .setAutoCancel(true)
            .build(),
    )

    private fun notify(id: Int, notification: Notification) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (allowed) manager.notify(id, notification)
    }

    private fun openMoves(): PendingIntent = PendingIntent.getActivity(
        context,
        MainActivity.OPEN_MOVES.hashCode(),
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_MOVES)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(name: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        name.hashCode(),
        Intent(context, MoveActionReceiver::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val CHANNEL = "moves"
        const val PROGRESS_ID = 5101
        const val RESULT_ID = 5102
        const val ACTION_PAUSE = "app.slidetodelete.move.PAUSE"
        const val ACTION_CANCEL = "app.slidetodelete.move.CANCEL"
    }
}

/** Pause and cancel buttons of the move notification. Not exported; only our PendingIntents reach it. */
class MoveActionReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun moveRepository(): MoveRepository
    }

    override fun onReceive(context: Context, intent: Intent) {
        val repository = EntryPointAccessors.fromApplication(context.applicationContext, Dependencies::class.java).moveRepository()
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                when (intent.action) {
                    MoveNotifications.ACTION_PAUSE -> repository.pause()
                    MoveNotifications.ACTION_CANCEL -> repository.cancel()
                }
            } finally {
                pending.finish()
            }
        }
    }
}
