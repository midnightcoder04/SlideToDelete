package app.slidetodelete.feature.smart

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.data.access.AllFilesAccess
import app.slidetodelete.data.access.FolderGrantRepository
import app.slidetodelete.data.delete.FileDeletionEngine
import app.slidetodelete.data.files.DownloadCategory
import app.slidetodelete.data.files.FileAccessMode
import app.slidetodelete.data.files.FileEntry
import app.slidetodelete.data.files.FilesRepository
import app.slidetodelete.data.files.byCategory
import app.slidetodelete.data.move.toMoveInput
import app.slidetodelete.data.smart.AgePreset
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.data.smart.SmartCleanupRepository
import app.slidetodelete.navigation.AppRoute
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
import java.io.File
import java.time.Clock
import javax.inject.Inject

/** A file row; [copyOf] names the original for repeated downloads. */
data class FileRow(val entry: FileEntry, val copyOf: String? = null)

sealed interface FilesEvent {
    data class Staged(val count: Int) : FilesEvent
    data class FoldersRemoved(val count: Int) : FilesEvent
    data object OpenMoves : FilesEvent
}

data class FilesCleanupUiState(
    val card: SmartCard,
    val mode: FileAccessMode = FileAccessMode.NONE,
    val scanning: Boolean = false,
    val scannedCount: Int = 0,
    val scanned: Boolean = false,
    val truncated: Boolean = false,
    val tab: DownloadCategory = DownloadCategory.COPY,
    val tabCounts: Map<DownloadCategory, Int> = emptyMap(),
    val agePreset: AgePreset = AgePreset.MONTHS_6,
    val rows: List<FileRow> = emptyList(),
    val folders: List<File> = emptyList(),
    /** Locations (paths or document URIs) of selected files, or paths of selected folders. */
    val selected: Set<String> = emptySet(),
    val selectedBytes: Long = 0L,
    val confirmRemove: Boolean = false,
    val busy: Boolean = false,
    val allFilesSupported: Boolean = false,
    val allFilesStatus: AccessStatus = AccessStatus.UNAVAILABLE,
) {
    val visibleKeys: List<String>
        get() = if (card == SmartCard.EMPTY_FOLDERS) folders.map { it.path } else rows.map { it.entry.location }
}

