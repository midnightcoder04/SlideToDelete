package app.slidetodelete.feature.smart

import androidx.lifecycle.SavedStateHandle
import app.slidetodelete.data.protect.StageOutcome
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slidetodelete.data.analysis.AnalysisState
import app.slidetodelete.data.analysis.MediaAnalysisScheduler
import app.slidetodelete.data.browse.BrowseQuery
import app.slidetodelete.data.browse.CustomDeckRepository
import app.slidetodelete.data.browse.FilterSpec
import app.slidetodelete.data.categories.CategoryKeys
import app.slidetodelete.data.categories.CategoryRegistry
import app.slidetodelete.data.categories.CategoryThreshold
import app.slidetodelete.data.categories.PhotoCategory
import app.slidetodelete.data.compress.CompressionRepository
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.smart.AgePreset
import app.slidetodelete.data.smart.ChatApp
import app.slidetodelete.data.smart.ChatDirection
import app.slidetodelete.data.smart.ChatItem
import app.slidetodelete.data.smart.ChatMediaType
import app.slidetodelete.data.smart.CleanupGroup
import app.slidetodelete.data.smart.DuplicateGroup
import app.slidetodelete.data.smart.GroupQueue
import app.slidetodelete.data.smart.GroupStep
import app.slidetodelete.data.smart.Sensitivity
import app.slidetodelete.data.smart.SimilarGroup
import app.slidetodelete.data.smart.SmartAnalysis
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.data.smart.SmartCleanupRepository
import app.slidetodelete.data.smart.SmartItem
import app.slidetodelete.data.smart.SmartSnapshot
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.navigation.AppRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

/** Filters of the chat-media view; null means "all". */
data class ChatFilter(val app: ChatApp? = null, val type: ChatMediaType? = null, val direction: ChatDirection? = null) {
    fun matches(item: ChatItem) =
        (app == null || item.chat.app == app) && (type == null || item.chat.type == type) &&
            (direction == null || item.chat.direction == direction)
}

data class ChatBreakdown(val app: ChatApp, val count: Int, val bytes: Long)

/** A row of a flat result list with an optional score (sharpness or luminance). */
data class ListedItem(val item: SmartItem, val score: Double? = null)

sealed interface SmartEvent {
    data class Staged(val outcome: StageOutcome) : SmartEvent
    data class Kept(val count: Int) : SmartEvent
    data class Navigate(val route: Any) : SmartEvent
    data object NothingSelected : SmartEvent

    /** Tried to mark the last identical copy that is left. */
    data object OneCopyStays : SmartEvent
}

data class SmartResultUiState(
    val card: SmartCard,
    /** The category shown when [card] is [SmartCard.CATEGORY]. */
    val category: PhotoCategory? = null,
    /** Category confidence slider (see `CategoryThreshold`): 0 = fewer, surer; 1 = more, less sure. */
    val categoryPosition: Float = 0.5f,
    val loading: Boolean = true,
    val analysis: AnalysisState = AnalysisState.Idle,
    val photoCount: Int = 0,
    val photosAnalyzed: Int = 0,
    val duplicates: List<DuplicateGroup> = emptyList(),
    /** Same-size items that could not be checked because original bytes were withheld. */
    val duplicatesUnverifiable: Int = 0,
    /** Effective keeper per duplicate group (default or user override), by group hash. */
    val keepers: Map<String, Long> = emptyMap(),
    val similar: List<SimilarGroup> = emptyList(),
    val items: List<ListedItem> = emptyList(),
    val sensitivity: Float = 0.5f,
    val agePreset: AgePreset = AgePreset.DAYS_30,
    val chatFilter: ChatFilter = ChatFilter(),
    val chatBreakdown: List<ChatBreakdown> = emptyList(),
    /** Selected ids, already limited to what is on screen. */
    val selected: Set<Long> = emptySet(),
    /** Selected bytes; for motion photos, the size of the selected clips (what converting saves). */
    val selectedBytes: Long = 0L,
    val busy: Boolean = false,
    /** Motion photos in formats that are not converted (shown as a count). */
    val motionUnsupported: Int = 0,
    /** The duplicate check still has files to read. */
    val duplicatesPending: Boolean = false,
) {
    /** Motion photos: the clips' total size (what converting everything shown saves). */
    val clipBytes: Long get() = items.sumOf { it.score?.toLong() ?: 0L }
    /** Every item the view shows: what "Open in Browse" and "Swipe these" use. */
    val visibleIds: List<Long>
        get() = when (card) {
            SmartCard.DUPLICATES -> duplicates.flatMap { g -> g.items.map { it.id } }
            SmartCard.SIMILAR -> similar.flatMap { g -> g.items.map { it.id } }
            else -> items.map { it.item.id }
        }

    val isEmpty: Boolean get() = !loading && visibleIds.isEmpty()

    /** Items that can be selected: everything shown except duplicate keepers. */
    val selectableCount: Int get() = visibleIds.size - keepers.size

    /** Copies "Stage all duplicates" would stage, with the chosen keepers. */
    val allDuplicateExtras: List<SmartItem>
        get() = duplicates.flatMap { g -> g.removable(keepers[g.hash] ?: g.defaultKeeperId) }

    /** What "all but the best" of every similar group would stage. */
    val allSimilarExtras: List<SmartItem> get() = similar.flatMap { it.allButBest() }

    /** Duplicates are checked by file, not by photo. */
    val analysisComplete: Boolean get() = if (card == SmartCard.DUPLICATES) !duplicatesPending else photosAnalyzed >= photoCount
}

