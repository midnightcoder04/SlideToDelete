package app.slidetodelete.data.analysis

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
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
import java.time.Clock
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
        val since = inputData.getLong(KEY_AGAIN_SINCE, 0L)
        val again = if (since > 0L) AnalyseAgain(since, inputData.getBoolean(KEY_EVERYTHING, false)) else null
        analyzer.run(again) { progress ->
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
        const val KEY_AGAIN_SINCE = "again_since"
        const val KEY_EVERYTHING = "everything"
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
    private val clock: Clock,
) {
    /**
     * Starts analysis now (the user is looking at results): only "battery not low" applies. Replaces a queued
     * background run that is waiting for the charger, but never restarts one that is already running: that one works from
     * the library and the access it started with, so one more run follows it for whatever came in since.
     */
    suspend fun requestNow() {
        val infos = workManager.getWorkInfosForUniqueWorkFlow(UNIQUE).first()
        val policy = when {
            infos.none { it.state == WorkInfo.State.RUNNING } -> ExistingWorkPolicy.REPLACE
            infos.any { it.state == WorkInfo.State.BLOCKED } -> ExistingWorkPolicy.KEEP
            else -> ExistingWorkPolicy.APPEND_OR_REPLACE
        }
        workManager.enqueueUniqueWork(UNIQUE, policy, request(NOW))
    }

    /** The user asks for a new analysis: of files that could not be read (and new ones), or of [everything]. */
    fun requestAgain(everything: Boolean) {
        val input = workDataOf(
            MediaAnalysisWorker.KEY_AGAIN_SINCE to clock.millis(),
            MediaAnalysisWorker.KEY_EVERYTHING to everything,
        )
        workManager.enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.REPLACE, request(NOW, input))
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

    private fun request(constraints: Constraints, input: Data = Data.EMPTY) =
        OneTimeWorkRequestBuilder<MediaAnalysisWorker>().setConstraints(constraints).setInputData(input).addTag(TAG).build()

    private companion object {
        const val UNIQUE = "media-analysis"
        const val TAG = "media-analysis"
        val NOW = Constraints.Builder().setRequiresBatteryNotLow(true).build()
    }
}
