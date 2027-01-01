package app.slidetodelete.feature.trash

import android.app.PendingIntent
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slidetodelete.data.delete.DeletionEngine
import app.slidetodelete.data.delete.DeletionPlanner
import app.slidetodelete.data.delete.FileDeletionEngine
import app.slidetodelete.data.delete.FileTrashOutcome
import app.slidetodelete.data.db.FileTrashEntity
import app.slidetodelete.data.files.FilesRepository
import app.slidetodelete.data.delete.TrashExpiry
import app.slidetodelete.data.delete.TrashedItem
import app.slidetodelete.navigation.AppRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

data class TrashRow(val item: TrashedItem, val expiry: TrashExpiry)

/** A non-media file in the app-managed trash. */
data class FileTrashRow(val record: FileTrashEntity, val expiry: TrashExpiry)

/** Outcome of an app-trash operation, shown after (or instead of) the media message. */
data class FileTrashMessage(val operation: TrashOperation, val outcome: FileTrashOutcome)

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
    val fileRows: List<FileTrashRow> = emptyList(),
    val selectedFileIds: Set<Long> = emptySet(),
    val fileMessage: FileTrashMessage? = null,
    val busy: Boolean = false,
    val confirm: TrashConfirm? = null,
    val request: PendingIntent? = null,
    val message: TrashMessage? = null,
) {
    val totalBytes: Long get() = rows.sumOf { it.item.sizeBytes } + fileRows.sumOf { it.record.sizeBytes }
    val selected: List<TrashRow> get() = rows.filter { it.item.id in selectedIds }
    val selectedFiles: List<FileTrashRow> get() = fileRows.filter { it.record.id in selectedFileIds }
    val selectedBytes: Long get() = selected.sumOf { it.item.sizeBytes } + selectedFiles.sumOf { it.record.sizeBytes }
    val selectedCount: Int get() = selectedIds.size + selectedFileIds.size
    val totalCount: Int get() = rows.size + fileRows.size
    val isEmpty: Boolean get() = rows.isEmpty() && fileRows.isEmpty()
}

