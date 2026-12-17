package app.slidetodelete.data.delete

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Daily: settles interrupted moves and purges app-trash files older than the retention period. */
@HiltWorker
class FileTrashPurgeWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val engine: FileDeletionEngine,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        engine.purgeExpired()
        return Result.success()
    }
}

@Singleton
class FileTrashScheduler @Inject constructor(
    private val workManager: WorkManager,
) {
    /** Safe to call on every start: an existing schedule is kept. */
    fun ensureScheduled() {
        workManager.enqueueUniquePeriodicWork(
            UNIQUE,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<FileTrashPurgeWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build(),
        )
    }

    private companion object {
        const val UNIQUE = "file-trash-purge"
    }
}
