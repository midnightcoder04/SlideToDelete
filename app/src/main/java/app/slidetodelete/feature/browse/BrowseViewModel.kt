package app.slidetodelete.feature.browse

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import app.slidetodelete.data.browse.BrowseQuery
import app.slidetodelete.data.browse.BrowseQueryCodec
import app.slidetodelete.data.browse.browseQuery
import app.slidetodelete.data.browse.BrowseRepository
import app.slidetodelete.data.browse.CustomDeckRepository
import app.slidetodelete.data.browse.FilterSpec
import app.slidetodelete.data.browse.SavedFilter
import app.slidetodelete.data.browse.Selection
import app.slidetodelete.data.compress.CompressionRepository
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.browse.ShareBatch
import app.slidetodelete.data.db.BrowseRow
import app.slidetodelete.data.db.FilterSummaryRow
import app.slidetodelete.data.db.FolderDeckRow
import app.slidetodelete.data.db.toModel
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.protect.StageOutcome
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.MediaFilter
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.navigation.AppRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.YearMonth
import javax.inject.Inject

/** How items are grouped under headers; follows the sort order. */
sealed interface GroupKey {
    data class Month(val month: YearMonth) : GroupKey
    data class Folder(val bucketId: Long?, val name: String?) : GroupKey
}

/** One cell of the browser grid: an item, or a full-width group header. */
sealed interface BrowseEntry {
    data class Item(
        val item: MediaItem,
        val isKept: Boolean,
        val isStaged: Boolean,
        val group: GroupKey?,
        /** Favourite or in a protected album: shield badge, and staging skips it. */
        val isProtected: Boolean = false,
    ) : BrowseEntry
    data class Header(val group: GroupKey) : BrowseEntry
}

/** One-shot effects the screen performs (navigation, share sheet, snackbars). */
sealed interface BrowseEvent {
    data class OpenDeck(val deckId: DeckId) : BrowseEvent
    data class Compress(val selectionSet: String) : BrowseEvent
    data class Share(val batch: ShareBatch) : BrowseEvent
    data class Staged(val outcome: StageOutcome) : BrowseEvent
    data class Kept(val count: Int) : BrowseEvent
    data class FilterSaved(val name: String) : BrowseEvent
    data object NothingSelected : BrowseEvent
    data class Trim(val mediaId: Long) : BrowseEvent

    /** "Trim" needs exactly one video selected. */
    data object NotOneVideo : BrowseEvent

    /** The selection was drafted for moving; open the Moves screen. [outcome] says how many protected items were left out. */
    data class Move(val outcome: app.slidetodelete.data.move.DraftOutcome) : BrowseEvent
}

