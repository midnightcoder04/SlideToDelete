package app.slidetodelete.feature.swipe

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slidetodelete.data.db.StagedTotal
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckStats
import app.slidetodelete.data.swipe.SwipeDecision
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.data.swipe.definition
import app.slidetodelete.navigation.AppRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import javax.inject.Inject

data class SwipeUiState(
    val deckId: DeckId?,
    /** Folder name for folder decks; other decks are labelled from [deckId]. */
    val folderName: String? = null,
    val loading: Boolean = true,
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
    val invalidDeck: Boolean get() = deckId == null
    val progress: Float
        get() = if (stats.itemCount == 0) 0f else (stats.itemCount - stats.remainingCount).toFloat() / stats.itemCount
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SwipeViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: SwipeRepository,
) : ViewModel() {

    private val deckKey = savedStateHandle.toRoute<AppRoute.SwipeDeck>().deckKey
    private val deckId = DeckId.parse(deckKey)
    private val definition = deckId?.definition(ZoneId.systemDefault())

    private val session = MutableStateFlow<Long?>(null) // random seed of the open session
    private val folderName = MutableStateFlow<String?>(null)
    private val resetKeepsResult = MutableStateFlow<Int?>(null)

    /**
     * Items already decided in this ViewModel whose DB write has not yet removed them from the queue. Keeps a
     * flown-away card from flashing back for a frame, and stops a double tap from deciding the same item twice.
     */
    private val hidden = MutableStateFlow<Set<Long>>(emptySet())

    /** Serialises decisions and undos so they reach the history in the order the user made them. */
    private val writes = Mutex()

    private val queue = session.filterNotNull().flatMapLatest { seed ->
        if (definition == null) emptyFlow() else repository.observeQueue(definition, seed, QUEUE_SIZE)
    }.onEach { items ->
        // Once the DB no longer returns an item, it no longer needs hiding.
        val ids = items.mapTo(HashSet()) { it.id }
        hidden.update { h -> h.filterTo(HashSet()) { it in ids } }
    }

    private val deckState = combine(
        if (definition == null) flowOf(DeckStats.Empty) else repository.observeStats(definition),
        repository.observeStagedTotal(),
        repository.observeHistorySize(deckKey),
    ) { stats, staged, history -> Triple(stats, staged, history) }

    val uiState: StateFlow<SwipeUiState> = combine(
        queue,
        hidden,
        deckState,
        folderName,
        resetKeepsResult,
    ) { items, hiddenIds, (stats, staged, history), folder, reset ->
        SwipeUiState(
            deckId = deckId,
            folderName = folder,
            loading = false,
            cards = items.filterNot { it.id in hiddenIds },
            stats = stats,
            staged = staged,
            canUndo = history > 0,
            skippedCount = (stats.undecidedCount - stats.remainingCount).coerceAtLeast(0),
            resetKeepsResult = reset,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SwipeUiState(deckId, loading = deckId != null))

    init {
        if (deckId != null) {
            viewModelScope.launch { session.value = repository.openSession(deckKey).randomSeed }
            if (deckId is DeckId.Folder) {
                viewModelScope.launch { folderName.value = repository.folderName(deckId.bucketId) }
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