/** Downloads/documents and empty folders. Files are only staged here; they are deleted from Review. */
@HiltViewModel
class FilesCleanupViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val files: FilesRepository,
    private val grants: FolderGrantRepository,
    private val engine: FileDeletionEngine,
    access: AccessRepository,
    allFiles: AllFilesAccess,
    private val clock: Clock,
    private val moves: app.slidetodelete.data.move.MoveRepository,
) : ViewModel() {

    val card: SmartCard = SmartCard.fromKey(savedStateHandle.toRoute<AppRoute.SmartFiles>().card) ?: SmartCard.DOWNLOADS

    private data class Local(
        val tab: DownloadCategory = DownloadCategory.COPY,
        val agePreset: AgePreset = AgePreset.MONTHS_6,
        val selected: Set<String> = emptySet(),
        val confirmRemove: Boolean = false,
        val busy: Boolean = false,
    )

    private val local = MutableStateFlow(Local())
    private val allFilesSupported = allFiles.supported

    private val _events = Channel<FilesEvent>(Channel.BUFFERED)
    val events: Flow<FilesEvent> = _events.receiveAsFlow()

    val uiState: StateFlow<FilesCleanupUiState> = combine(files.state, local, access.state, grants.grants) { scan, l, accessState, _ ->
        val mode = files.accessMode()
        val base = FilesCleanupUiState(
            card = card,
            mode = mode,
            tab = l.tab,
            agePreset = l.agePreset,
            confirmRemove = l.confirmRemove,
            busy = l.busy,
            allFilesSupported = allFilesSupported,
            allFilesStatus = accessState[AccessTier.ALL_FILES],
        )
        val state = if (card == SmartCard.EMPTY_FOLDERS) {
            base.copy(
                scanning = scan.scanningEmptyFolders,
                scanned = scan.emptyFolders != null,
                folders = scan.emptyFolders?.folders.orEmpty(),
            )
        } else {
            val result = scan.downloads?.takeIf { it.mode == mode }
            val categories = result?.byCategory(l.agePreset.cutoffMillis(clock.instant(), clock.zone)).orEmpty()
            val originals = result?.copies?.associate { (copy, original) -> copy.location to original.name }.orEmpty()
            base.copy(
                scanning = scan.scanningDownloads,
                scannedCount = scan.scannedCount,
                scanned = result != null,
                truncated = result?.truncated == true,
                tabCounts = categories.mapValues { it.value.size },
                rows = categories[l.tab].orEmpty().map { FileRow(it, originals[it.location]) },
            )
        }
        val sizes = state.rows.associate { it.entry.location to it.entry.sizeBytes }
        val keys = state.visibleKeys.toHashSet()
        val effective = l.selected.filterTo(HashSet()) { it in keys }
        state.copy(selected = effective, selectedBytes = effective.sumOf { sizes[it] ?: 0L })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FilesCleanupUiState(card, allFilesSupported = allFilesSupported))

    fun onResume() {
        val s = files.state.value
        val mode = files.accessMode()
        if (card == SmartCard.EMPTY_FOLDERS) {
            if (mode == FileAccessMode.ALL_FILES && s.emptyFolders == null && !s.scanningEmptyFolders) scan()
        } else if (mode != FileAccessMode.NONE && !s.scanningDownloads && (s.downloads == null || s.downloads.mode != mode)) {
            scan()
        }
    }

    fun scan() {
        viewModelScope.launch { if (card == SmartCard.EMPTY_FOLDERS) files.scanEmptyFolders() else files.scanDownloads() }
    }

    fun onFolderPicked(uri: Uri) {
        if (grants.add(uri)) scan()
    }

    fun setTab(tab: DownloadCategory) = local.update { it.copy(tab = tab, selected = emptySet()) }

    fun setAgePreset(preset: AgePreset) = local.update { it.copy(agePreset = preset) }

    fun toggle(key: String) = local.update { it.copy(selected = if (key in it.selected) it.selected - key else it.selected + key) }

    fun selectAll() = local.update { it.copy(selected = it.selected + uiState.value.visibleKeys) }

    fun clearSelection() = local.update { it.copy(selected = emptySet()) }

    fun stageSelected() {
        val state = uiState.value
        val entries = state.rows.map { it.entry }.filter { it.location in state.selected }
        if (entries.isEmpty() || local.value.busy) return
        local.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val n = files.stage(entries, SmartCleanupRepository.sourceKey(card))
                local.update { it.copy(selected = it.selected - entries.map(FileEntry::location).toSet()) }
                _events.send(FilesEvent.Staged(n))
            } finally {
                local.update { it.copy(busy = false) }
            }
        }
    }

    /** Hands the selected files to the move queue (confirmed on the Moves screen). */
    fun moveSelected() {
        val state = uiState.value
        val entries = state.rows.map { it.entry }.filter { it.location in state.selected }
        if (entries.isEmpty() || local.value.busy) return
        local.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                moves.draftFiles(entries.map { it.toMoveInput() }, SmartCleanupRepository.sourceKey(card))
                local.update { it.copy(selected = emptySet()) }
                _events.send(FilesEvent.OpenMoves)
            } finally {
                local.update { it.copy(busy = false) }
            }
        }
    }

    fun requestRemoveFolders() = local.update { if (it.selected.isEmpty()) it else it.copy(confirmRemove = true) }

    fun dismissRemove() = local.update { it.copy(confirmRemove = false) }

    /** After in-app confirmation: removes the selected empty folders (each re-checked), then rescans. */
    fun confirmRemoveFolders() {
        val folders = uiState.value.folders.filter { it.path in uiState.value.selected }
        local.update { it.copy(confirmRemove = false, busy = true) }
        viewModelScope.launch {
            try {
                val n = engine.removeEmptyFolders(folders)
                local.update { it.copy(selected = emptySet()) }
                files.invalidate(downloads = false, emptyFolders = true)
                files.scanEmptyFolders()
                _events.send(FilesEvent.FoldersRemoved(n))
            } finally {
                local.update { it.copy(busy = false) }
            }
        }
    }
}
