package app.slidetodelete.feature.swipe

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import app.slidetodelete.data.swipe.SwipeDirection
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import android.app.PendingIntent
import app.slidetodelete.data.compress.CompressionRepository
import app.slidetodelete.data.db.AlbumChoiceRow
import app.slidetodelete.data.db.StagedTotal
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.move.AlbumMoveEngine
import app.slidetodelete.data.move.AlbumTarget
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.protect.FavoriteRequester
import app.slidetodelete.data.swipe.ActionBlock
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeButtons
import app.slidetodelete.data.swipe.DeckDefinition
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckResolver
import app.slidetodelete.data.swipe.DeckStats
import app.slidetodelete.data.swipe.ResolvedDeck
import app.slidetodelete.data.swipe.SessionRecap
import app.slidetodelete.data.swipe.SwipeDecision
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.navigation.AppRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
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
    /** The place in the deck while sideways swipes browse; null when they decide. */
    val browse: BrowsePosition? = null,
) {
    val invalidDeck: Boolean get() = deckId == null || missing
    val progress: Float
        get() = if (browse != null) browse.progress else if (stats.itemCount == 0) 0f else (stats.itemCount - stats.remainingCount).toFloat() / stats.itemCount
}

/** "12 of 340", and the item that swiping right goes back to. */
data class BrowsePosition(val index: Int, val count: Int, val previous: MediaItem?) {
    val hasNext: Boolean get() = index < count - 1
    val progress: Float get() = if (count == 0) 0f else (index + 1).toFloat() / count
}

/** One-off notes for the snackbar. */
sealed interface SwipeMessage {
    /** A "Shrink" swipe on an item that is already queued or shrunk: it was just kept. */
    data object ShrinkNotQueued : SwipeMessage

    /** Undo of a "Shrink" whose job had already started: the card is back, the shrink goes on. */
    data object ShrinkAlreadyStarted : SwipeMessage

    /** A direction that cannot be used for this card. */
    data class Blocked(val action: SwipeAction, val block: ActionBlock, val album: AlbumTarget?) : SwipeMessage
}

/** Where the user is going once the queued favourites and moves are applied. */
sealed interface LeaveTarget {
    data object BACK : LeaveTarget
    data object REVIEW : LeaveTarget

    /** Another deck, in place of this one. */
    data class Deck(val id: DeckId) : LeaveTarget

    /** Stays here with a new quick round. */
    data object NEW_ROUND : LeaveTarget
}

/** A card brought back by undo, and the side it left by (null when no direction does that any more). */
data class ReturningCard(val mediaId: Long, val direction: SwipeDirection?)

/** Leaving the swipe screen: applying the queues, reporting what was not done, then going. */
sealed interface LeaveState {
    data object Idle : LeaveState
    data object Applying : LeaveState

    /** Something was declined or failed: shown in a dialog before going on. */
    data class Report(val summary: ApplySummary, val target: LeaveTarget) : LeaveState

