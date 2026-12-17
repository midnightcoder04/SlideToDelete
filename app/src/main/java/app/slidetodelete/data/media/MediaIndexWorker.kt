package app.slidetodelete.data.media

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** Runs [MediaIndexer.sync] and publishes progress through WorkManager. */
@HiltWorker
class MediaIndexWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val indexer: MediaIndexer,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val result = indexer.sync { progress ->
            setProgressAsync(
                workDataOf(
                    KEY_PHASE to progress.phase.name,
                    KEY_PROCESSED to progress.processed,
                    KEY_TOTAL to progress.total,
                ),
            )
        }
        return when (result) {
            is IndexResult.Synced -> Result.success(workDataOf(KEY_TOTAL to result.total))
            IndexResult.NoAccess -> Result.success()
        }
    }

    companion object {
        const val KEY_PHASE = "phase"
        const val KEY_PROCESSED = "processed"
        const val KEY_TOTAL = "total"
    }
}

/**
 * Fires when MediaStore images/videos change (WorkManager content-URI trigger, works while the app is not
 * running), queues an index sync, and re-arms itself for the next change.
 */
@HiltWorker
class MediaChangeWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val scheduler: MediaIndexScheduler,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        scheduler.requestSync(afterCurrent = true)
        scheduler.watchForChanges(rearm = true)
        return Result.success()
    }
}
