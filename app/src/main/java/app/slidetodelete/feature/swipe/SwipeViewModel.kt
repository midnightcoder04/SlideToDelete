package app.slidetodelete.feature.swipe

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slidetodelete.data.db.StagedTotal
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.swipe.DeckDefinition
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckResolver
import app.slidetodelete.data.swipe.DeckStats
import app.slidetodelete.data.swipe.ResolvedDeck
import app.slidetodelete.data.swipe.SwipeDecision
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.navigation.AppRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

data class SwipeUiState(
    val deckId: DeckId?,
    /** Folder name for folder decks, saved-filter name for saved filters; other decks are labelled from [deckId]. */
    val label: String? = null,
    val loading: Boolean = true,
    /** The key parsed but no such deck exists any more (e.g. a deleted saved filter). */
    val missing: Boolean = false,
    /** Top card first. */
    val cards: List<MediaItem> = emptyList(),
    val stats: DeckStats = DeckStats.Empty,
    val staged: StagedTotal = StagedTotal(0, 0L),
    val canUndo: Boolean = false,
    /** Items skipped with LATER in this session (they come back when the session restarts). */
    val skippedCount: Int = 0,
    /** Set after "reset kept items" so the screen can confirm how many came back. */
    val resetKeepsResult: Int? = null,
) {
    val invalidDeck: Boolean get() = deckId == null || missing
    val progress: Float
        get() = if (stats.itemCount == 0) 0f else (stats.itemCount - stats.remainingCount).toFloat() / stats.itemCount
}

private sealed interface Resolution {
    data object Pending : Resolution
    data object Missing : Resolution
    data class Ready(val deck: ResolvedDeck) : Resolution
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SwipeViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: SwipeRepository,
    resolver: DeckResolver,
    private val preferences: UserPreferencesRepository,
) : ViewModel() {

    /** First-time gesture hint; starts hidden until preferences are read, so it never flashes for users who dismissed it. */
    val showGestureHint: StateFlow<Boolean> = preferences.swipeHintSeen
        .map { !it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Audio cards start playing by themselves only with "Autoplay audio" on (off by default). */
    val autoplayAudio: StateFlow<Boolean> = preferences.autoplayAudio
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun onGestureHintDismissed() {
        viewModelScope.launch { preferences.setSwipeHintSeen() }
    }

    private val deckKey = savedStateHandle.toRoute<AppRoute.SwipeDeck>().deckKey
    private val deckId = DeckId.parse(deckKey)

    /** Built-in decks resolve instantly; custom decks (saved filters, "swipe this filter") come from the database. */
    private val resolution = MutableStateFlow<Resolution>(if (deckId == null) Resolution.Missing else Resolution.Pending)
    private val definition: DeckDefinition? get() = (resolution.value as? Resolution.Ready)?.deck?.definition

    private val session = MutableStateFlow<Long?>(null) // random seed of the open session
    private val resetKeepsResult = MutableStateFlow<Int?>(null)

    /**
     * Items already decided in this ViewModel whose DB write has not yet removed them from the queue. Keeps a
     * flown-away card from flashing back for a frame, and stops a double tap from deciding the same item twice.
     */
    private val hidden = MutableStateFlow<Set<Long>>(emptySet())

    /** Serialises decisions and undos so they reach the history in the order the user made them. */
    private val writes = Mutex()

    val uiState: StateFlow<SwipeUiState> = resolution.flatMapLatest { r ->
        when (r) {
            Resolution.Pending -> flowOf(SwipeUiState(deckId, loading = true))
            Resolution.Missing -> flowOf(SwipeUiState(deckId, loading = false, missing = true))
            is Resolution.Ready -> readyState(r.deck)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SwipeUiState(deckId, loading = deckId != null))

    private fun readyState(deck: ResolvedDeck) = combine(
        session.filterNotNull().flatMapLatest { seed -> repository.observeQueue(deck.definition, seed, QUEUE_SIZE) }
            .onEach { items ->
                // Once the DB no longer returns an item, it no longer needs hiding.
                val ids = items.mapTo(HashSet()) { it.id }
                hidden.update { h -> h.filterTo(HashSet()) { it in ids } }
            },
        hidden,
        combine(
            repository.observeStats(deck.definition),
            repository.observeStagedTotal(),
            repository.observeHistorySize(deckKey),
        ) { stats, staged, history -> Triple(stats, staged, history) },
        resetKeepsResult,
    ) { items, hiddenIds, (stats, staged, history), reset ->
        SwipeUiState(
            deckId = deckId,
            label = deck.label,
            loading = false,
            cards = items.filterNot { it.id in hiddenIds },
            stats = stats,
            staged = staged,
            canUndo = history > 0,
            skippedCount = (stats.undecidedCount - stats.remainingCount).coerceAtLeast(0),
            resetKeepsResult = reset,
        )
    }

    init {
        if (deckId != null) {
            viewModelScope.launch {
                val deck = resolver.resolve(deckId)
                if (deck == null) {
                    resolution.value = Resolution.Missing
                } else {
                    session.value = repository.openSession(deckKey).randomSeed
                    resolution.value = Resolution.Ready(deck)
                }
            }
        }
    }

    fun decide(item: MediaItem, decision: SwipeDecision) {
        if (item.id in hidden.value) return
        hidden.update { it + item.id }
        viewModelScope.launch { writes.withLock { repository.record(deckKey, item.id, decision) } }
    }

    fun undo() {
        viewModelScope.launch {
            writes.withLock {
                val undone = repository.undo(deckKey) ?: return@withLock
                hidden.update { it - undone.mediaId }
            }
        }
    }

    /** Starts a fresh session: skipped items return and the undo history is cleared. */
    fun restartSession() {
        viewModelScope.launch {
            writes.withLock {
                session.value = repository.restartSession(deckKey).randomSeed
                hidden.value = emptySet()
            }
        }
    }

    /** Makes kept items in this deck swipeable again. */
    fun resetKeeps() {
        val def = definition ?: return
        viewModelScope.launch { writes.withLock { resetKeepsResult.value = repository.resetKeeps(def) } }
    }

    fun onResetKeepsShown() {
        resetKeepsResult.value = null
    }

    private companion object {
        /** Top card, two preloaded behind it, and spares while hidden items wait for the DB to catch up. */
        const val QUEUE_SIZE = 6
    }
}
