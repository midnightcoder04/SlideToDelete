package app.slidetodelete.feature.dupfiles

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AllFilesAccess
import app.slidetodelete.data.access.FolderGrantRepository
import app.slidetodelete.data.dupfiles.DuplicateFileGroup
import app.slidetodelete.data.dupfiles.DuplicateFilesRepository
import app.slidetodelete.data.dupfiles.DuplicateFilesScheduler
import app.slidetodelete.data.dupfiles.DuplicateFilesState
import app.slidetodelete.data.files.FileAccessMode
import app.slidetodelete.data.files.FilesRepository
import app.slidetodelete.data.move.MoveRepository
import app.slidetodelete.data.move.toMoveInput
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.data.smart.SmartCleanupRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface DupFilesEvent {
    data class Staged(val count: Int) : DupFilesEvent
    data object OpenMoves : DupFilesEvent
}

data class DuplicateFilesUiState(
    val mode: FileAccessMode = FileAccessMode.NONE,
    val scan: DuplicateFilesState = DuplicateFilesState(),
    val groups: List<DuplicateFileGroup> = emptyList(),
    /** The copy kept per group (by hash): the default keeper unless the user picked another. */
    val keepers: Map<String, String> = emptyMap(),
    val selected: Set<String> = emptySet(),
    val busy: Boolean = false,
    val allFilesSupported: Boolean = false,
) {
    fun keeperOf(group: DuplicateFileGroup): String = keepers[group.hash] ?: group.defaultKeeper

    private val selectable: Map<String, Long> get() = groups.flatMap { g -> g.extras(keeperOf(g)) }.associate { it.key to it.sizeBytes }
    val selectedBytes: Long get() = selected.sumOf { selectable[it] ?: 0L }
    val reclaimable: Long get() = groups.sumOf { it.reclaimable(keeperOf(it)) }
    val extraCount: Int get() = groups.sumOf { it.extras(keeperOf(it)).size }
    val scanned: Boolean get() = scan.result != null && scan.result.mode == mode
}

/**
 * "Duplicate files": the scan (foreground work), groups with a suggested keeper the user can change, selection of
 * extra copies, and handing them to Review (staged files, app trash) or to the move queue. Library media in a group
 * are shown as kept and never selectable.
 */
@HiltViewModel
class DuplicateFilesViewModel @Inject constructor(
    private val repository: DuplicateFilesRepository,
    private val scheduler: DuplicateFilesScheduler,
    private val files: FilesRepository,
    private val grants: FolderGrantRepository,
    private val moves: MoveRepository,
    access: AccessRepository,
    allFiles: AllFilesAccess,
) : ViewModel() {

    private data class Local(val keepers: Map<String, String> = emptyMap(), val selected: Set<String> = emptySet(), val busy: Boolean = false)

    private val local = MutableStateFlow(Local())
    private val allFilesSupported = allFiles.supported

    private val _events = Channel<DupFilesEvent>(Channel.BUFFERED)
    val events: Flow<DupFilesEvent> = _events.receiveAsFlow()

    val uiState: StateFlow<DuplicateFilesUiState> = combine(repository.state, local, access.state, grants.grants) { scan, l, _, _ ->
        val mode = repository.accessMode()
        val groups = scan.result?.takeIf { it.mode == mode }?.groups.orEmpty()
        val base = DuplicateFilesUiState(mode, scan, groups, l.keepers, emptySet(), l.busy, allFilesSupported)
        val selectable = groups.flatMap { g -> g.extras(base.keeperOf(g)) }.mapTo(HashSet()) { it.key }
        base.copy(selected = l.selected.filterTo(HashSet()) { it in selectable })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DuplicateFilesUiState(allFilesSupported = allFilesSupported))

    fun onResume() {
        val s = repository.state.value
        val mode = repository.accessMode()
        if (mode != FileAccessMode.NONE && !s.running && (s.result == null || s.result.mode != mode)) scan()
    }

    fun scan() = scheduler.start()

    fun cancelScan() = scheduler.cancel()

    fun onFolderPicked(uri: Uri) {
        if (grants.add(uri)) scan()
    }

    fun setKeeper(group: DuplicateFileGroup, key: String) {
        if (group.members.firstOrNull { it.key == key }?.inLibrary == true) return
        local.update { it.copy(keepers = it.keepers + (group.hash to key), selected = it.selected - key) }
    }

    fun toggle(key: String) = local.update { it.copy(selected = if (key in it.selected) it.selected - key else it.selected + key) }

    fun selectExtras(group: DuplicateFileGroup) {
        val keys = group.extras(uiState.value.keeperOf(group)).map { it.key }
        local.update { it.copy(selected = it.selected + keys) }
    }

    fun selectAllExtras() {
        val state = uiState.value
        local.update { it.copy(selected = state.groups.flatMap { g -> g.extras(state.keeperOf(g)) }.mapTo(HashSet()) { m -> m.key }) }
    }

    fun clearSelection() = local.update { it.copy(selected = emptySet()) }

    private fun selectedEntries() = uiState.value.let { s ->
        s.groups.flatMap { g -> g.extras(s.keeperOf(g)) }.filter { it.key in s.selected }.mapNotNull { it.file }
    }

    /** Stages the selected copies; they are moved to the app trash from Review. */
    fun stageSelected() {
        val entries = selectedEntries()
        if (entries.isEmpty() || local.value.busy) return
        local.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val n = files.stage(entries, SmartCleanupRepository.sourceKey(SmartCard.DUPLICATE_FILES))
                repository.forget(entries.mapTo(HashSet()) { it.location })
                local.update { it.copy(selected = emptySet()) }
                _events.send(DupFilesEvent.Staged(n))
            } finally {
                local.update { it.copy(busy = false) }
            }
        }
    }

    /** Hands the selected copies to the move queue (confirmed on the Moves screen). */
    fun moveSelected() {
        val entries = selectedEntries()
        if (entries.isEmpty() || local.value.busy) return
        local.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                moves.draftFiles(entries.map { it.toMoveInput() }, SmartCleanupRepository.sourceKey(SmartCard.DUPLICATE_FILES))
                _events.send(DupFilesEvent.OpenMoves)
            } finally {
                local.update { it.copy(busy = false) }
            }
        }
    }
}
