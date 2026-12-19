package app.slidetodelete.data.dupfiles

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.slidetodelete.MainActivity
import app.slidetodelete.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs the duplicate-file scan as foreground work, so a scan of a whole volume survives leaving the screen. Progress
 * is read from [DuplicateFilesRepository.state]; cancelling the work cancels the scan between files (and between
 * buffers of a large file). Hashes computed before a cancel stay cached.
 */
@HiltWorker
class DuplicateFilesWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: DuplicateFilesRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL, applicationContext.getString(R.string.dupfiles_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            applicationContext,
            MainActivity.OPEN_DUPLICATE_FILES.hashCode(),
            Intent(applicationContext, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_DUPLICATE_FILES)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_content_copy)
            .setContentTitle(applicationContext.getString(R.string.dupfiles_notification_title))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        try {
            setForeground(ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
        } catch (_: IllegalStateException) {
            // Not allowed from the background right now: scan without the foreground guarantee.
        }
        repository.scan()
        return Result.success()
    }

    private companion object {
        const val CHANNEL = "file_scan"
        const val NOTIFICATION_ID = 5201
    }
}

@Singleton
class DuplicateFilesScheduler @Inject constructor(private val workManager: WorkManager) {
    fun start() {
        workManager.enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<DuplicateFilesWorker>().build())
    }

    fun cancel() {
        workManager.cancelUniqueWork(UNIQUE)
    }

    private companion object {
        const val UNIQUE = "duplicate_files"
    }
}
