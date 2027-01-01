package app.slidetodelete.feature.home

import android.app.Activity
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.data.analysis.MediaAnalysisScheduler
import app.slidetodelete.data.db.StagedTotal
import app.slidetodelete.data.delete.TrashSpace
import app.slidetodelete.data.media.FolderSummary
import app.slidetodelete.data.media.IndexingState
import app.slidetodelete.data.media.MediaBreakdown
import app.slidetodelete.data.media.MediaIndexScheduler
import app.slidetodelete.data.media.MediaRepository
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.quickwin.QuickWinOffer
import app.slidetodelete.data.quickwin.QuickWinProgress
import app.slidetodelete.data.quickwin.QuickWinRules
import app.slidetodelete.data.quickwin.QuickWinStatus
import app.slidetodelete.data.smart.SimilarSummary
import app.slidetodelete.data.smart.SmartCleanupRepository
import app.slidetodelete.data.stats.GoalMath
import app.slidetodelete.data.stats.GoalProgress
import app.slidetodelete.data.storage.DeviceStorage
import app.slidetodelete.data.storage.DeviceStorageRepository
import app.slidetodelete.data.suggestions.SuggestionStrip
import app.slidetodelete.data.suggestions.SuggestionsRepository
import app.slidetodelete.data.suggestions.FreeUpHints
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.feature.swipe.DeckEntry
import app.slidetodelete.feature.swipe.LastDeck
import app.slidetodelete.feature.swipe.OnThisDay
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val storage: DeviceStorage? = null,
    val media: MediaBreakdown = MediaBreakdown.Empty,
    val largestFolders: List<FolderSummary> = emptyList(),
    val indexing: IndexingState = IndexingState.Idle,
    val mediaAccess: AccessStatus = AccessStatus.GRANTED,
    /** Items staged for deletion but not yet committed (the app-wide Review pill shows them). */
    val staged: StagedTotal = StagedTotal(0, 0L),
    /** Null when no goal is set. */
    val goal: GoalProgress? = null,
    val suggestions: SuggestionStrip = SuggestionStrip.Empty,
    /** The first-run quick win offer (see QuickWinRules.offer). */
    val quickWin: QuickWinOffer = QuickWinOffer.Hidden,
    /** "On this day" while it has something to sort. */
    val onThisDay: DeckEntry? = null,
    /** Similar photos to clear, or not yet looked for; null until read. */
    val similar: SimilarSummary? = null,
    /** Space the trash still takes; null until read. */
    val trashBytes: Long? = null,
    /** The deck swiped last, while it has cards left: where "Start swiping" goes on. */
    val lastDeck: DeckEntry? = null,
    /** Whether the storage card lists what the space is used for. */
    val storageDetailsOpen: Boolean = false,
)

/** The parts of [HomeUiState] that come from the app's own data. */
private data class HomeExtras(val goal: GoalProgress?, val suggestions: SuggestionStrip, val quickWin: QuickWinOffer, val onThisDay: DeckEntry?, val similar: SimilarSummary?, val view: HomeView)

