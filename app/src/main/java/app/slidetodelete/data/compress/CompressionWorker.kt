package app.slidetodelete.data.compress

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.db.CompressDao
import app.slidetodelete.data.db.CompressJobEntity
import app.slidetodelete.data.delete.CompressionCleanup
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.storage.DeviceStorageRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Processes the compression queue one item at a time as long-running foreground work (progress notification with
 * pause and cancel), so it survives the app being backgrounded. Before each item it checks the queue mode and free
 * space; low space stops the queue cleanly with the remaining items still queued. Cancellation (pause, cancel, or
 * the system stopping the work) interrupts the current item, whose partial output the pipeline removes; the
 * original is never touched here.
 */
@HiltWorker
class CompressionWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val dao: CompressDao,
    private val backend: MediaCompressionBackend,
    private val cleanup: CompressionCleanup,
    private val preferences: UserPreferencesRepository,
    private val storage: DeviceStorageRepository,
    private val notifications: CompressionNotifications,
    private val access: AccessRepository,
    private val clock: Clock,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        notifications.ensureChannel()
        try {
            setForeground(foregroundInfo(null, 0f))
        } catch (_: IllegalStateException) {
            // Not allowed to start a foreground service right now (started from the background on Android 12+):
            // the work still runs, just without the foreground guarantee.
        }
        recoverInterrupted()
        var done = 0
        var saved = 0L
        var autoDone = 0
        var autoSaved = 0L
        while (true) {
            val mode = preferences.compressQueueMode.first()
            // Auto-shrink items only run while charging; the user's own items always run first.
            val next = dao.nextQueued(includeAutomatic = isCharging())
            val room = next == null || CompressionPolicy.hasRoom(storage.read().freeBytes, next.originalSizeBytes, next.estimatedBytes)
            when (CompressQueue.nextStep(mode, next != null, room)) {
                NextStep.RUN -> {
                    val finished = process(next!!)
                    if (finished.state == JobState.DONE) {
                        if (finished.automatic) {
                            autoDone++
                            autoSaved += (finished.savedBytes ?: 0L).coerceAtLeast(0L)
                        } else {
                            done++
                            saved += (finished.savedBytes ?: 0L).coerceAtLeast(0L)
                        }
                    }
                }
                NextStep.STOP_LOW_SPACE -> {
                    preferences.setCompressQueueMode(QueueMode.LOW_SPACE)
                    notifications.showStopped(lowSpace = true)
                    summarizeAuto(autoDone, autoSaved)
                    return Result.success()
                }
                NextStep.STOP_PAUSED, NextStep.STOP_CANCELLED -> {
                    summarizeAuto(autoDone, autoSaved)
                    return Result.success()
                }
                NextStep.FINISHED -> {
                    if (done > 0) notifications.showFinished(done, saved)
                    summarizeAuto(autoDone, autoSaved)
                    return Result.success()
                }
            }
        }
    }

    private suspend fun process(job: CompressJobEntity): CompressJobEntity {
        var current = CompressQueue.start(job, clock.millis())
        dao.update(current)
        val total = dao.queuedCount() + 1
        val pipeline = CompressionPipeline(backend) { output ->
            current = CompressQueue.outputCreated(current, output.uri, clock.millis())
            dao.update(current)
        }
        var lastShown = -1
        return try {
            val outcome = pipeline.run(current) { fraction ->
                val percent = (fraction * 100).toInt()
                if (percent != lastShown) {
                    lastShown = percent
                    setProgressAsync(workDataOf(KEY_JOB to current.id, KEY_PROGRESS to fraction))
                    notifications.updateProgress(current.displayName, fraction, total)
                }
            }
            val settings = preferences.compressionSettings.first()
            CompressQueue.finish(current, outcome, settings.originals, clock.millis()).also { dao.update(it) }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                val mode = preferences.compressQueueMode.first()
                dao.update(CompressQueue.interrupt(current, mode, clock.millis()))
            }
            throw e
        } catch (_: Exception) {
            CompressQueue.finish(current, JobOutcome.Failed(FailReason.UNEXPECTED), OriginalHandling.KEEP_BOTH, clock.millis())
                .also { dao.update(it) }
        }
    }

    /** One notification for what auto-shrink finished in this run; the originals are never trashed from here. */
    private suspend fun summarizeAuto(count: Int, savedBytes: Long) {
        if (count == 0) return
        val handling = preferences.compressionSettings.first().originals
        notifications.showAutoSummary(count, savedBytes, AutoShrinkPlanner.originalAction(handling, access.canManageMedia()))
    }

    private fun isCharging(): Boolean =
        applicationContext.getSystemService(BatteryManager::class.java)?.isCharging ?: false

    /** Items left RUNNING by a process that died: remove their partial output, then retry or fail them. */
    private suspend fun recoverInterrupted() {
        val now = clock.millis()
        for (job in dao.withState(JobState.RUNNING)) {
            // If removal fails, the item stays pending (never published) and MediaStore expires it on its own.
            job.outputUri?.let { cleanup.discardPendingOutput(it) }
            dao.update(CompressQueue.recoverAfterCrash(job, now))
        }
        cleanup.clearScratch()
    }

    private fun foregroundInfo(name: String?, fraction: Float): ForegroundInfo {
        val notification = notifications.progressNotification(name, fraction, total = 0)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        return ForegroundInfo(CompressionNotifications.PROGRESS_ID, notification, type)
    }

    companion object {
        const val KEY_JOB = "job"
        const val KEY_PROGRESS = "progress"
    }
}

/** Live progress of the running item. */
data class CompressionProgress(val running: Boolean, val jobId: Long?, val fraction: Float?)

@Singleton
class CompressionScheduler @Inject constructor(
    private val workManager: WorkManager,
    private val preferences: UserPreferencesRepository,
) {
    /** Sets the queue active and starts (or chains) the worker; a running worker picks up new items itself. */
    suspend fun start() {
        preferences.setCompressQueueMode(QueueMode.ACTIVE)
        workManager.enqueueUniqueWork(
            UNIQUE,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<CompressionWorker>().addTag(UNIQUE).build(),
        )
    }

    /** Pauses: the current item is interrupted and goes back to the queue. */
    suspend fun pause() {
        preferences.setCompressQueueMode(QueueMode.PAUSED)
        workManager.cancelUniqueWork(UNIQUE)
    }

    /** Stops the worker; the caller set the mode (cancel) beforehand. */
    fun stop() {
        workManager.cancelUniqueWork(UNIQUE)
    }

    val progress: Flow<CompressionProgress> = workManager.getWorkInfosForUniqueWorkFlow(UNIQUE)
        .map { infos ->
            val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
            CompressionProgress(
                running = running != null,
                jobId = running?.progress?.getLong(CompressionWorker.KEY_JOB, -1L)?.takeIf { it >= 0 },
                fraction = running?.progress?.getFloat(CompressionWorker.KEY_PROGRESS, -1f)?.takeIf { it >= 0f },
            )
        }
        .distinctUntilChanged()

    private companion object {
        const val UNIQUE = "compression"
    }
}
