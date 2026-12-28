package app.slidetodelete.feature.swipe

import java.time.Clock
import app.slidetodelete.data.delete.TrashedItem
import app.slidetodelete.data.delete.RestoreJustTrashed
import app.slidetodelete.data.delete.DeletionPlanner
import android.app.PendingIntent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.db.StagedDeletionEntity
import app.slidetodelete.data.delete.DeletionEngine
import app.slidetodelete.data.delete.DeletionTarget
import app.slidetodelete.data.delete.FileCommitOutcome
import app.slidetodelete.data.delete.FileDeletionEngine
import app.slidetodelete.data.db.StagedFileEntity
import app.slidetodelete.data.files.FilesRepository
import app.slidetodelete.data.delete.RemovalMode
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.db.PendingCounts
import app.slidetodelete.data.move.AlbumMoveEngine
import app.slidetodelete.data.move.MoveRepository
import app.slidetodelete.data.protect.FavoriteRequester
import app.slidetodelete.data.prefs.DeletionSettings
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.swipe.StagedMedia
import app.slidetodelete.data.swipe.SwipeRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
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

/** A staged non-media file; same un-stage/re-select behaviour as [ReviewItem]. */
data class ReviewFile(val row: StagedFileEntity, val selected: Boolean)

sealed interface CommitPhase {
    data object Idle : CommitPhase

    /**
     * Waiting for the in-app confirmation (always for permanent deletion, optional for trash). [mediaCount] items go
     * to the system trash and [fileCount] files to the app's own trash, which the dialog words differently.
     */
    data class Confirming(val count: Int, val bytes: Long, val mode: RemovalMode, val mediaCount: Int = count, val fileCount: Int = 0) :
        CommitPhase

    /** System requests in flight; [done] of [total] items processed so far. */
    data class Working(val done: Int, val total: Int) : CommitPhase
}

sealed interface ReviewMessage {
    /** [files] is what happened to staged non-media files in the same commit, if any were selected. */
    data class Done(
        val removedCount: Int,
        val removedBytes: Long,
        val mode: RemovalMode,
        val vanishedCount: Int,
        val files: FileCommitOutcome? = null,
    ) : ReviewMessage

    /** The user cancelled a system dialog; [removedCount] items from earlier batches were already removed. */
    data class Cancelled(val removedCount: Int, val stillStaged: Int, val files: FileCommitOutcome? = null) : ReviewMessage

    data object Failed : ReviewMessage

    /** After "Restore these": [restored] items are back, [stillInTrash] are not (cancelled or refused). */
    data class Restored(val restored: Int, val stillInTrash: Int) : ReviewMessage
}

/** [ADDED]: what was put on the delete list last comes first. */
enum class ReviewSort { ADDED, SIZE }

data class ReviewUiState(
    val loading: Boolean = true,
    val items: List<ReviewItem> = emptyList(),
    val files: List<ReviewFile> = emptyList(),
    val settings: DeletionSettings = DeletionSettings(),
    val phase: CommitPhase = CommitPhase.Idle,
    val request: PendingIntent? = null,
    val message: ReviewMessage? = null,
    /** Set once a commit removed something: the screen shows a success state instead of the (now stale) grid. */
    val completed: ReviewMessage.Done? = null,
    /** "Restore these" is running. */
    val restoring: Boolean = false,
    val sort: ReviewSort = ReviewSort.ADDED,
) {
    val selected: List<ReviewItem> get() = items.filter { it.selected }
    val selectedFiles: List<ReviewFile> get() = files.filter { it.selected }

    /** Media plus files. */
    val selectedCount: Int get() = selected.size + selectedFiles.size
    val selectedBytes: Long get() = selected.sumOf { it.item.sizeBytes } + selectedFiles.sumOf { it.row.sizeBytes }
    val isEmpty: Boolean get() = items.isEmpty() && files.isEmpty()
    val allSelected: Boolean get() = items.all { it.selected } && files.all { it.selected }
    val mode: RemovalMode get() = if (settings.skipTrash) RemovalMode.DELETE_PERMANENTLY else RemovalMode.TRASH
    val busy: Boolean get() = phase is CommitPhase.Working
}

