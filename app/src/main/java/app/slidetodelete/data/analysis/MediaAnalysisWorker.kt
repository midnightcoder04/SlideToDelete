package app.slidetodelete.data.analysis

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs [MediaAnalyzer] and publishes progress. If the system stops it (constraints, the 10-minute execution
 * limit) WorkManager reschedules it, and the analyzer resumes from its cached rows.
 */
@HiltWorker
class MediaAnalysisWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val analyzer: MediaAnalyzer,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        analyzer.run { progress ->
            setProgressAsync(
                workDataOf(
                    KEY_PHASE to progress.phase.name,
                    KEY_PROCESSED to progress.processed,
                    KEY_TOTAL to progress.total,
                ),
            )
        }
        return Result.success()
    }

    companion object {
        const val KEY_PHASE = "phase"
        const val KEY_PROCESSED = "processed"
        const val KEY_TOTAL = "total"
    }
}

/** UI-facing analysis state. */
data class AnalysisState(
    val running: Boolean,
    /** True while queued behind constraints (battery low, waiting to charge). */
    val waiting: Boolean,
    val phase: AnalysisProgress.Phase?,
    val processed: Int,
    val total: Int,
) {
    val fraction: Float? get() = if (total > 0) (processed.toFloat() / total).coerceIn(0f, 1f) else null

    companion object {
        val Idle = AnalysisState(running = false, waiting = false, phase = null, processed = 0, total = 0)
    }
}

@Singleton
class MediaAnalysisScheduler @Inject constructor(
    private val workManager: WorkManager,
) {
    /**
     * Starts analysis now (the user is looking at results): only "battery not low" applies. Replaces a queued
     * background run that is waiting for the charger, but never restarts one that is already running.
     */
    suspend fun requestNow() {
        val running = workManager.getWorkInfosForUniqueWorkFlow(UNIQUE).first().any { it.state == WorkInfo.State.RUNNING }
        workManager.enqueueUniqueWork(
            UNIQUE,
            if (running) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
            request(Constraints.Builder().setRequiresBatteryNotLow(true).build()),
        )
    }

    /** Background catch-up after the library changed: only while charging, and never replaces an active run. */
    fun requestBackground() {
        workManager.enqueueUniqueWork(
            UNIQUE,
            ExistingWorkPolicy.KEEP,
            request(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresCharging(true).build()),
        )
    }

    /** Pauses analysis. Finished batches stay cached; the next request continues from there. */
    fun cancel() {
        workManager.cancelUniqueWork(UNIQUE)
    }

    val state: Flow<AnalysisState> = workManager.getWorkInfosForUniqueWorkFlow(UNIQUE)
        .map { infos ->
            val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
            when {
                running != null -> AnalysisState(
                    running = true,
                    waiting = false,
                    phase = running.progress.getString(MediaAnalysisWorker.KEY_PHASE)
                        ?.let { name -> AnalysisProgress.Phase.entries.firstOrNull { it.name == name } },
                    processed = running.progress.getInt(MediaAnalysisWorker.KEY_PROCESSED, 0),
                    total = running.progress.getInt(MediaAnalysisWorker.KEY_TOTAL, 0),
                )
                infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED } ->
                    AnalysisState.Idle.copy(waiting = true)
                else -> AnalysisState.Idle
            }
        }
        .distinctUntilChanged()

    private fun request(constraints: Constraints) =
        OneTimeWorkRequestBuilder<MediaAnalysisWorker>().setConstraints(constraints).addTag(TAG).build()

    private companion object {
        const val UNIQUE = "media-analysis"
        const val TAG = "media-analysis"
    }
}