@HiltViewModel
class TrashViewModel @Inject constructor(
    private val engine: DeletionEngine,
    private val fileEngine: FileDeletionEngine,
    private val filesRepository: FilesRepository,
    private val clock: Clock,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TrashUiState())
    val uiState: StateFlow<TrashUiState> = _uiState.asStateFlow()

    /** Done once the app trash was read for the first time. */
    private val filesRead = CompletableDeferred<Unit>()

    init {
        // "Empty" on Home: ask straight away, once both kinds of trash are known. Only the first time, not when the
        // screen is restored later.
        if (savedState.toRoute<AppRoute.Trash>().askToEmpty && savedState.get<Boolean>(ASKED) != true) {
            viewModelScope.launch {
                filesRead.await()
                _uiState.first { !it.loading }
                savedState[ASKED] = true
                requestEmptyTrash()
            }
        }
        viewModelScope.launch {
            // Settle moves a crash may have interrupted before showing the app trash.
            fileEngine.reconcile()
            fileEngine.observeTrashed().collect { records ->
                val now = clock.millis()
                val rows = records.map { FileTrashRow(it, TrashExpiry.of(fileEngine.expiresAtMillis(it) / 1000, now)) }
                val ids = rows.mapTo(HashSet()) { it.record.id }
                _uiState.update { s -> s.copy(fileRows = rows, selectedFileIds = s.selectedFileIds.filterTo(HashSet()) { it in ids }) }
                filesRead.complete(Unit)
            }
        }
    }

    fun toggleFile(id: Long) = _uiState.update {
        if (it.busy) it else it.copy(selectedFileIds = if (id in it.selectedFileIds) it.selectedFileIds - id else it.selectedFileIds + id)
    }

    fun onFileMessageShown() = _uiState.update { it.copy(fileMessage = null) }

    private var operation: TrashOperation? = null
    private val pending = ArrayDeque<List<TrashedItem>>()
    private var targeted: List<TrashedItem> = emptyList()

    /** Called on every resume: the trash changes outside the app (gallery apps, auto-expiry). */
    fun load() {
        if (_uiState.value.busy) return
        viewModelScope.launch {
            val trash = reload()
            // Not while an operation runs (finish() needs the restore bookkeeping of the items it settles), and only
            // from a trash listing that actually succeeded.
            if (trash != null && !_uiState.value.busy) engine.pruneTrashCredits(trash)
        }
    }

    fun toggle(id: Long) = _uiState.update {
        if (it.busy) it else it.copy(selectedIds = if (id in it.selectedIds) it.selectedIds - id else it.selectedIds + id)
    }

    fun selectAll() = _uiState.update { s ->
        s.copy(selectedIds = s.rows.mapTo(HashSet()) { it.item.id }, selectedFileIds = s.fileRows.mapTo(HashSet()) { it.record.id })
    }

    fun selectNone() = _uiState.update { it.copy(selectedIds = emptySet(), selectedFileIds = emptySet()) }

    fun restoreSelected() {
        val state = _uiState.value
        val items = state.selected.map { it.item }
        val files = state.selectedFiles.map { it.record }
        if (items.isEmpty() && files.isEmpty()) return
        runFilesThen(TrashOperation.RESTORE, files) { if (items.isNotEmpty()) start(TrashOperation.RESTORE, items) }
    }

    fun requestDeleteSelected() = _uiState.update { s ->
        if (s.selectedCount == 0) s else s.copy(confirm = TrashConfirm.DeleteSelected(s.selectedCount, s.selectedBytes))
    }

    fun requestEmptyTrash() = _uiState.update { s ->
        if (s.isEmpty) s else s.copy(confirm = TrashConfirm.EmptyTrash(s.totalCount, s.totalBytes))
    }

    fun onConfirm() {
        val state = _uiState.value
        val (items, files) = when (state.confirm) {
            is TrashConfirm.DeleteSelected -> state.selected.map { it.item } to state.selectedFiles.map { it.record }
            is TrashConfirm.EmptyTrash -> state.rows.map { it.item } to state.fileRows.map { it.record }
            null -> return
        }
        _uiState.update { it.copy(confirm = null) }
        runFilesThen(TrashOperation.DELETE, files) { if (items.isNotEmpty()) start(TrashOperation.DELETE, items) }
    }

    /**
     * App-trash files are restored or purged directly (no system dialog; permanent deletion was confirmed
     * in-app), then [next] continues with the media part, if any.
     */
    private fun runFilesThen(op: TrashOperation, files: List<FileTrashEntity>, next: () -> Unit) {
        if (files.isEmpty()) {
            next()
            return
        }
        _uiState.update { it.copy(busy = true) }
        viewModelScope.launch {
            val outcome = when (op) {
                TrashOperation.RESTORE -> fileEngine.restore(files)
                TrashOperation.DELETE -> fileEngine.purge(files)
            }
            if (outcome.doneCount > 0) filesRepository.invalidate()
            _uiState.update { it.copy(busy = false, fileMessage = FileTrashMessage(op, outcome), selectedFileIds = emptySet()) }
            next()
        }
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
        val listed = reload() != null
        val remaining = _uiState.value.rows.mapTo(HashSet()) { it.item.id }
        val done = targeted.filter { it.id !in remaining }
        targeted = emptyList()
        if (done.isNotEmpty()) {
            // Restored items come back out of the stats; items deleted for good stay counted.
            if (listed) engine.settleLeftTrash(done)
            engine.finish()
        }
        val message = override?.takeIf { done.isEmpty() } ?: when (op) {
            TrashOperation.RESTORE -> TrashMessage.Restored(done.size)
            TrashOperation.DELETE -> TrashMessage.Deleted(done.size, done.sumOf { it.sizeBytes })
            null -> null
        }
        _uiState.update { it.copy(busy = false, message = message) }
    }

    /** Re-reads the system trash; returns it, or null when it could not be read (shown as empty). */
    private suspend fun reload(): List<TrashedItem>? {
        val loaded = try {
            engine.loadTrash()
        } catch (_: SecurityException) {
            null
        }
        val items = loaded.orEmpty()
        val now = clock.millis()
        val rows = items.map { TrashRow(it, TrashExpiry.of(it.expiresSeconds, now)) }
        val ids = rows.mapTo(HashSet()) { it.item.id }
        _uiState.update { s -> s.copy(loading = false, rows = rows, selectedIds = s.selectedIds.filterTo(HashSet()) { it in ids }) }
        return loaded
    }

    private companion object {
        const val ASKED = "asked_to_empty"
    }
}
