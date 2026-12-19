package app.slidetodelete.feature.move

import android.app.PendingIntent
import app.slidetodelete.data.db.MoveItemEntity
import app.slidetodelete.data.delete.BatchOutcome
import app.slidetodelete.data.delete.DeletionEngine
import app.slidetodelete.data.delete.DeletionTarget
import app.slidetodelete.data.delete.RemovalMode
import app.slidetodelete.data.move.MoveRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface RemovalMessage {
    data class Removed(val count: Int, val bytes: Long, val mode: RemovalMode) : RemovalMessage
    data object Cancelled : RemovalMessage
    data object Nothing : RemovalMessage

    /** The drive is not connected: no copy can be re-checked, so no phone copy is removed. */
    data object DestinationUnavailable : RemovalMessage
}

data class RemovalFlowState(val request: PendingIntent? = null, val working: Boolean = false, val message: RemovalMessage? = null)

/**
 * Removes the phone copies of moved media through DeletionEngine, batch by batch, from the Moves screen (the system
 * request must be launched by a visible activity; MANAGE_MEDIA only skips its dialog). Each item uses the mode the user
 * confirmed when queuing it (trash, or permanent with "Skip trash"). Only items whose copy was just re-checked on the
 * destination are included ([MoveRepository.mediaReadyForRemoval]).
 */
class PhoneCopyRemovalFlow(
    private val repository: MoveRepository,
    private val engine: DeletionEngine,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(RemovalFlowState())
    val state: StateFlow<RemovalFlowState> = _state

    private var items: List<MoveItemEntity> = emptyList()
    private val pending = ArrayDeque<Pair<RemovalMode, List<DeletionTarget>>>()
    private var current: Pair<RemovalMode, List<DeletionTarget>>? = null
    private var removedCount = 0
    private var removedBytes = 0L

    fun start() {
        if (_state.value.working) return
        _state.update { it.copy(working = true) }
        scope.launch {
            val ready = repository.mediaReadyForRemoval()
            if (ready == null) {
                finish(RemovalMessage.DestinationUnavailable)
                return@launch
            }
            items = ready
            removedCount = 0
            removedBytes = 0L
            pending.clear()
            if (ready.isEmpty()) {
                finish(RemovalMessage.Nothing)
                return@launch
            }
            for ((mode, group) in ready.groupBy { it.removal ?: RemovalMode.TRASH }) {
                val plan = engine.prepareMoved(group.mapNotNull { it.mediaId })
                // Phone copies already gone some other way: the item is moved, nothing to remove (and nothing counted).
                if (plan.vanishedIds.isNotEmpty()) repository.onPhoneCopiesSettled(group, BatchOutcome(plan.vanishedIds, 0L, emptyList()))
                plan.batches.forEach { pending.addLast(mode to it) }
            }
            next()
        }
    }

    fun onRequestLaunched() = _state.update { it.copy(request = null) }

    fun onMessageShown() = _state.update { it.copy(message = null) }

    fun onResult(confirmed: Boolean) {
        scope.launch {
            val batch = current
            if (batch == null) {
                // Process recreated while the dialog was open: settle by re-reading MediaStore.
                val waiting = repository.mediaReadyForRemoval().orEmpty()
                // Gone ones are recorded (not counted: the result of that dialog is unknown); present ones keep waiting.
                val plan = engine.prepareMoved(waiting.mapNotNull { it.mediaId })
                if (plan.vanishedIds.isNotEmpty()) repository.onPhoneCopiesSettled(waiting, BatchOutcome(plan.vanishedIds, 0L, emptyList()))
                finish(null)
                return@launch
            }
            current = null
            val (mode, targets) = batch
            val outcome = engine.settleMoved(targets, mode)
            repository.onPhoneCopiesSettled(items, outcome)
            removedCount += outcome.removedCount
            removedBytes += outcome.removedBytes
            when {
                !confirmed -> finish(if (removedCount > 0) RemovalMessage.Removed(removedCount, removedBytes, mode) else RemovalMessage.Cancelled)
                pending.isNotEmpty() -> next()
                else -> finish(RemovalMessage.Removed(removedCount, removedBytes, mode))
            }
        }
    }

    private fun next() {
        val batch = pending.removeFirstOrNull()
        if (batch == null) {
            finish(if (removedCount > 0) RemovalMessage.Removed(removedCount, removedBytes, RemovalMode.TRASH) else RemovalMessage.Nothing)
            return
        }
        current = batch
        try {
            _state.update { it.copy(request = engine.requestFor(batch.second, batch.first)) }
        } catch (_: SecurityException) {
            current = null
            finish(RemovalMessage.Cancelled)
        } catch (_: IllegalArgumentException) {
            current = null
            finish(RemovalMessage.Cancelled)
        }
    }

    private fun finish(message: RemovalMessage?) {
        pending.clear()
        if (removedCount > 0) engine.finish()
        _state.update { it.copy(working = false, request = null, message = message) }
    }
}
