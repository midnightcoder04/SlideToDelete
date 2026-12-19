package app.slidetodelete.data.move

import android.content.Context
import android.content.pm.ServiceInfo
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
import app.slidetodelete.data.db.MoveDao
import app.slidetodelete.data.db.MoveItemEntity
import app.slidetodelete.data.db.MoveKind
import app.slidetodelete.data.db.MoveResult
import app.slidetodelete.data.db.MoveState
import app.slidetodelete.data.delete.FileDeletionEngine
import app.slidetodelete.data.delete.RemovalMode
import app.slidetodelete.data.files.FilesRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Works through the move queue one item at a time as foreground work (progress notification with pause and cancel).
 * Per item: same-volume and source checks, copy and verify ([MoveCopier]), then the phone copy: files are removed at
 * once through FileDeletionEngine; media wait for the system request, which only a screen can launch.
 *
 * Interruptions: items left COPYING by a dead process get their temp file removed and are queued again; a pulled drive
 * or revoked permission pauses the queue with the item still queued (its temp file is removed when the drive is back);
 * a full destination pauses it the same way. The phone copy is never touched before a verified copy exists.
 */
@HiltWorker
class MoveWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val dao: MoveDao,
    private val store: MoveStore,
    private val destinations: MoveDestinations,
    private val fileEngine: FileDeletionEngine,
    private val files: FilesRepository,
    private val notifications: MoveNotifications,
    private val access: AccessRepository,
    private val clock: Clock,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        notifications.ensureChannel()
        try {
            setForeground(ForegroundInfo(MoveNotifications.PROGRESS_ID, notifications.progress(null, 0f, 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
        } catch (_: IllegalStateException) {
            // Started from the background: runs without the foreground guarantee.
        }
        val target = destinations.target()
        if (target == null) {
            stop(MovePauseReason.NO_DESTINATION)
            return Result.success()
        }
        recoverInterrupted(target)
        val copier = MoveCopier(AndroidMoveSource(applicationContext.contentResolver, access::hasOriginalMediaAccess), target)
        var moved = 0
        var movedBytes = 0L
        var filesRemoved = false
        while (true) {
            if (store.status.value.mode != MoveQueueMode.ACTIVE) return Result.success()
            val next = dao.nextQueued() ?: break
            if (!target.isAvailable()) {
                stop(MovePauseReason.DESTINATION_UNAVAILABLE)
                return Result.success()
            }
            if (VolumeRules.sameVolume(next.sourceVolume, destinations.destinationVolume())) {
                dao.update(MoveQueue.sameVolume(next, clock.millis()))
                continue
            }
            var current = MoveQueue.start(next, destinations.destination.value?.treeUri.orEmpty(), clock.millis())
            dao.update(current)
            // A temp file left by an earlier attempt (drive pulled mid-copy) goes first.
            current.tempUri?.let { temp ->
                if (runCatching { target.delete(temp) || (target.isAvailable() && target.size(temp) == null) }.getOrDefault(false)) {
                    current = MoveQueue.tempCleaned(current, clock.millis())
                    dao.update(current)
                }
            }
            val total = dao.queuedCount() + 1
            var lastPercent = -1
            val outcome = try {
                val ctx = currentCoroutineContext()
                copier.copy(
                    item = current,
                    onTempCreated = { handle ->
                        current = MoveQueue.tempCreated(current, handle, clock.millis())
                        dao.update(current)
                    },
                    onProgress = { bytes ->
                        val fraction = if (current.sizeBytes > 0) bytes.toFloat() / current.sizeBytes else 1f
                        val percent = (fraction * 100).toInt()
                        if (percent != lastPercent) {
                            lastPercent = percent
                            setProgressAsync(workDataOf(KEY_ITEM to current.id, KEY_PROGRESS to fraction))
                            notifications.updateProgress(current.displayName, fraction, total)
                        }
                    },
                    checkCancelled = { ctx.ensureActive() },
                )
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    val mode = store.status.value.mode
                    dao.update(MoveQueue.interrupt(current, mode, clock.millis()))
                    if (mode == MoveQueueMode.CANCELLING) store.setStatus(MoveQueueStatus(MoveQueueMode.PAUSED))
                }
                throw e
            } catch (_: Exception) {
                CopyOutcome.Failed(MoveResult.COPY_FAILED)
            }
            val (after, step) = MoveQueue.afterCopy(current, outcome, clock.millis())
            dao.update(after)
            when (step) {
                MoveStep.PAUSE_NO_SPACE -> {
                    stop(MovePauseReason.NO_SPACE)
                    return Result.success()
                }
                MoveStep.PAUSE_DESTINATION -> {
                    stop(MovePauseReason.DESTINATION_UNAVAILABLE)
                    return Result.success()
                }
                MoveStep.CONTINUE -> Unit
            }
            if (after.state == MoveState.AWAITING_REMOVAL && after.kind == MoveKind.FILE) {
                val removed = removeFile(after)
                if (removed) {
                    moved++
                    movedBytes += after.sizeBytes
                    filesRemoved = true
                }
            }
        }
        if (filesRemoved) files.invalidate(downloads = true, emptyFolders = false)
        store.setStatus(MoveQueueStatus(MoveQueueMode.PAUSED))
        val awaiting = MoveQueue.awaitingMedia(dao.withState(MoveState.AWAITING_REMOVAL))
        notifications.showFinished(moved, movedBytes, awaiting.size, awaiting.sumOf { it.sizeBytes })
        return Result.success()
    }

    /** Removes a moved file's phone copy through FileDeletionEngine, as confirmed (app trash or permanently). */
    private suspend fun removeFile(item: MoveItemEntity): Boolean {
        val failure = fileEngine.removeMoved(
            backend = item.backend ?: return false,
            location = item.sourceLocation,
            treeUri = item.treeUri,
            parentLocation = item.parentLocation,
            sizeBytes = item.sizeBytes,
            modifiedMillis = item.modifiedMillis,
            permanently = item.removal == RemovalMode.DELETE_PERMANENTLY,
        )
        val now = clock.millis()
        dao.update(if (failure == null) MoveQueue.phoneCopyRemoved(item, now) else MoveQueue.phoneCopyKept(item, MoveResult.REMOVE_FAILED, now))
        return failure == null
    }

    private fun stop(reason: MovePauseReason) {
        store.setStatus(MoveQueueStatus(MoveQueueMode.PAUSED, reason))
        notifications.showPaused(reason)
    }

    /** Items left COPYING by a process that died: their temp file is removed, then they are queued again. */
    private suspend fun recoverInterrupted(target: MoveTarget) {
        val now = clock.millis()
        for (item in dao.withState(MoveState.COPYING)) {
            var recovered = MoveQueue.recoverAfterCrash(item, now)
            item.tempUri?.let { temp ->
                if (runCatching { target.delete(temp) || (target.isAvailable() && target.size(temp) == null) }.getOrDefault(false)) {
                    recovered = MoveQueue.tempCleaned(recovered, now)
                }
            }
            dao.update(recovered)
        }
    }

    companion object {
        const val KEY_ITEM = "item"
        const val KEY_PROGRESS = "progress"
    }
}

/** Live progress of the item being copied. */
data class MoveProgress(val running: Boolean, val itemId: Long?, val fraction: Float?)

@Singleton
class MoveScheduler @Inject constructor(
    private val workManager: WorkManager,
) {
    fun start() {
        workManager.enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<MoveWorker>().addTag(UNIQUE).build())
    }

    fun stop() {
        workManager.cancelUniqueWork(UNIQUE)
    }

    val progress: Flow<MoveProgress> = workManager.getWorkInfosForUniqueWorkFlow(UNIQUE)
        .map { infos ->
            val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
            MoveProgress(
                running = running != null,
                itemId = running?.progress?.getLong(MoveWorker.KEY_ITEM, -1L)?.takeIf { it >= 0 },
                fraction = running?.progress?.getFloat(MoveWorker.KEY_PROGRESS, -1f)?.takeIf { it >= 0f },
            )
        }
        .distinctUntilChanged()

    private companion object {
        const val UNIQUE = "move"
    }
}
