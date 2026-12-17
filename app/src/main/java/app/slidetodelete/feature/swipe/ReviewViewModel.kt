package app.slidetodelete.feature.swipe

import android.app.PendingIntent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.db.StagedDeletionEntity
import app.slidetodelete.data.delete.DeletionEngine
import app.slidetodelete.data.delete.DeletionTarget
import app.slidetodelete.data.delete.RemovalMode
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.prefs.DeletionSettings
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.swipe.StagedMedia
import app.slidetodelete.data.swipe.SwipeRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A grid cell. Unselected cells were un-staged on this screen and can be re-selected until it closes. */
data class ReviewItem(val item: MediaItem, val row: StagedDeletionEntity, val selected: Boolean)

sealed interface CommitPhase {
    data object Idle : CommitPhase

    /** Waiting for the in-app confirmation (always for permanent deletion, optional for trash). */
    data class Confirming(val count: Int, val bytes: Long, val mode: RemovalMode) : CommitPhase

    /** System requests in flight; [done] of [total] items processed so far. */
    data class Working(val done: Int, val total: Int) : CommitPhase
}

sealed interface ReviewMessage {
    data class Done(val removedCount: Int, val removedBytes: Long, val mode: RemovalMode, val vanishedCount: Int) : ReviewMessage

    /** The user cancelled a system dialog; [removedCount] items from earlier batches were already removed. */
    data class Cancelled(val removedCount: Int, val stillStaged: Int) : ReviewMessage

    data object Failed : ReviewMessage
}

data class ReviewUiState(
    val loading: Boolean = true,
    val items: List<ReviewItem> = emptyList(),
    val settings: DeletionSettings = DeletionSettings(),
    val phase: CommitPhase = CommitPhase.Idle,
    val request: PendingIntent? = null,
    val message: ReviewMessage? = null,
) {
    val selected: List<ReviewItem> get() = items.filter { it.selected }
    val selectedBytes: Long get() = selected.sumOf { it.item.sizeBytes }
    val mode: RemovalMode get() = if (settings.skipTrash) RemovalMode.DELETE_PERMANENTLY else RemovalMode.TRASH
    val busy: Boolean get() = phase is CommitPhase.Working
}

