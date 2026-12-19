package app.slidetodelete.feature.map

import androidx.lifecycle.ViewModel
import app.slidetodelete.data.protect.StageOutcome
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.map.FileKind
import app.slidetodelete.data.map.MapFile
import app.slidetodelete.data.map.MapState
import app.slidetodelete.data.map.StorageMapRepository
import app.slidetodelete.data.map.StorageNode
import app.slidetodelete.data.map.StorageTree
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
import javax.inject.Inject

enum class MapView { FOLDERS, TYPES }

/** One rectangle of the treemap. [path] is set for folders that can be opened. */
data class TileItem(val key: String, val label: String?, val bytes: Long, val kind: FileKind, val path: String?, val isRest: Boolean = false)

sealed interface MapEvent {
    data class Navigate(val route: Any) : MapEvent
    data class Staged(val outcome: StageOutcome) : MapEvent
}

data class MapUiState(
    val map: MapState = MapState(),
    val path: String = "",
    val view: MapView = MapView.FOLDERS,
    val node: StorageNode? = null,
    val tiles: List<TileItem> = emptyList(),
    /** Type filter of the file list (by-type view). */
    val kind: FileKind? = null,
    val largest: List<MapFile> = emptyList(),
    val selected: Set<String> = emptySet(),
    val busy: Boolean = false,
) {
    val crumbs: List<String> get() = if (path.isEmpty()) emptyList() else path.split('/')
    val selectedFiles: List<MapFile> get() = largest.filter { it.path in selected }
}

@HiltViewModel
class StorageMapViewModel @Inject constructor(
    private val repository: StorageMapRepository,
) : ViewModel() {

    private data class Local(val path: String = "", val view: MapView = MapView.FOLDERS, val kind: FileKind? = null, val selected: Set<String> = emptySet(), val busy: Boolean = false)

    private val local = MutableStateFlow(Local())
    private val _events = Channel<MapEvent>(Channel.BUFFERED)
    val events: Flow<MapEvent> = _events.receiveAsFlow()

    val uiState: StateFlow<MapUiState> = combine(repository.state, local) { map, l ->
        val root = map.root
        // A folder that vanished after a refresh: fall back to the nearest ancestor that still exists.
        val path = generateSequence(l.path) { p -> if (p.isEmpty()) null else p.substringBeforeLast('/', "") }
            .firstOrNull { root != null && StorageTree.find(root, it) != null } ?: ""
        val node = root?.let { StorageTree.find(it, path) }
        val largest = when {
            node == null -> emptyList()
            l.view == MapView.TYPES && l.kind != null -> StorageTree.filesUnder(map.files, path)
                .filter { it.kind == l.kind }
                .sortedByDescending { it.sizeBytes }
                .take(StorageTree.TOP_FILES)
            else -> node.largestFiles
        }
        MapUiState(
            map = map,
            path = path,
            view = l.view,
            node = node,
            tiles = node?.let { tiles(it, l.view) }.orEmpty(),
            kind = l.kind,
            largest = largest,
            selected = l.selected.filterTo(HashSet()) { sel -> largest.any { it.path == sel } },
            busy = l.busy,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MapUiState())

    init {
        repository.refresh()
    }

    fun rescan(full: Boolean) = repository.refresh(full)

    fun open(path: String) = local.update { it.copy(path = path, selected = emptySet(), kind = null) }

    fun onTile(tile: TileItem) {
        when {
            tile.path != null -> open(tile.path)
            uiState.value.view == MapView.TYPES -> local.update { it.copy(kind = if (it.kind == tile.kind) null else tile.kind, selected = emptySet()) }
        }
    }

    fun setView(view: MapView) = local.update { it.copy(view = view, kind = null, selected = emptySet()) }

    fun toggle(file: MapFile) {
        if (!repository.stageable(file)) return
        local.update { if (file.path in it.selected) it.copy(selected = it.selected - file.path) else it.copy(selected = it.selected + file.path) }
    }

    fun stageable(file: MapFile): Boolean = repository.stageable(file)

    fun stageSelected() = act {
        val outcome = repository.stage(uiState.value.selectedFiles)
        local.update { it.copy(selected = emptySet()) }
        MapEvent.Staged(outcome)
    }

    fun openInBrowse() = act { MapEvent.Navigate(AppRoute.Browse(smartSet = repository.browseSet(uiState.value.path))) }

    private fun act(block: suspend () -> MapEvent) {
        if (local.value.busy) return
        local.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                _events.send(block())
            } finally {
                local.update { it.copy(busy = false) }
            }
        }
    }

    companion object {
        /** Folders drawn individually; the rest are merged into one tile so huge folders stay fast and readable. */
        const val MAX_TILES = 60

        fun tiles(node: StorageNode, view: MapView): List<TileItem> = when (view) {
            MapView.TYPES -> node.byKind.filterValues { it > 0 }.entries.sortedByDescending { it.value }
                .map { (kind, bytes) -> TileItem("kind-$kind", null, bytes, kind, path = null) }
            MapView.FOLDERS -> {
                val folders = node.children.filter { it.bytes > 0 }
                val shown = folders.take(MAX_TILES).map { TileItem("dir-${it.path}", it.name, it.bytes, it.dominantKind, it.path) }
                val rest = folders.drop(MAX_TILES)
                buildList {
                    addAll(shown)
                    if (rest.isNotEmpty()) add(TileItem("rest", null, rest.sumOf { it.bytes }, FileKind.OTHER, path = null, isRest = true))
                    if (node.ownBytes > 0) add(TileItem("own", null, node.ownBytes, node.ownKind(), path = null))
                }
            }
        }

        /** Dominant kind of the files directly in [this] folder (not its sub-folders). */
        private fun StorageNode.ownKind(): FileKind {
            val own = HashMap<FileKind, Long>(byKind)
            children.forEach { child -> child.byKind.forEach { (k, v) -> own[k] = (own[k] ?: 0L) - v } }
            return own.filterValues { it > 0 }.maxByOrNull { it.value }?.key ?: dominantKind
        }
    }
}