@HiltViewModel
class ReviewViewModel @Inject constructor(
    private val repository: SwipeRepository,
    private val engine: DeletionEngine,
    private val fileEngine: FileDeletionEngine,
    private val filesRepository: FilesRepository,
    preferences: UserPreferencesRepository,
    private val moves: MoveRepository,
    private val clock: Clock,
    favorites: FavoriteRequester,
    albumMoves: AlbumMoveEngine,
) : ViewModel() {

    // --- Favourites and album moves queued by swipes ------------------------------------------------------

    private val applier = PendingActionsApplier(viewModelScope, favorites, albumMoves)

    /** Favourites and album moves still waiting for their system request (normally applied when leaving a deck). */
    val pendingActions: StateFlow<PendingCounts> = repository.observePendingCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PendingCounts(0, 0))

    val applyRequest: StateFlow<PendingIntent?> = applier.request
    val applying: StateFlow<Boolean> = applier.working

    private val _applied = MutableStateFlow<ApplySummary?>(null)

    /** The outcome of "Apply now", shown once. */
    val applied: StateFlow<ApplySummary?> = _applied

    fun applyPending() = applier.start { _applied.value = it }

    fun onApplyLaunched() = applier.onLaunched()

    fun onApplyResult(granted: Boolean) = applier.onResult(granted)

    fun onAppliedShown() {
        _applied.value = null
    }

    private val _moveEvents = Channel<Int>(Channel.BUFFERED)

    /** Emits the protected-skipped count when the selection was drafted for moving; the screen opens Moves. */
    val moveEvents: Flow<Int> = _moveEvents.receiveAsFlow()

    /**
     * "Move these instead": drafts the selected staged media and files for the move queue. They stay staged until the
     * user confirms on the Moves screen, which un-stages them.
     */
    fun moveInstead() {
        val state = uiState.value
        if (state.busy || state.selectedCount == 0) return
        viewModelScope.launch {
            val outcome = moves.draftStaged(state.selected.map { it.item.id }, state.selectedFiles.map { it.row })
            _moveEvents.send(outcome.protectedSkipped)
        }
    }

    /** Files un-staged on this screen, by location, so they can be re-selected unchanged. */
    private val unstagedFilesHere = MutableStateFlow<Map<String, StagedFileEntity>>(emptyMap())

    /**
     * Items un-staged on this screen, kept so a second tap (or "select all") can restage them unchanged. Restaging
     * leaves the entry here: [items] prefers the staged row, and dropping the entry before Room reports that row would
     * make the item (or, if it is the only one, the whole list) vanish for a moment. [start] drops them.
     */
    private val unstagedHere = MutableStateFlow<Map<Long, StagedMedia>>(emptyMap())
    private val commit = MutableStateFlow(CommitState())

    private data class CommitState(
        val phase: CommitPhase = CommitPhase.Idle,
        val request: PendingIntent? = null,
        val message: ReviewMessage? = null,
        val completed: ReviewMessage.Done? = null,
        val restoring: Boolean = false,
    )

    private val sort = MutableStateFlow(ReviewSort.ADDED)

    fun setSort(value: ReviewSort) {
        sort.value = value
    }

    private val items = combine(repository.observeStagedMedia(), unstagedHere, sort) { staged, unstaged, sort ->
        val stagedIds = staged.mapTo(HashSet()) { it.item.id }
        (staged.map { ReviewItem(it.item, it.row, selected = true) } +
            unstaged.values.filter { it.item.id !in stagedIds }.map { ReviewItem(it.item, it.row, selected = false) })
            .sortedWith(
                compareByDescending<ReviewItem> { if (sort == ReviewSort.SIZE) it.item.sizeBytes else it.row.stagedAtMillis }
                    .thenByDescending { it.item.id },
            )
    }

    private val files = combine(filesRepository.observeStagedFiles(), unstagedFilesHere, sort) { staged, unstaged, sort ->
        val stagedKeys = staged.mapTo(HashSet()) { it.location }
        (staged.map { ReviewFile(it, selected = true) } +
            unstaged.values.filter { it.location !in stagedKeys }.map { ReviewFile(it, selected = false) })
            .sortedWith(
                compareByDescending<ReviewFile> { if (sort == ReviewSort.SIZE) it.row.sizeBytes else it.row.stagedAtMillis }
                    .thenBy { it.row.location },
            )
    }

    val uiState: StateFlow<ReviewUiState> = combine(items, files, preferences.deletionSettings, commit, sort) { items, files, settings, c, sort ->
        ReviewUiState(false, items, files, settings, c.phase, c.request, c.message, c.completed, c.restoring, sort)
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
    private var fileOutcome: FileCommitOutcome? = null

    // What the last commit moved to the trash, for "Restore these" on the page that follows it.
    private var startedMillis = 0L
    private val trashedIds = HashSet<Long>()
    private var trashedFiles: List<StagedFileEntity> = emptyList()

    /** Media being restored; null when no restore is running. */
    private var restoreTargets: List<TrashedItem>? = null
    private val restorePending = ArrayDeque<List<TrashedItem>>()
    private var restoredFiles = 0
    private var filesLeft = 0

    fun toggle(item: ReviewItem) {
        if (uiState.value.busy) return
        viewModelScope.launch {
            if (item.selected) {
                unstagedHere.update { it + (item.item.id to StagedMedia(item.item, item.row)) }
                repository.unstage(listOf(item.item.id))
            } else {
                repository.restage(listOf(item.row))
            }
        }
    }

    fun toggleFile(file: ReviewFile) {
        if (uiState.value.busy) return
        viewModelScope.launch {
            if (file.selected) {
                unstagedFilesHere.update { it + (file.row.location to file.row) }
                filesRepository.unstage(listOf(file.row.location))
            } else {
                filesRepository.restage(listOf(file.row))
            }
        }
    }

    fun selectAll() {
        if (uiState.value.busy) return
        viewModelScope.launch {
            val rows = unstagedHere.value.values.map { it.row }
            repository.restage(rows)
            filesRepository.restage(unstagedFilesHere.value.values)
        }
    }

    fun selectNone() {
        if (uiState.value.busy) return
        viewModelScope.launch {
            val selected = uiState.value.selected
            unstagedHere.update { map -> map + selected.associate { it.item.id to StagedMedia(it.item, it.row) } }
            repository.unstage(selected.map { it.item.id })
            val selectedFiles = uiState.value.selectedFiles.map { it.row }
            unstagedFilesHere.update { map -> map + selectedFiles.associateBy { it.location } }
            filesRepository.unstage(selectedFiles.map { it.location })
        }
    }

    fun onCommitClick() = ask(uiState.value.mode)

    /** "Delete permanently instead": skips the trash this once, whatever the setting says. Always asks first. */
    fun onDeletePermanentlyClick() = ask(RemovalMode.DELETE_PERMANENTLY)

    private fun ask(m: RemovalMode) {
        val state = uiState.value
        if (state.busy || state.selectedCount == 0) return
        if (m == RemovalMode.DELETE_PERMANENTLY || state.settings.confirmBeforeCommit) {
            commit.update {
                it.copy(phase = CommitPhase.Confirming(state.selectedCount, state.selectedBytes, m, state.selected.size, state.selectedFiles.size))
            }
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
            if (restoreTargets != null) {
                if (confirmed && restorePending.isNotEmpty()) nextRestore() else finishRestore()
                return@launch
            }
            val batch = current
            if (batch == null) {
                // Process was recreated while the dialog was open: reconcile everything still staged.
                engine.prepare(repository.observeStagedMedia().first().map { it.item.id })
                engine.finish()
                commit.value = CommitState()
                return@launch
            }
            current = null
            val outcome = engine.settle(batch, mode)
            removedCount += outcome.removedCount
            removedBytes += outcome.removedBytes
            trashedIds += outcome.removedIds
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

    // --- Restoring what was just trashed --------------------------------------------------------------------

    /** "Restore these" on the page after a commit: takes back exactly what that commit moved to the trash. */
    fun restoreJustTrashed() {
        val state = commit.value
        if (state.restoring || state.completed?.mode != RemovalMode.TRASH) return
        commit.update { it.copy(restoring = true) }
        viewModelScope.launch {
            restoredFiles = 0
            filesLeft = 0
            if (trashedFiles.isNotEmpty()) {
                // The app trash needs no system dialog.
                val records = RestoreJustTrashed.files(fileEngine.observeTrashed().first(), trashedFiles, startedMillis)
                val outcome = fileEngine.restore(records)
                restoredFiles = outcome.doneCount
                filesLeft = outcome.failedCount
                if (outcome.doneCount > 0) filesRepository.invalidate()
            }
            val targets = RestoreJustTrashed.media(loadTrashOrNull().orEmpty(), trashedIds)
            restoreTargets = targets
            restorePending.clear()
            restorePending.addAll(targets.chunked(DeletionPlanner.MAX_BATCH))
            if (restorePending.isEmpty()) finishRestore() else nextRestore()
        }
    }

    private suspend fun nextRestore() {
        val batch = restorePending.removeFirst()
        try {
            val request = engine.restoreRequest(batch)
            commit.update { it.copy(request = request) }
        } catch (_: SecurityException) {
            finishRestore()
        } catch (_: IllegalArgumentException) {
            finishRestore()
        }
    }

    /** Re-reads the trash and reports what really left it, whatever the system dialog returned. */
    private suspend fun finishRestore() {
        val targets = restoreTargets.orEmpty()
        restoreTargets = null
        restorePending.clear()
        val trash = loadTrashOrNull()
        val stillTrashed = trash?.mapTo(HashSet()) { it.id }
        // Unreadable trash: claim nothing.
        val back = if (stillTrashed == null) emptyList() else targets.filter { it.id !in stillTrashed }
        if (back.isNotEmpty()) {
            engine.settleLeftTrash(back)
            engine.finish()
            trashedIds -= back.mapTo(HashSet()) { it.id }
        }
        val message = ReviewMessage.Restored(back.size + restoredFiles, trashedIds.size + filesLeft)
        // Everything is back: nothing left to be done with. Otherwise the page stays, so it can be tried again.
        commit.update { CommitState(message = message, completed = it.completed.takeIf { message.stillInTrash > 0 }) }
    }

    private suspend fun loadTrashOrNull(): List<TrashedItem>? = try {
        engine.loadTrash()
    } catch (_: SecurityException) {
        null
    }

    private fun start(m: RemovalMode) {
        mode = m
        startedMillis = clock.millis()
        trashedIds.clear()
        trashedFiles = emptyList()
        pending.clear()
        current = null
        removedCount = 0
        removedBytes = 0L
        vanishedCount = 0
        fileOutcome = null
        val ids = uiState.value.selected.map { it.item.id }
        val stagedFiles = uiState.value.selectedFiles.map { it.row }
        // What is about to be removed must not reappear as "kept" once its staged row is gone.
        unstagedHere.update { it - ids.toSet() }
        unstagedFilesHere.update { map -> map - stagedFiles.map { it.location }.toSet() }
        commit.value = CommitState(phase = CommitPhase.Working(0, ids.size + stagedFiles.size))
        viewModelScope.launch {
            // Files first: they need no system dialog. Skip trash was confirmed in-app before start().
            if (stagedFiles.isNotEmpty()) {
                val outcome = fileEngine.commit(stagedFiles, permanently = m == RemovalMode.DELETE_PERMANENTLY) { done ->
                    commit.update { it.copy(phase = CommitPhase.Working(done, ids.size + stagedFiles.size)) }
                }
                fileOutcome = outcome
                if (outcome.doneCount > 0) trashedFiles = stagedFiles
                if (outcome.doneCount > 0) filesRepository.invalidate()
            }
            if (ids.isEmpty()) {
                finish(ReviewMessage.Done(0, 0L, mode, 0))
                return@launch
            }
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
            engine.settle(batch, mode)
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
        val files = fileOutcome
        val full = when (message) {
            is ReviewMessage.Done -> message.copy(files = files)
            is ReviewMessage.Cancelled -> message.copy(files = files)
            ReviewMessage.Failed, is ReviewMessage.Restored -> message
        }
        val removedAnything = full is ReviewMessage.Done && (full.removedCount > 0 || (files?.doneCount ?: 0) > 0)
        if (removedAnything) {
            // Success: the items un-staged on this screen are simply kept now, so stop showing them as re-selectable.
            unstagedHere.value = emptyMap()
            unstagedFilesHere.value = emptyMap()
            commit.value = CommitState(completed = full as ReviewMessage.Done)
        } else {
            commit.value = CommitState(message = full)
        }
    }
}