data class BrowseUiState(
    val query: BrowseQuery = BrowseQuery(),
    /** Search box text; applied to the filter after a short pause. */
    val nameInput: String = "",
    /** 0 for the list layout, otherwise grid columns. */
    val columns: Int = UserPreferencesRepository.DEFAULT_BROWSE_COLUMNS,
    val groupHeaders: Boolean = true,
    /** Null while the first count is loading. */
    val summary: FilterSummaryRow? = null,
    val selection: Selection = Selection.None,
    val folders: List<FolderDeckRow> = emptyList(),
    /** Months that have items, newest first, for the year/month date filter. */
    val months: List<YearMonth> = emptyList(),
    val saved: List<SavedFilter> = emptyList(),
    /** The saved filter the current filter and sort are identical to, if any. */
    val appliedSaved: SavedFilter? = null,
    val busy: Boolean = false,
) {
    val selecting: Boolean get() = selection.active
    val selectedCount: Int get() = selection.count(summary?.itemCount ?: 0)
    val selectedBytes: Long get() = selection.bytes(summary?.totalBytes ?: 0L)

    /** Headers are shown for date sorts (by month) and the folder sort. */
    val grouped: Boolean get() = groupHeaders && groupable(query.sort)

    companion object {
        fun groupable(order: DeckOrder) = order == DeckOrder.NEWEST || order == DeckOrder.OLDEST || order == DeckOrder.FOLDER
    }
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class BrowseViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val repository: BrowseRepository,
    private val customDecks: CustomDeckRepository,
    private val preferences: UserPreferencesRepository,
    private val compression: CompressionRepository,
    private val moves: app.slidetodelete.data.move.MoveRepository,
    swipeRepository: SwipeRepository,
    private val clock: Clock,
) : ViewModel() {

    // The filter and sort survive process death as JSON in the saved state.
    private val restoredQuery: BrowseQuery? = savedStateHandle.get<String>(KEY_QUERY)?.let(BrowseQueryCodec::decode)
    private val route = savedStateHandle.toRoute<AppRoute.Browse>()
    private val deck: DeckId? = route.deckKey?.let(DeckId::parse)
    private val initialQuery: BrowseQuery = restoredQuery
        ?: deck?.browseQuery()
        ?: BrowseQuery(filter = FilterSpec(bucketIds = setOfNotNull(route.bucketId), smartSet = route.smartSet))

    private val query = MutableStateFlow(initialQuery)
    private val nameInput = MutableStateFlow(initialQuery.filter.nameQuery)
    private val groupHeaders = MutableStateFlow(savedStateHandle.get<Boolean>(KEY_GROUPS) ?: true)
    private val selection = MutableStateFlow(Selection.None)
    private val busy = MutableStateFlow(false)

    private val _events = Channel<BrowseEvent>(Channel.BUFFERED)
    val events: Flow<BrowseEvent> = _events.receiveAsFlow()

    /**
     * The SQL-level filter for the current query, with relative dates fixed at the moment the filter changed.
     * The grid, the summary and every bulk action read this one value, so "select all" acts on exactly what
     * the summary counted.
     */
    private val active: StateFlow<Pair<BrowseQuery, MediaFilter>> = query
        .map { q -> q to q.filter.toMediaFilter(clock.instant(), clock.zone) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialQuery to initialQuery.filter.toMediaFilter(clock.instant(), clock.zone))

    val pages: Flow<PagingData<BrowseEntry>> = combine(active, groupHeaders) { a, g -> a to g }
        .flatMapLatest { (a, grouped) ->
            val (q, filter) = a
            val groupOf = groupFunction(q.sort, grouped)
            repository.pages(filter, q.sort).map { data -> data.toEntries(groupOf) }
        }
        // The row mapping and month headers run in the scope that caches them; keep that work off the main thread.
        .cachedIn(CoroutineScope(viewModelScope.coroutineContext + Dispatchers.Default))

    private val summary = active
        .flatMapLatest { (_, filter) -> repository.observeSummary(filter).map<FilterSummaryRow, FilterSummaryRow?> { it }.onStart { emit(null) } }

    private val library = combine(
        swipeRepository.observeFolderDecks(),
        swipeRepository.observeMonthDecks().map { rows ->
            rows.mapNotNull { row -> runCatching { YearMonth.parse(row.month) }.getOrNull() }
        },
        customDecks.observeSaved(),
    ) { folders, months, saved -> Triple(folders, months, saved) }

    private val view = combine(query, nameInput, preferences.browseColumns, groupHeaders) { q, name, columns, groups ->
        ViewSettings(q, name, columns, groups)
    }

    private data class ViewSettings(val query: BrowseQuery, val nameInput: String, val columns: Int, val groups: Boolean)

    val uiState: StateFlow<BrowseUiState> = combine(view, summary, library, selection, busy) { v, sum, (folders, months, saved), sel, b ->
        BrowseUiState(
            query = v.query,
            nameInput = v.nameInput,
            columns = v.columns,
            groupHeaders = v.groups,
            summary = sum,
            selection = sel,
            folders = folders,
            months = months,
            saved = saved,
            appliedSaved = saved.firstOrNull { sameQuery(it.query, v.query) },
            busy = b,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BrowseUiState(query = initialQuery, nameInput = initialQuery.filter.nameQuery))

    init {
        // A saved filter's own query is in the database.
        if (restoredQuery == null && deck is DeckId.Custom) {
            viewModelScope.launch {
                customDecks.load(deck)?.let { stored ->
                    query.value = stored.query
                    nameInput.value = stored.query.filter.nameQuery
                }
            }
        }
        query.onEach { savedStateHandle[KEY_QUERY] = BrowseQueryCodec.encode(it) }.launchIn(viewModelScope)
        // A select-all selection is relative to the filter, so any filter change starts over.
        query.map { it.filter }.distinctUntilChanged().drop(1).onEach { selection.value = Selection.None }.launchIn(viewModelScope)
        nameInput.debounce(SEARCH_DEBOUNCE_MILLIS).distinctUntilChanged()
            .onEach { text -> query.update { q -> q.copy(filter = q.filter.copy(nameQuery = text)) } }
            .launchIn(viewModelScope)
    }

    // --- Filter and view ---------------------------------------------------------------------------

    fun updateFilter(transform: (FilterSpec) -> FilterSpec) {
        query.update { it.copy(filter = transform(it.filter)) }
    }

    fun resetFilters() {
        nameInput.value = ""
        query.update { it.copy(filter = FilterSpec()) }
    }

    fun setNameInput(text: String) {
        nameInput.value = text
    }

    fun setSort(order: DeckOrder) {
        query.update { it.copy(sort = order) }
    }

    fun setColumns(columns: Int) {
        viewModelScope.launch { preferences.setBrowseColumns(columns) }
    }

    fun setGroupHeaders(enabled: Boolean) {
        groupHeaders.value = enabled
        savedStateHandle[KEY_GROUPS] = enabled
    }

    // --- Selection ---------------------------------------------------------------------------------

    fun toggle(item: MediaItem) {
        selection.update { it.toggle(item.id, item.sizeBytes) }
    }

    /** Replaces the whole selection; used by drag-to-select, which works from a snapshot taken at drag start. */
    fun setSelection(newSelection: Selection) {
        selection.value = newSelection
    }

    fun selectAll() {
        selection.value = Selection.All
    }

    fun invertSelection() {
        selection.update { it.invert() }
    }

    fun clearSelection() {
        selection.value = Selection.None
    }

    // --- Bulk actions ------------------------------------------------------------------------------

    fun stageSelected() = bulk { sel, (q, filter) ->
        val outcome = repository.stage(sel, filter, q.sort)
        selection.value = Selection.None
        _events.send(BrowseEvent.Staged(outcome))
    }

    fun keepSelected() = bulk { sel, (q, filter) ->
        val n = repository.keep(sel, filter, q.sort)
        selection.value = Selection.None
        _events.send(BrowseEvent.Kept(n))
    }

    /** The viewer's Delete button: puts [item] on the delete list, or takes it off again. */
    fun toggleStaged(item: MediaItem, isStaged: Boolean) {
        viewModelScope.launch {
            if (isStaged) repository.clearDecision(item.id) else repository.stageIds(listOf(item.id), BrowseRepository.SOURCE_KEY)
        }
    }

    /** The viewer's Keep button: marks [item] as kept, or forgets that again. */
    fun toggleKept(item: MediaItem, isKept: Boolean) {
        viewModelScope.launch {
            if (isKept) {
                repository.clearDecision(item.id)
            } else {
                val (q, filter) = active.value
                repository.keep(Selection.Only(mapOf(item.id to item.sizeBytes)), filter, q.sort)
            }
        }
    }

    fun shareSelected() = bulk { sel, (q, filter) ->
        val batch = repository.shareBatch(sel, filter, q.sort, SHARE_LIMIT)
        _events.send(if (batch.items.isEmpty()) BrowseEvent.NothingSelected else BrowseEvent.Share(batch))
    }

    /** Hands the selection to the Compress screen (estimates and presets there; nothing runs yet). */
    fun compressSelected() = bulk { sel, (q, filter) ->
        val ids = repository.selectedIds(sel, filter, q.sort)
        if (ids.isEmpty()) {
            _events.send(BrowseEvent.NothingSelected)
        } else {
            _events.send(BrowseEvent.Compress(compression.writeSelection(ids)))
        }
    }

    /** Hands the selection to the move queue (confirmed on the Moves screen); protected items are left out. */
    fun moveSelected() = bulk { sel, (q, filter) ->
        val ids = repository.selectedIds(sel, filter, q.sort)
        if (ids.isEmpty()) {
            _events.send(BrowseEvent.NothingSelected)
        } else {
            val outcome = moves.draftMedia(ids, app.slidetodelete.data.stats.FreedSource.BROWSE_KEY)
            if (outcome.drafted > 0) selection.value = Selection.None
            _events.send(if (outcome.drafted == 0 && outcome.protectedSkipped > 0) BrowseEvent.Staged(app.slidetodelete.data.protect.StageOutcome(0, outcome.protectedSkipped)) else BrowseEvent.Move(outcome))
        }
    }

    /** Opens the trim screen for the selection when it is exactly one video. */
    fun trimSelected() = bulk { sel, (q, filter) ->
        val id = repository.selectedIds(sel, filter, q.sort).singleOrNull()
        val video = id?.let { compression.mediaItem(it) }?.takeIf { it.type == MediaType.VIDEO }
        _events.send(if (video != null) BrowseEvent.Trim(video.id) else BrowseEvent.NotOneVideo)
    }

    private fun bulk(action: suspend (Selection, Pair<BrowseQuery, MediaFilter>) -> Unit) {
        if (busy.value) return
        val sel = selection.value
        if (!sel.active) return
        busy.value = true
        viewModelScope.launch {
            try {
                action(sel, active.value)
            } finally {
                busy.value = false
            }
        }
    }

    // --- Decks and saved filters -------------------------------------------------------------------

    /** Opens the current filter and sort as a swipe deck (the saved filter's own deck when it matches one). */
    fun swipeThisFilter() {
        viewModelScope.launch {
            val q = currentQuery()
            val deck = uiState.value.appliedSaved?.takeIf { sameQuery(it.query, q) }?.deckId ?: customDecks.deckFor(q)
            _events.send(BrowseEvent.OpenDeck(deck))
        }
    }

    fun saveFilter(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val saved = customDecks.save(name, currentQuery())
            _events.send(BrowseEvent.FilterSaved(saved.name))
        }
    }

    fun applySaved(saved: SavedFilter) {
        nameInput.value = saved.query.filter.nameQuery
        query.value = saved.query
    }

    fun renameSaved(saved: SavedFilter, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { customDecks.rename(saved.deckId, name) }
    }

    fun deleteSaved(saved: SavedFilter) {
        viewModelScope.launch { customDecks.delete(saved.deckId) }
    }

    // --- Internals ---------------------------------------------------------------------------------

    /** The query including search text still waiting for its debounce. */
    private fun currentQuery(): BrowseQuery =
        query.value.let { it.copy(filter = it.filter.copy(nameQuery = nameInput.value)) }

    private fun groupFunction(order: DeckOrder, enabled: Boolean): ((MediaItem) -> GroupKey)? {
        if (!enabled) return null
        val zone = clock.zone
        return when (order) {
            DeckOrder.NEWEST, DeckOrder.OLDEST -> { item ->
                GroupKey.Month(YearMonth.from(Instant.ofEpochMilli(item.effectiveDateMillis).atZone(zone)))
            }
            DeckOrder.FOLDER -> { item -> GroupKey.Folder(item.bucketId, item.bucketName) }
            else -> null
        }
    }

    private fun PagingData<BrowseRow>.toEntries(groupOf: ((MediaItem) -> GroupKey)?): PagingData<BrowseEntry> {
        val items: PagingData<BrowseEntry> = map { row ->
            val item = row.media.toModel()
            BrowseEntry.Item(item, row.isKept, row.isStaged, groupOf?.invoke(item), row.isProtected)
        }
        if (groupOf == null) return items
        return items.insertSeparators { before, after ->
            val next = (after as? BrowseEntry.Item)?.group ?: return@insertSeparators null
            if ((before as? BrowseEntry.Item)?.group == next) null else BrowseEntry.Header(next)
        }
    }

    private fun sameQuery(a: BrowseQuery, b: BrowseQuery) =
        a.sort == b.sort && a.filter.canonical() == b.filter.canonical()

    private companion object {
        const val KEY_QUERY = "browse_query"
        const val KEY_GROUPS = "browse_groups"
        const val SEARCH_DEBOUNCE_MILLIS = 300L

        /** Most share targets choke on huge ACTION_SEND_MULTIPLE batches; the screen says when it was capped. */
        const val SHARE_LIMIT = 100
    }
}
