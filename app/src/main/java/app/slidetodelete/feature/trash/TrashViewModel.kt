package app.slidetodelete.feature.trash

import android.app.PendingIntent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.delete.DeletionEngine
import app.slidetodelete.data.delete.DeletionPlanner
import app.slidetodelete.data.delete.TrashExpiry
import app.slidetodelete.data.delete.TrashedItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

data class TrashRow(val item: TrashedItem, val expiry: TrashExpiry)

enum class TrashOperation { RESTORE, DELETE }

/** Permanent deletion always needs this in-app confirmation before the system request. */
sealed interface TrashConfirm {
    data class DeleteSelected(val count: Int, val bytes: Long) : TrashConfirm
    data class EmptyTrash(val count: Int, val bytes: Long) : TrashConfirm
}

sealed interface TrashMessage {
    data class Restored(val count: Int) : TrashMessage
    data class Deleted(val count: Int, val bytes: Long) : TrashMessage
    data object Cancelled : TrashMessage
    data object Failed : TrashMessage
}

data class TrashUiState(
    val loading: Boolean = true,
    val rows: List<TrashRow> = emptyList(),
    val selectedIds: Set<Long> = emptySet(),
    val busy: Boolean = false,
    val confirm: TrashConfirm? = null,
    val request: PendingIntent? = null,
    val message: TrashMessage? = null,
) {
    val totalBytes: Long get() = rows.sumOf { it.item.sizeBytes }
    val selected: List<TrashRow> get() = rows.filter { it.item.id in selectedIds }
    val selectedBytes: Long get() = selected.sumOf { it.item.sizeBytes }
}

@HiltViewModel
class TrashViewModel @Inject constructor(
    private val engine: DeletionEngine,
    private val clock: Clock,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TrashUiState())
    val uiState: StateFlow<TrashUiState> = _uiState.asStateFlow()

    private var operation: TrashOperation? = null
    private val pending = ArrayDeque<List<TrashedItem>>()
    private var targeted: List<TrashedItem> = emptyList()

    /** Called on every resume: the trash changes outside the app (gallery apps, auto-expiry). */
    fun load() {
        if (_uiState.value.busy) return
        viewModelScope.launch { reload() }
    }

    fun toggle(id: Long) = _uiState.update {
        if (it.busy) it else it.copy(selectedIds = if (id in it.selectedIds) it.selectedIds - id else it.selectedIds + id)
    }

    fun selectAll() = _uiState.update { s -> s.copy(selectedIds = s.rows.mapTo(HashSet()) { it.item.id }) }

    fun selectNone() = _uiState.update { it.copy(selectedIds = emptySet()) }

    fun restoreSelected() {
        val items = _uiState.value.selected.map { it.item }
        if (items.isNotEmpty()) start(TrashOperation.RESTORE, items)
    }

    fun requestDeleteSelected() = _uiState.update { s ->
        if (s.selected.isEmpty()) s else s.copy(confirm = TrashConfirm.DeleteSelected(s.selected.size, s.selectedBytes))
    }

    fun requestEmptyTrash() = _uiState.update { s ->
        if (s.rows.isEmpty()) s else s.copy(confirm = TrashConfirm.EmptyTrash(s.rows.size, s.totalBytes))
    }

    fun onConfirm() {
        val state = _uiState.value
        val items = when (state.confirm) {
            is TrashConfirm.DeleteSelected -> state.selected.map { it.item }
            is TrashConfirm.EmptyTrash -> state.rows.map { it.item }
            null -> return
        }
        _uiState.update { it.copy(confirm = null) }
        start(TrashOperation.DELETE, items)
    }

    fun onDismissConfirm() = _uiState.update { it.copy(confirm = null) }

    fun onRequestLaunched() = _uiState.update { it.copy(request = null) }

    fun onRequestResult(confirmed: Boolean) {
        viewModelScope.launch {
            val op = operation
            if (op == null || !confirmed || pending.isEmpty()) {
                finish(op, if (op != null && !confirmed) TrashMessage.Cancelled else null)
            } else {
                next(op)
            }
        }
    }

    fun onMessageShown() = _uiState.update { it.copy(message = null) }

    private fun start(op: TrashOperation, items: List<TrashedItem>) {
        operation = op
        targeted = items
        pending.clear()
        pending.addAll(items.chunked(DeletionPlanner.MAX_BATCH))
        _uiState.update { it.copy(busy = true) }
        viewModelScope.launch { next(op) }
    }

    private suspend fun next(op: TrashOperation) {
        val batch = pending.removeFirst()
        try {
            val request = when (op) {
                TrashOperation.RESTORE -> engine.restoreRequest(batch)
                TrashOperation.DELETE -> engine.deleteFromTrashRequest(batch)
            }
            _uiState.update { it.copy(request = request) }
        } catch (_: SecurityException) {
            finish(op, TrashMessage.Failed)
        } catch (_: IllegalArgumentException) {
            finish(op, TrashMessage.Failed)
        }
    }

    /** Re-reads the trash and reports what actually left it, whatever the dialogs returned. */
    private suspend fun finish(op: TrashOperation?, override: TrashMessage?) {
        pending.clear()
        operation = null
        reload()
        val remaining = _uiState.value.rows.mapTo(HashSet()) { it.item.id }
        val done = targeted.filter { it.id !in remaining }
        targeted = emptyList()
        if (done.isNotEmpty()) engine.finish()
        val message = override?.takeIf { done.isEmpty() } ?: when (op) {
            TrashOperation.RESTORE -> TrashMessage.Restored(done.size)
            TrashOperation.DELETE -> TrashMessage.Deleted(done.size, done.sumOf { it.sizeBytes })
            null -> null
        }
        _uiState.update { it.copy(busy = false, message = message) }
    }

    private suspend fun reload() {
        val items = try {
            engine.loadTrash()
        } catch (_: SecurityException) {
            emptyList()
        }
        val now = clock.millis()
        val rows = items.map { TrashRow(it, TrashExpiry.of(it.expiresSeconds, now)) }
        val ids = rows.mapTo(HashSet()) { it.item.id }
        _uiState.update { s -> s.copy(loading = false, rows = rows, selectedIds = s.selectedIds.filterTo(HashSet()) { it in ids }) }
    }
}