@HiltViewModel
class SmartResultViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: SmartCleanupRepository,
    private val customDecks: CustomDeckRepository,
    private val compression: CompressionRepository,
    private val moves: app.slidetodelete.data.move.MoveRepository,
    scheduler: MediaAnalysisScheduler,
    preferences: UserPreferencesRepository,
    private val clock: Clock,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<AppRoute.SmartResult>()

    val card: SmartCard = SmartCard.fromKey(route.card) ?: SmartCard.DUPLICATES

    /** The category of a category result (an unknown or switched-off one shows nothing). */
    val category: PhotoCategory? =
        if (card == SmartCard.CATEGORY) PhotoCategory.fromKey(route.category)?.takeIf(CategoryRegistry::isEnabled) else null

    /** deck_key of staged and kept rows: per category for category results, so stats still see smart cleanup. */
    private val source: String = category?.let(CategoryKeys::sourceKey) ?: SmartCleanupRepository.sourceKey(card)

    private val setKey: String = category?.let(CategoryKeys::setKey) ?: card.setKey

    private data class Params(val sensitivity: Float, val agePreset: AgePreset, val chatFilter: ChatFilter, val categoryPosition: Float)

    private val params = MutableStateFlow(
        Params(
            sensitivity = if (card == SmartCard.DARK) Sensitivity.DEFAULT_DARK else Sensitivity.DEFAULT_BLUR,
            agePreset = AgePreset.DAYS_30,
            chatFilter = ChatFilter(),
            categoryPosition = category?.let(CategoryThreshold::defaultPosition) ?: 0.5f,
        ),
    )
    private val selection = MutableStateFlow<Set<Long>>(emptySet())
    private val keeperOverrides = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val busy = MutableStateFlow(false)

    /** Duplicate groups already pre-selected once; later snapshots only pre-select groups that are new. */
    private val preselectedGroups = HashSet<String>()

    private val _events = Channel<SmartEvent>(Channel.BUFFERED)
    val events: Flow<SmartEvent> = _events.receiveAsFlow()

    val uiState: StateFlow<SmartResultUiState> = combine(
        repository.snapshot,
        params,
        combine(selection, keeperOverrides, busy) { s, k, b -> Triple(s, k, b) },
        scheduler.state,
    ) { snapshot, p, (sel, overrides, isBusy), analysis ->
        build(snapshot, p, sel, overrides, isBusy, analysis)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SmartResultUiState(card))

    init {
        if (route.startAnalysis) {
            // Opened from outside the hub, which otherwise starts the analysis these results come from.
            viewModelScope.launch {
                preferences.setSmartAnalysisEnabled()
                scheduler.requestNow()
            }
        }
        if (card == SmartCard.DUPLICATES) {
            // "Pre-select all but one per group": every newly found group adds its extra copies to the selection.
            repository.snapshot.filterNotNull().onEach { snapshot ->
                val fresh = snapshot.duplicates.filter { preselectedGroups.add(it.hash) }
                if (fresh.isNotEmpty()) {
                    val overrides = keeperOverrides.value
                    selection.update { sel -> sel + fresh.flatMap { g -> g.removable(overrides[g.hash] ?: g.defaultKeeperId).map { it.id } } }
                }
            }.launchIn(viewModelScope)
        }
    }

    // --- One group at a time -------------------------------------------------------------------------

    private val _queue = MutableStateFlow(GroupQueue())

    /** The groups of duplicates or similar photos, one after the other. */
    val queue: StateFlow<GroupQueue> = _queue

    init {
        if (card == SmartCard.DUPLICATES || card == SmartCard.SIMILAR) {
            repository.snapshot.filterNotNull().onEach { snapshot ->
                val groups = if (card == SmartCard.DUPLICATES) snapshot.duplicates.map { CleanupGroup.of(it) } else snapshot.similar.map(CleanupGroup::of)
                // The biggest saving first; groups already in line keep their place.
                _queue.update { queue -> queue.updated(groups.sortedByDescending { it.defaultBytes }) }
            }.launchIn(viewModelScope)
        }
    }

    fun toggleMark(group: CleanupGroup, id: Long) {
        val marks = group.toggled(_queue.value.marksOf(group), id)
        if (marks == null) {
            if (group.exact) viewModelScope.launch { _events.send(SmartEvent.OneCopyStays) }
            return
        }
        setMarks(group, marks)
    }

    fun setMarks(group: CleanupGroup, marks: Set<Long>) = _queue.update { it.withMarks(group, marks) }

    fun deleteMarked(group: CleanupGroup) = step(group) {
        val ids = repository.stageStep(group, _queue.value.marksOf(group), card)
        GroupStep(group, GroupStep.Kind.DELETED, ids)
    }

    fun keepAll(group: CleanupGroup) = step(group) { GroupStep(group, GroupStep.Kind.KEPT, repository.keepStep(group, card)) }

    fun skip(group: CleanupGroup) = step(group) { GroupStep(group, GroupStep.Kind.SKIPPED) }

    private fun step(group: CleanupGroup, block: suspend () -> GroupStep) {
        // Only the group on screen, once: a second tap while the next one slides in must not decide that one too.
        if (busy.value || _queue.value.current?.key != group.key) return
        exclusive {
            val step = block()
            _queue.update { it.stepped(step) }
        }
    }

    /** Takes back exactly what the last step added to the delete list or marked as kept. */
    fun undoStep() {
        val step = _queue.value.steps.lastOrNull() ?: return
        exclusive {
            when (step.kind) {
                GroupStep.Kind.DELETED -> repository.undoStage(step.ids)
                GroupStep.Kind.KEPT -> repository.undoKeep(step.ids)
                GroupStep.Kind.SKIPPED -> Unit
            }
            _queue.update { it.undone() }
        }
    }

    fun showSkippedAgain() = _queue.update { it.withSkippedAgain() }

    /** What comparing decided in the list of all groups: the losers are selected, the rest of the group is not. */
    fun applyComparison(group: CleanupGroup, losers: Set<Long>) {
        val marks = group.safeMarks(losers)
        if (group.exact) {
            // The copy that stays can't be selected, so it has to be one that did not lose.
            group.items.firstOrNull { it.id == group.suggestedId && it.id !in marks }.let { it ?: group.items.first { i -> i.id !in marks } }
                .let { keeper -> keeperOverrides.update { it + (group.key to keeper.id) } }
        }
        selection.update { it - group.ids + marks }
    }

    // --- Selection ---------------------------------------------------------------------------------

    fun toggle(id: Long) {
        if (id in uiState.value.keepers.values) return // pick another keeper first
        selection.update { if (id in it) it - id else it + id }
    }

    fun selectAll() = selection.update { it + uiState.value.visibleIds - uiState.value.keepers.values.toSet() }

    fun clearSelection() {
        selection.value = emptySet()
    }

    fun setKeeper(group: DuplicateGroup, keeperId: Long) {
        keeperOverrides.update { it + (group.hash to keeperId) }
        selection.update { sel -> sel - group.items.map { it.id }.toSet() + group.removable(keeperId).map { it.id } }
    }

    /** Selects everything but the best of every similar group, to look through before adding it to the delete list. */
    fun selectAllButBest() = selection.update { sel ->
        val groups = uiState.value.similar
        sel - groups.flatMap { g -> g.items.map { it.id } }.toSet() + groups.flatMap { g -> g.allButBest().map { it.id } }
    }

    // --- Parameters --------------------------------------------------------------------------------

    fun setSensitivity(value: Float) = params.update { it.copy(sensitivity = value) }

    fun setAgePreset(preset: AgePreset) = params.update { it.copy(agePreset = preset) }

    fun setChatFilter(filter: ChatFilter) = params.update { it.copy(chatFilter = filter) }

    fun setCategoryPosition(value: Float) = params.update { it.copy(categoryPosition = value.coerceIn(0f, 1f)) }

    // --- Actions -----------------------------------------------------------------------------------

    fun stageSelected() = act { ids ->
        val outcome = repository.stage(ids, card, source)
        selection.update { it - ids.toSet() }
        SmartEvent.Staged(outcome)
    }

    /** Hands the selection to the move queue and opens the Moves screen; protected items are left out. */
    fun moveSelected() = act { ids ->
        val outcome = moves.draftMedia(ids, source)
        if (outcome.drafted == 0) {
            SmartEvent.Staged(StageOutcome(0, outcome.protectedSkipped))
        } else {
            selection.update { it - ids.toSet() }
            SmartEvent.Navigate(AppRoute.Moves(outcome.protectedSkipped))
        }
    }

    fun keepSelected() = act { ids ->
        val n = repository.keep(ids, card, source)
        selection.update { it - ids.toSet() }
        SmartEvent.Kept(n)
    }

    /** Stages every duplicate copy except each group's keeper (and anything the user kept). */
    fun stageAllDuplicates() = stageExtras(uiState.value.allDuplicateExtras)

    /** Stages all but the best of [group], or of every similar group when null. Kept and protected photos stay. */
    fun stageAllButBest(group: SimilarGroup? = null) = stageExtras(group?.allButBest() ?: uiState.value.allSimilarExtras)

    private fun stageExtras(items: List<SmartItem>) {
        val ids = items.map { it.id }
        if (ids.isEmpty() || busy.value) return
        launchAction {
            val outcome = repository.stage(ids, card)
            selection.update { it - ids.toSet() }
            SmartEvent.Staged(outcome)
        }
    }

    fun openInBrowse() = launchAction {
        val key = repository.writeSet(setKey, uiState.value.visibleIds)
        SmartEvent.Navigate(AppRoute.Browse(smartSet = key))
    }

    fun swipeThese() = launchAction {
        val key = repository.writeSet(setKey, uiState.value.visibleIds)
        val deck = customDecks.deckFor(BrowseQuery(filter = FilterSpec(smartSet = key), sort = deckOrder()))
        SmartEvent.Navigate(AppRoute.SwipeDeck(deck.key))
    }

    /** Motion photos: queues a still for the selection (or everything shown) and opens the Compress screen. */
    fun makeStills() = launchAction {
        val state = uiState.value
        val ids = state.selected.ifEmpty { state.visibleIds.toSet() }
        val listed = state.items.filter { it.item.id in ids }
        compression.enqueueStills(listed.map { it.item.item }, listed.associate { it.item.id to (it.score?.toLong() ?: 0L) })
        SmartEvent.Navigate(AppRoute.Compress())
    }

    /** Large and long videos: opens the trim screen for the one selected video. */
    fun trimSelected() {
        val id = uiState.value.selected.singleOrNull() ?: return
        viewModelScope.launch { _events.send(SmartEvent.Navigate(AppRoute.Trim(id))) }
    }

    /** Hands the selection (or, with none, everything shown) to the Compress screen, pre-selected there. */
    fun compressSelectedOrAll() = launchAction {
        val ids = uiState.value.selected.toList().ifEmpty { uiState.value.visibleIds }
        SmartEvent.Navigate(AppRoute.Compress(selectionSet = compression.writeSelection(ids)))
    }

    private fun act(block: suspend (List<Long>) -> SmartEvent) {
        val ids = uiState.value.selected.toList()
        if (ids.isEmpty()) {
            viewModelScope.launch { _events.send(SmartEvent.NothingSelected) }
            return
        }
        launchAction { block(ids) }
    }

    private fun launchAction(block: suspend () -> SmartEvent) = exclusive { _events.send(block()) }

    private fun exclusive(block: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                block()
            } finally {
                busy.value = false
            }
        }
    }

    private fun deckOrder(): DeckOrder = when (card) {
        SmartCard.LARGE_VIDEOS, SmartCard.DUPLICATES, SmartCard.CHAT_MEDIA -> DeckOrder.LARGEST
        SmartCard.LONG_VIDEOS -> DeckOrder.LONGEST
        SmartCard.SCREENSHOTS, SmartCard.SCREEN_RECORDINGS, SmartCard.SIMILAR -> DeckOrder.OLDEST
        else -> DeckOrder.NEWEST
    }

    // --- State -------------------------------------------------------------------------------------

    private fun build(
        snapshot: SmartSnapshot?,
        p: Params,
        selected: Set<Long>,
        overrides: Map<String, Long>,
        isBusy: Boolean,
        analysis: AnalysisState,
    ): SmartResultUiState {
        val base = SmartResultUiState(
            card = card,
            category = category,
            categoryPosition = p.categoryPosition,
            loading = snapshot == null,
            analysis = analysis,
            sensitivity = p.sensitivity,
            agePreset = p.agePreset,
            chatFilter = p.chatFilter,
            busy = isBusy,
        )
        snapshot ?: return base
        val now = clock.instant()
        val zone = clock.zone
        // Groups the user kept completely have nothing left to decide.
        val duplicates = snapshot.duplicates.filter { it.removable().isNotEmpty() }
        val state = when (card) {
            SmartCard.DUPLICATES -> base.copy(
                duplicates = duplicates,
                duplicatesUnverifiable = snapshot.duplicatesUnverifiable,
                keepers = duplicates.associate { g -> g.hash to (overrides[g.hash]?.takeIf { id -> g.items.any { it.id == id } } ?: g.defaultKeeperId) },
            )
            SmartCard.SIMILAR -> base.copy(similar = snapshot.similar.filter { it.allButBest().isNotEmpty() })
            SmartCard.BLURRY -> base.copy(items = SmartAnalysis.blurry(snapshot, p.sensitivity).map { ListedItem(it.item, it.score) })
            SmartCard.DARK -> base.copy(items = SmartAnalysis.dark(snapshot, p.sensitivity).map { ListedItem(it.item, it.score) })
            SmartCard.SCREENSHOTS -> base.copy(items = SmartAnalysis.olderThan(snapshot.screenshots, p.agePreset, now, zone).map { ListedItem(it) })
            SmartCard.SCREEN_RECORDINGS -> base.copy(items = SmartAnalysis.olderThan(snapshot.recordings, p.agePreset, now, zone).map { ListedItem(it) })
            SmartCard.CHAT_MEDIA -> base.copy(
                items = snapshot.chat.filter(p.chatFilter::matches).map { ListedItem(it.item) },
                chatBreakdown = snapshot.chat.groupBy { it.chat.app }
                    .map { (app, list) -> ChatBreakdown(app, list.size, list.sumOf { it.item.item.sizeBytes }) }
                    .sortedByDescending { it.bytes },
            )
            SmartCard.LARGE_VIDEOS -> base.copy(items = snapshot.largeVideos.map { ListedItem(it) })
            SmartCard.LONG_VIDEOS -> base.copy(items = snapshot.longVideos.map { ListedItem(it) })
            SmartCard.MOTION_PHOTOS -> base.copy(
                items = snapshot.motionPhotos.map { ListedItem(it.item, it.score) },
                motionUnsupported = snapshot.motionUnsupported,
            )
            SmartCard.CATEGORY -> base.copy(
                items = category?.let { c -> SmartAnalysis.category(snapshot, c, p.categoryPosition).map { ListedItem(it.item, it.score) } }.orEmpty(),
            )
            SmartCard.DOWNLOADS, SmartCard.EMPTY_FOLDERS, SmartCard.DUPLICATE_FILES -> base
        }
        val sizes = HashMap<Long, Long>()
        state.duplicates.forEach { g -> g.items.forEach { sizes[it.id] = it.item.sizeBytes } }
        state.similar.forEach { g -> g.items.forEach { sizes[it.id] = it.item.sizeBytes } }
        // For motion photos what matters is the clip: that is what converting saves.
        state.items.forEach { sizes[it.item.id] = if (card == SmartCard.MOTION_PHOTOS) it.score?.toLong() ?: 0L else it.item.item.sizeBytes }
        // Only what is on screen can be acted on; selections hidden by a filter change are dropped. The keeper of a
        // duplicate group can never be selected, so at least one copy of every file always stays.
        val keeperIds = state.keepers.values.toSet()
        val effective = selected.filterTo(HashSet()) { it in sizes && it !in keeperIds }
        return state.copy(
            photoCount = snapshot.photoCount,
            duplicatesPending = snapshot.duplicatesPending,
            // A category result is complete once every photo is sorted, not just analysed.
            photosAnalyzed = if (card == SmartCard.CATEGORY) snapshot.photosCategorised else snapshot.photosAnalyzed,
            selected = effective,
            selectedBytes = effective.sumOf { sizes.getValue(it) },
        )
    }
}