    /** Navigate now; [summary] (possibly empty) is announced briefly. */
    data class Go(val summary: ApplySummary, val target: LeaveTarget) : LeaveState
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
    private val compression: CompressionRepository,
    favorites: FavoriteRequester,
    albumMoves: AlbumMoveEngine,
    private val videoSound: VideoSound,
    deckList: DeckList,
    private val sounds: SwipeSounds,
) : ViewModel() {

    /** Whether videos play with sound; muted until the user turns it on. */
    val soundOn: StateFlow<Boolean> = videoSound.on

    fun setSoundOn(on: Boolean) = videoSound.set(on)

    /** What each direction does (Settings > Swipe actions); only up and down while sideways swipes browse. */
    val actions: StateFlow<SwipeActionMap> = combine(preferences.swipeActions, preferences.browseMode) { own, browsing -> if (browsing) BROWSE_ACTIONS else own }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SwipeActionMap.DEFAULT)

    /** The album "Move to an album" files into; null until chosen. */
    val album: StateFlow<AlbumTarget?> = preferences.swipeAlbumTarget
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val albumChoices: StateFlow<List<AlbumChoiceRow>> = repository.observeAlbumChoices()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _messages = Channel<SwipeMessage>(Channel.BUFFERED)
    val messages: Flow<SwipeMessage> = _messages.receiveAsFlow()

    private val applier = PendingActionsApplier(viewModelScope, favorites, albumMoves)

    /** The system request (favourites, then album moves) to launch while leaving. */
    val applyRequest: StateFlow<PendingIntent?> = applier.request

    private val _leave = MutableStateFlow<LeaveState>(LeaveState.Idle)
    val leave: StateFlow<LeaveState> = _leave

    /** Set once a "Shrink" swipe queued a job in this screen; the compression queue starts when the user leaves. */
    private var shrinkQueued = false

    /**
     * Whether the first-run tutorial was finished or skipped; null until preferences are read, so it never flashes for
     * someone who has seen it (see [SwipeTutorial.visible]).
     */
    val tutorialSeen: StateFlow<Boolean?> = preferences.swipeHintSeen
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** How the buttons over the card are drawn; null until read, so hidden buttons never flash in. */
    val buttons: StateFlow<SwipeButtons?> = preferences.swipeButtons
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Decks fill the whole screen (Settings > Swipe actions); null until read. */
    val fullScreen: StateFlow<Boolean?> = preferences.swipeFullScreen
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Audio cards start playing by themselves only with "Autoplay audio" on (off by default). */
    val autoplayAudio: StateFlow<Boolean> = preferences.autoplayAudio
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** The tutorial was finished or skipped: it does not come back unless replayed from Settings. */
    fun onTutorialClosed() {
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

    private val finishWatch = FinishWatch()
    private val _celebrate = MutableStateFlow(false)

    /** Set when the last card was just swiped, until the confetti has played. */
    val celebrate: StateFlow<Boolean> = _celebrate

    /** Serialises decisions and undos so they reach the history in the order the user made them. */
    private val writes = Mutex()

    val uiState: StateFlow<SwipeUiState> = resolution.flatMapLatest { r ->
        when (r) {
            Resolution.Pending -> flowOf(SwipeUiState(deckId, loading = true))
            Resolution.Missing -> flowOf(SwipeUiState(deckId, loading = false, missing = true))
            is Resolution.Ready -> readyState(r.deck)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SwipeUiState(deckId, loading = deckId != null))

    private class Cards(val items: List<MediaItem>, val browse: BrowsePosition? = null)

    /** The normal queue: what is decided leaves it, so the first items are the cards. */
    private fun queueCards(deck: ResolvedDeck): Flow<Cards> = combine(
        session.filterNotNull().flatMapLatest { seed -> repository.observeQueue(deck.definition, seed, QUEUE_SIZE) }
            .onEach { items ->
                // Once the DB no longer returns an item, it no longer needs hiding.
                val ids = items.mapTo(HashSet()) { it.id }
                hidden.update { h -> h.filterTo(HashSet()) { it in ids } }
            },
        hidden,
    ) { items, hiddenIds -> Cards(items.filterNot { it.id in hiddenIds }) }

    /** Where the user is while browsing; null until the deck is read. */
    private val cursor = MutableStateFlow<BrowseCursor?>(null)

    /** An item undo put back, to go to as soon as the deck has it again. */
    private var returnTo: Long? = null

    /** Browsing: the whole deck as ids, of which only the items around the current one are loaded. */
    private fun browseCards(deck: ResolvedDeck): Flow<Cards> {
        val ids = session.filterNotNull()
            .flatMapLatest { seed -> repository.observeQueueIds(deck.definition, seed) }
            .onEach { all ->
                val place = if (cursor.value == null) BrowsePlaces.place(preferences.browsePlaces.first(), deckKey) else null
                val stored = all.toHashSet()
                hidden.update { h -> h.filterTo(HashSet()) { it in stored } }
                val left = all.filterNot { it in hidden.value }
                val moved = cursor.value?.withIds(left) ?: BrowseCursor.restore(left, place)
                val returned = returnTo?.let(moved::at)
                if (returned != null) returnTo = null
                cursor.value = returned ?: moved
            }
        val around = cursor.filterNotNull()
            .map { it.window(WINDOW_BEFORE, WINDOW_AFTER) }
            .distinctUntilChanged()
            .flatMapLatest(repository::observeItems)
        return combine(ids, cursor.filterNotNull(), around) { _, at, loaded ->
            // Until the new card is loaded the old state stays, instead of a flash of the finished page.
            if (at.current != null && at.current !in loaded) return@combine null
            Cards(
                items = at.window(0, CARDS_BEHIND).mapNotNull(loaded::get),
                browse = BrowsePosition(at.index, at.ids.size, if (at.hasPrevious) loaded[at.ids[at.index - 1]] else null),
            )
        }.filterNotNull()
    }

    private fun readyState(deck: ResolvedDeck) = combine(
        preferences.browseMode.distinctUntilChanged().flatMapLatest { if (it) browseCards(deck) else queueCards(deck) },
        combine(
            repository.observeStats(deck.definition),
            repository.observeStagedTotal(),
            repository.observeHistorySize(deckKey),
        ) { stats, staged, history -> Triple(stats, staged, history) },
        resetKeepsResult,
    ) { cards, (stats, staged, history), reset ->
        SwipeUiState(
            deckId = deckId,
            label = deck.label,
            loading = false,
            cards = cards.items,
            browse = cards.browse,
            stats = stats,
            staged = staged,
            canUndo = history > 0,
            skippedCount = (stats.undecidedCount - stats.remainingCount).coerceAtLeast(0),
            resetKeepsResult = reset,
        )
    }.onEach { state ->
        if (finishWatch.justFinished(state)) {
            _celebrate.value = true
            sounds.play(SwipeSounds.Sound.FINISH)
        }
    }

    /** No cards left, and the last decision is stored (so the recap never counts one too few). */
    private val finished = uiState
        .map { deckId != null && !it.loading && !it.invalidDeck && it.cards.isEmpty() && it.stats.remainingCount == 0 }
        .distinctUntilChanged()

    /** What this session decided; only read once the deck has no cards left. */
    val recap: StateFlow<SessionRecap?> = finished
        .flatMapLatest { if (it) repository.observeRecap(deckKey) else flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Size of the round "Another round" would start; null when this is no round or nothing is left to sort. */
    val anotherRound: StateFlow<Int?> = finished
        .flatMapLatest { done ->
            if (done && deckId == DeckId.Round) {
                combine(deckList.state, preferences.roundSize) { decks, size -> size.takeIf { decks.canStartRound } }
            } else {
                flowOf(null)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** What to offer once this deck has no cards left. */
    val nextDeck: StateFlow<DeckEntry?> = finished
        .flatMapLatest { finished -> if (finished && deckId != null) deckList.state.map { NextDeck.pick(deckId, it) } else flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun onCelebrated() {
        _celebrate.value = false
    }

    private val _returning = MutableStateFlow<ReturningCard?>(null)

    /** Set by an undo until its card has started to slide back in. */
    val returning: StateFlow<ReturningCard?> = _returning

    fun onReturnShown() {
        _returning.value = null
    }

    /** Whether this deck was already saved as the one to continue. */
    private var savedAsLast = false

    init {
        viewModelScope.launch { preferences.swipeSounds.collect(sounds::setEnabled) }
        // Once the user stays on an item, so flicking through a deck does not write for every card.
        viewModelScope.launch {
            cursor.collectLatest {
                delay(SAVE_PLACE_MILLIS)
                savePlace()
            }
        }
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

    /**
     * Runs [action] on [item] after the card flew out. Share and "Move to an album" without an album never get here
     * (the screen handles them and the card stays); neither do blocked directions.
     */
    fun decide(item: MediaItem, action: SwipeAction) = decide(item, action, album.value)

    private fun decide(item: MediaItem, action: SwipeAction, target: AlbumTarget?) {
        val decision = action.decision ?: return
        if (decision == SwipeDecision.MOVE && target == null) return
        if (item.id in hidden.value) return
        finishWatch.onSwipe()
        SwipeSounds.forDecision(decision)?.let(sounds::play)
        hidden.update { it + item.id }
        cursor.update { it?.without(item.id) }
        onMoved()
        viewModelScope.launch {
            writes.withLock {
                val recorded = repository.record(deckKey, item.id, decision, target.takeIf { decision == SwipeDecision.MOVE })
                if (decision == SwipeDecision.SHRINK) {
                    if (recorded == SwipeDecision.SHRINK) shrinkQueued = true else _messages.send(SwipeMessage.ShrinkNotQueued)
                }
            }
        }
    }

    /** The next item while browsing; false when there is none. Nothing is recorded for the one left behind. */
    fun browseNext(): Boolean = moveTo { it.next() }

    /** The item before this one while browsing; false when there is none. */
    fun browsePrevious(): Boolean = moveTo { it.previous() }

    private fun moveTo(step: (BrowseCursor) -> BrowseCursor): Boolean {
        val from = cursor.value ?: return false
        val to = step(from)
        if (to == from) return false
        cursor.value = to
        onMoved()
        return true
    }

    /** The user went on, by deciding or browsing: this is the deck to continue, and no card is on its way back. */
    private fun onMoved() {
        _returning.value = null
        returnTo = null
        if (!savedAsLast) {
            savedAsLast = true
            viewModelScope.launch { preferences.setLastDeckKey(deckKey) }
        }
    }

    private suspend fun savePlace() {
        val at = cursor.value ?: return
        val id = at.current ?: return
        preferences.updateBrowsePlaces { BrowsePlaces.with(it, deckKey, BrowsePlace(id, at.index)) }
    }

    /** A direction that cannot be used for this card was swiped or tapped. */
    fun onBlocked(action: SwipeAction, block: ActionBlock) {
        viewModelScope.launch { _messages.send(SwipeMessage.Blocked(action, block, album.value)) }
    }

    /**
     * Makes [target] the album for "Move to an album". [moveItem] is the card whose swipe opened the picker: it is moved
     * there now (with [target] itself, not the preference, which is written asynchronously).
     */
    fun setAlbum(target: AlbumTarget, moveItem: MediaItem? = null) {
        viewModelScope.launch { preferences.setSwipeAlbumTarget(target) }
        if (moveItem != null && target.accepts(moveItem.type)) decide(moveItem, SwipeAction.MOVE_TO_ALBUM, target)
    }

    fun undo() {
        viewModelScope.launch {
            writes.withLock {
                val undone = repository.undo(deckKey) ?: return@withLock
                _celebrate.value = false
                _returning.value = ReturningCard(undone.mediaId, actions.value.directionOf(undone.decision))
                hidden.update { it - undone.mediaId }
                cursor.value?.let { at ->
                    val back = at.at(undone.mediaId)
                    if (back != null) cursor.value = back else returnTo = undone.mediaId
                }
                if (undone.effectKept) _messages.send(SwipeMessage.ShrinkAlreadyStarted)
            }
        }
    }

    // --- Leaving: the natural point for the batched system requests ---------------------------------

    /**
     * Leaves towards [target]: starts what "Shrink" queued, then applies queued favourites and album moves (one
     * system request each) and only then lets the screen navigate. Repeated presses while applying are ignored.
     */
    fun leave(target: LeaveTarget) {
        if (_leave.value != LeaveState.Idle) return
        _leave.value = LeaveState.Applying
        startShrinks()
        viewModelScope.launch {
            writes.withLock { } // Let the last swipe reach the queues first.
            savePlace()
            applier.start { summary ->
                _leave.value = if (summary.hasProblems) LeaveState.Report(summary, target) else LeaveState.Go(summary, target)
            }
        }
    }

    fun onApplyLaunched() = applier.onLaunched()

    fun onApplyResult(granted: Boolean) = applier.onResult(granted)

    /** The report dialog was read. */
    fun onReportDismissed() {
        val report = _leave.value as? LeaveState.Report ?: return
        _leave.value = LeaveState.Go(report.summary, report.target)
    }

    /** The screen navigated (or stayed after a failed navigation): ready to leave again later. */
    fun onLeft() {
        _leave.value = LeaveState.Idle
    }

    /** Starts the compression queue for what "Shrink" queued (also when the app goes to the background). */
    fun startShrinks() {
        if (!shrinkQueued) return
        shrinkQueued = false
        viewModelScope.launch { compression.startUnlessPaused() }
    }

    override fun onCleared() {
        sounds.release()
        // Left without the in-app back (e.g. the system navigated away): still start what was queued.
        if (shrinkQueued) kotlinx.coroutines.MainScope().launch { compression.startUnlessPaused() }
    }

    /** Starts a fresh session: skipped items return and the undo history is cleared. */
    fun restartSession() {
        viewModelScope.launch {
            writes.withLock {
                showSession(repository.restartSession(deckKey).randomSeed)
            }
        }
    }

    /** Replaces this finished round with a new one of the same size. */
    fun startAnotherRound() {
        viewModelScope.launch {
            writes.withLock {
                if (repository.startRound(preferences.roundSize.first()) > 0) showSession(repository.openSession(deckKey).randomSeed)
            }
        }
    }

    private fun showSession(seed: Long) {
        finishWatch.onNewSession()
        _celebrate.value = false
        hidden.value = emptySet()
        session.value = seed
    }

    /** Makes kept items in this deck swipeable again. */
    fun resetKeeps() {
        val def = definition ?: return
        viewModelScope.launch {
            writes.withLock {
                finishWatch.onNewSession()
                resetKeepsResult.value = repository.resetKeeps(def)
            }
        }
    }

    fun onResetKeepsShown() {
        resetKeepsResult.value = null
    }

    private companion object {
        /** Top card, two preloaded behind it, and spares while hidden items wait for the DB to catch up. */
        const val QUEUE_SIZE = 6

        /** Items kept loaded around the current one while browsing, so several quick swipes find theirs ready. */
        const val WINDOW_BEFORE = 3
        const val WINDOW_AFTER = 5
        const val CARDS_BEHIND = 2
        const val SAVE_PLACE_MILLIS = 400L
    }
}
