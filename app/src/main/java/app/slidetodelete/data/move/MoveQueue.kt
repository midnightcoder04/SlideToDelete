package app.slidetodelete.data.move

import app.slidetodelete.data.db.MoveItemEntity
import app.slidetodelete.data.db.MoveKind
import app.slidetodelete.data.db.MoveResult
import app.slidetodelete.data.db.MoveState

/** What the worker does after one item. */
enum class MoveStep { CONTINUE, PAUSE_NO_SPACE, PAUSE_DESTINATION }

/** Pure state transitions of the move queue, so the rules are unit-tested. */
object MoveQueue {

    fun start(item: MoveItemEntity, destinationTree: String, now: Long) =
        item.copy(state = MoveState.COPYING, destinationTree = destinationTree, result = null, updatedAtMillis = now)

    fun tempCreated(item: MoveItemEntity, tempUri: String, now: Long) = item.copy(tempUri = tempUri, updatedAtMillis = now)

    /** Same volume as the destination: refused before anything is read or written. */
    fun sameVolume(item: MoveItemEntity, now: Long) =
        item.copy(state = MoveState.FAILED, result = MoveResult.SAME_VOLUME, updatedAtMillis = now)

    /**
     * The item after one copy attempt, and what the queue does next. A verified media copy waits for the system request
     * ([MoveState.AWAITING_REMOVAL]); a verified file copy is handed straight to the file remover by the worker, which
     * then calls [phoneCopyRemoved] or [phoneCopyKept]. No space and a lost destination keep the item queued.
     */
    fun afterCopy(item: MoveItemEntity, outcome: CopyOutcome, now: Long): Pair<MoveItemEntity, MoveStep> = when (outcome) {
        is CopyOutcome.Verified -> item.copy(
            state = MoveState.AWAITING_REMOVAL,
            result = outcome.result,
            destinationUri = outcome.handle,
            destinationName = outcome.name,
            sha256 = outcome.sha256,
            tempUri = null,
            updatedAtMillis = now,
        ) to MoveStep.CONTINUE
        is CopyOutcome.Failed -> item.copy(state = MoveState.FAILED, result = outcome.reason, tempUri = null, updatedAtMillis = now) to MoveStep.CONTINUE
        CopyOutcome.NoSpace -> item.copy(state = MoveState.QUEUED, tempUri = null, updatedAtMillis = now) to MoveStep.PAUSE_NO_SPACE
        // The temp file may still be on the unplugged drive: keep its handle so the next attempt removes it.
        CopyOutcome.DestinationLost -> item.copy(state = MoveState.QUEUED, updatedAtMillis = now) to MoveStep.PAUSE_DESTINATION
    }

    /** Interrupted by pause or cancel: back to the queue, or cancelled. The temp handle stays for cleanup. */
    fun interrupt(item: MoveItemEntity, mode: MoveQueueMode, now: Long) =
        item.copy(state = if (mode == MoveQueueMode.CANCELLING) MoveState.CANCELLED else MoveState.QUEUED, updatedAtMillis = now)

    /** Left COPYING by a process that died: queued again; the worker removes [MoveItemEntity.tempUri] first. */
    fun recoverAfterCrash(item: MoveItemEntity, now: Long) = item.copy(state = MoveState.QUEUED, updatedAtMillis = now)

    fun tempCleaned(item: MoveItemEntity, now: Long) = item.copy(tempUri = null, updatedAtMillis = now)

    fun phoneCopyRemoved(item: MoveItemEntity, now: Long) = item.copy(state = MoveState.DONE, updatedAtMillis = now)

    /** Verified copy stays; the phone copy too, for [reason] (PROTECTED, COPY_MISSING, REMOVE_FAILED). */
    fun phoneCopyKept(item: MoveItemEntity, reason: MoveResult, now: Long) =
        item.copy(state = MoveState.COPIED_KEPT, result = reason, updatedAtMillis = now)

    fun cancelQueued(item: MoveItemEntity, now: Long) =
        if (item.state == MoveState.QUEUED) item.copy(state = MoveState.CANCELLED, updatedAtMillis = now) else item

    fun retry(item: MoveItemEntity, now: Long) =
        if (item.state == MoveState.FAILED || item.state == MoveState.CANCELLED) {
            item.copy(state = MoveState.QUEUED, result = null, updatedAtMillis = now)
        } else {
            item
        }

    /** Bytes that count as moved: only items whose phone copy is gone. */
    fun movedBytes(items: Collection<MoveItemEntity>): Long = items.filter { it.state == MoveState.DONE }.sumOf { it.sizeBytes }

    /** Media items with a verified copy whose phone copy waits for the system request. */
    fun awaitingMedia(items: Collection<MoveItemEntity>): List<MoveItemEntity> =
        items.filter { it.state == MoveState.AWAITING_REMOVAL && it.kind == MoveKind.MEDIA }

    /** Splits a selection like a delete would: protected items are left out and counted. */
    fun draftable(ids: Collection<Long>, protectedIds: Set<Long>): Pair<List<Long>, Int> {
        val unique = ids.distinct()
        val (kept, ok) = unique.partition { it in protectedIds }
        return ok to kept.size
    }
}