@HiltViewModel
class ReviewViewModel @Inject constructor(
    private val repository: SwipeRepository,
    private val engine: DeletionEngine,
    preferences: UserPreferencesRepository,
) : ViewModel() {

    /** Items un-staged on this screen, kept so a second tap (or "select all") can restage them unchanged. */
    private val unstagedHere = MutableStateFlow<Map<Long, StagedMedia>>(emptyMap())
    private val commit = MutableStateFlow(CommitState())

    private data class CommitState(
        val phase: CommitPhase = CommitPhase.Idle,
        val request: PendingIntent? = null,
        val message: ReviewMessage? = null,
    )

    private val items = combine(repository.observeStagedMedia(), unstagedHere) { staged, unstaged ->
        val stagedIds = staged.mapTo(HashSet()) { it.item.id }
        (staged.map { ReviewItem(it.item, it.row, selected = true) } +
            unstaged.values.filter { it.item.id !in stagedIds }.map { ReviewItem(it.item, it.row, selected = false) })
            .sortedWith(compareByDescending<ReviewItem> { it.row.stagedAtMillis }.thenByDescending { it.item.id })
    }

    val uiState: StateFlow<ReviewUiState> = combine(items, preferences.deletionSettings, commit) { items, settings, c ->
        ReviewUiState(false, items, settings, c.phase, c.request, c.message)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReviewUiState())

    // Commit bookkeeping. Lives only in memory: if the process dies while a system dialog is open,
    // onRequestResult falls back to re-reading MediaStore for every staged item.
    private var mode = RemovalMode.TRASH
    private val pending = ArrayDeque<List<DeletionTarget>>()
    private var current: List<DeletionTarget>? = null
    private var total = 0
    private var removedCount = 0
    private var removedBytes = 0L
    private var vanishedCount = 0

    fun toggle(item: ReviewItem) {
        if (uiState.value.busy) return
        viewModelScope.launch {
            if (item.selected) {
                unstagedHere.update { it + (item.item.id to StagedMedia(item.item, item.row)) }
                repository.unstage(listOf(item.item.id))
            } else {
                repository.restage(listOf(item.row))
                unstagedHere.update { it - item.item.id }
            }
        }
    }

    fun selectAll() {
        if (uiState.value.busy) return
        viewModelScope.launch {
            val rows = unstagedHere.value.values.map { it.row }
            repository.restage(rows)
            unstagedHere.value = emptyMap()
        }
    }

    fun selectNone() {
        if (uiState.value.busy) return
        viewModelScope.launch {
            val selected = uiState.value.selected
            unstagedHere.update { map -> map + selected.associate { it.item.id to StagedMedia(it.item, it.row) } }
            repository.unstage(selected.map { it.item.id })
        }
    }

    fun onCommitClick() {
        val state = uiState.value
        if (state.busy || state.selected.isEmpty()) return
        val m = state.mode
        if (m == RemovalMode.DELETE_PERMANENTLY || state.settings.confirmBeforeCommit) {
            commit.update { it.copy(phase = CommitPhase.Confirming(state.selected.size, state.selectedBytes, m)) }
        } else {
            start(m)
        }
    }

    fun onConfirm() {
        val confirming = commit.value.phase as? CommitPhase.Confirming ?: return
        start(confirming.mode)
    }

    fun onDismissConfirm() {
        commit.update { it.copy(phase = CommitPhase.Idle) }
    }

    fun onRequestLaunched() {
        commit.update { it.copy(request = null) }
    }

    fun onRequestResult(confirmed: Boolean) {
        viewModelScope.launch {
            val batch = current
            if (batch == null) {
                // Process was recreated while the dialog was open: reconcile everything still staged.
                engine.prepare(repository.observeStagedMedia().first().map { it.item.id })
                engine.finish()
                commit.value = CommitState()
                return@launch
            }
            current = null
            val outcome = engine.settle(batch)
            removedCount += outcome.removedCount
            removedBytes += outcome.removedBytes
            updateProgress()
            when {
                !confirmed -> finish(ReviewMessage.Cancelled(removedCount, outcome.remainingIds.size + pending.sumOf { it.size }))
                pending.isNotEmpty() -> next()
                else -> finish(ReviewMessage.Done(removedCount, removedBytes, mode, vanishedCount))
            }
        }
    }

    fun onMessageShown() {
        commit.update { it.copy(message = null) }
    }

    private fun start(m: RemovalMode) {
        mode = m
        pending.clear()
        current = null
        removedCount = 0
        removedBytes = 0L
        vanishedCount = 0
        val ids = uiState.value.selected.map { it.item.id }
        commit.value = CommitState(phase = CommitPhase.Working(0, ids.size))
        viewModelScope.launch {
            val plan = try {
                engine.prepare(ids)
            } catch (_: SecurityException) {
                finish(ReviewMessage.Failed)
                return@launch
            }
            vanishedCount = plan.vanishedIds.size
            total = plan.itemCount
            pending.addAll(plan.batches)
            if (pending.isEmpty()) finish(ReviewMessage.Done(0, 0L, mode, vanishedCount)) else next()
        }
    }

    private suspend fun next() {
        val batch = pending.removeFirst()
        current = batch
        try {
            val request = engine.requestFor(batch, mode)
            commit.update { it.copy(request = request) }
        } catch (_: SecurityException) {
            current = null
            finish(ReviewMessage.Failed)
        } catch (_: IllegalArgumentException) {
            // MediaStore rejects URIs it no longer recognises; settle so vanished ones are cleared.
            engine.settle(batch)
            current = null
            finish(ReviewMessage.Failed)
        }
    }

    private fun updateProgress() {
        commit.update { it.copy(phase = CommitPhase.Working((total - pending.sumOf { b -> b.size }).coerceAtLeast(0), total)) }
    }

    private fun finish(message: ReviewMessage) {
        pending.clear()
        if (removedCount > 0 || vanishedCount > 0) engine.finish()
        commit.value = CommitState(message = message)
    }
}