private data class HomeView(val lastDeck: DeckEntry?, val storageDetailsOpen: Boolean, val trashBytes: Long)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val accessRepository: AccessRepository,
    private val storageRepository: DeviceStorageRepository,
    mediaRepository: MediaRepository,
    indexScheduler: MediaIndexScheduler,
    smartCleanup: SmartCleanupRepository,
    analysisScheduler: MediaAnalysisScheduler,
    swipeRepository: SwipeRepository,
    private val preferences: UserPreferencesRepository,
    private val suggestionsRepository: SuggestionsRepository,
    onThisDay: OnThisDay,
    lastDeck: LastDeck,
    trashSpace: TrashSpace,
) : ViewModel() {

    private val goal = combine(preferences.goal, preferences.cleanupTotals) { goal, totals ->
        goal?.let { GoalMath.progress(it, totals.bytesFreed) }
    }

    /**
     * The quick win offer. The smart-cleanup snapshot (a full read of the index) is only observed while the offer is
     * possible at all: a new user who has freed nothing and has not dismissed or finished it.
     */
    private val quickWin: Flow<QuickWinOffer> = combine(
        preferences.quickWinStatus,
        preferences.cleanupTotals.map { it.bytesFreed }.distinctUntilChanged(),
        accessRepository.state.map { it.media.hasAccess }.distinctUntilChanged(),
    ) { status, freed, access -> Triple(status, freed, access) }
        .distinctUntilChanged()
        .flatMapLatest { (status, freed, access) ->
            if (!QuickWinRules.eligible(status, freed, access)) {
                flowOf(QuickWinOffer.Hidden)
            } else {
                combine(smartCleanup.snapshot, indexScheduler.indexingState, analysisScheduler.state) { snapshot, indexing, analysis ->
                    QuickWinRules.offer(
                        status,
                        freed,
                        access,
                        snapshot?.let(QuickWinRules::candidates),
                        QuickWinProgress(indexing.running, analysis.running, snapshot?.photosAnalyzed ?: 0, snapshot?.photoCount ?: 0),
                    )
                }
            }
        }
        .distinctUntilChanged()

    /** Counts visits to Home; each one reads the similar photos again. */
    private val visits = MutableStateFlow(0)

    /** Counted on each visit and when a scan starts or ends, never per swipe (see SmartCleanupRepository.similarSummary). */
    private val similar: Flow<SimilarSummary> = combine(
        visits,
        indexScheduler.indexingState.map { it.running }.distinctUntilChanged(),
        analysisScheduler.state.map { it.running }.distinctUntilChanged(),
    ) { visit, indexing, analysing -> Triple(visit, indexing, analysing) }
        .mapLatest { smartCleanup.similarSummary() }

    private var lastHints: FreeUpHints? = null

    /**
     * "Free up space". Counting takes a moment, and starts over whenever Home is opened again, so until it is done the
     * list stays as it was last seen, also after a restart of the app. Null only before the very first count.
     */
    private val freeUp: Flow<FreeUpHints?> = flow {
        emit(lastHints ?: preferences.freeUpHints.first())
        emitAll(
            combine(suggestionsRepository.observe(), similar, ::FreeUpHints).distinctUntilChanged().onEach {
                lastHints = it
                preferences.setFreeUpHints(it.forNextStart())
            },
        )
    }

    private val view = combine(lastDeck.entry, preferences.storageDetailsOpen, trashSpace.observe(visits), ::HomeView)

    private val extras = combine(goal, freeUp, quickWin, onThisDay.entry, view) { goal, freeUp, quickWin, today, view ->
        HomeExtras(goal, freeUp?.suggestions ?: SuggestionStrip.Empty, quickWin, today, freeUp?.similar, view)
    }

    private val storage = MutableStateFlow<DeviceStorage?>(null)

    private val library = combine(
        mediaRepository.observeBreakdown(),
        mediaRepository.observeLargestFolders(LARGEST_FOLDERS),
        swipeRepository.observeStagedTotal(),
    ) { media, folders, staged -> Triple(media, folders, staged) }

    val uiState: StateFlow<HomeUiState> = combine(
        storage,
        library,
        indexScheduler.indexingState,
        accessRepository.state,
        extras,
    ) { storage, (media, folders, staged), indexing, access, extras ->
        HomeUiState(
            storage = storage,
            media = media,
            largestFolders = folders,
            indexing = indexing,
            mediaAccess = access.media,
            staged = staged,
            goal = extras.goal,
            suggestions = extras.suggestions,
            quickWin = extras.quickWin,
            onThisDay = extras.onThisDay,
            similar = extras.similar,
            lastDeck = extras.view.lastDeck,
            trashBytes = extras.view.trashBytes,
            storageDetailsOpen = extras.view.storageDetailsOpen,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    val mediaPermissions: Array<String> = accessRepository.permissionsFor(AccessTier.MEDIA)

    /** Called on every resume; free space changes outside the app, and photos may have been sorted since. */
    fun refresh() {
        visits.update { it + 1 }
        viewModelScope.launch { storage.value = storageRepository.read() }
    }

    fun onPermissionResult(activity: Activity?) {
        viewModelScope.launch { accessRepository.onRequestResult(activity) }
    }

    fun appSettingsIntent(): Intent = accessRepository.appSettingsIntent()

    fun setStorageDetailsOpen(open: Boolean) {
        viewModelScope.launch { preferences.setStorageDetailsOpen(open) }
    }

    /** "Not now" on the quick win card: it is never offered again. */
    fun dismissQuickWin() {
        viewModelScope.launch { preferences.setQuickWinStatus(QuickWinStatus.DISMISSED) }
    }

    fun dismissSuggestionPrompt() {
        viewModelScope.launch { suggestionsRepository.dismissPrompt() }
    }

    private companion object {
        const val LARGEST_FOLDERS = 5
    }
}
