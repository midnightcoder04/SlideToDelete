package app.slidetodelete.feature.quickwin

import android.content.Intent
import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.analysis.MediaAnalysisScheduler
import app.slidetodelete.data.db.StagedTotal
import app.slidetodelete.data.media.IndexingState
import app.slidetodelete.data.media.MediaIndexScheduler
import app.slidetodelete.data.prefs.CleanupTotals
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.protect.StageOutcome
import app.slidetodelete.data.quickwin.FreedResult
import app.slidetodelete.data.quickwin.QuickWinCandidates
import app.slidetodelete.data.quickwin.QuickWinProgress
import app.slidetodelete.data.quickwin.QuickWinRules
import app.slidetodelete.data.quickwin.QuickWinStatus
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.data.smart.SmartCleanupRepository
import app.slidetodelete.data.stats.StatsRepository
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.feature.share.ShareCardContent
import app.slidetodelete.feature.share.ShareCardFormat
import app.slidetodelete.feature.share.ShareCardMaker
import app.slidetodelete.feature.share.ShareCardPalette
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class QuickWinUiState(
    /** True until the smart-cleanup snapshot exists. */
    val loading: Boolean = true,
    val candidates: QuickWinCandidates = QuickWinCandidates.Empty,
    /** Selected ids, limited to what can be selected now. */
    val selected: Set<Long> = emptySet(),
    val selectedBytes: Long = 0L,
    val progress: QuickWinProgress = QuickWinProgress(),
    val indexing: IndexingState = IndexingState.Idle,
    /** Everything waiting in Review (also items staged by this flow on an earlier trip there). */
    val staged: StagedTotal = StagedTotal(0, 0L),
    val busy: Boolean = false,
    /** Set once something was freed through Review: the flow ends on the result. */
    val result: FreedResult? = null,
    val share: ShareCardContent? = null,
) {
    val canReview: Boolean get() = !busy && (selected.isNotEmpty() || staged.itemCount > 0)

    /** Nothing to offer, and nothing more is coming. */
    val nothingToDo: Boolean get() = !loading && candidates.isEmpty && !progress.stillLooking && staged.itemCount == 0
}

sealed interface QuickWinEvent {
    data class OpenReview(val outcome: StageOutcome) : QuickWinEvent
}

/**
 * The first-run quick win: largest videos and exact duplicates from the smart-cleanup snapshot, a selection, and then
 * the app's normal Review screen (which owns the confirmation and `DeletionEngine`). This view model only writes
 * staged rows through [SmartCleanupRepository.stage], which skips protected items; it never touches a file.
 */
@HiltViewModel
class QuickWinViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val repository: SmartCleanupRepository,
    analysis: MediaAnalysisScheduler,
    index: MediaIndexScheduler,
    swipe: SwipeRepository,
    private val preferences: UserPreferencesRepository,
    stats: StatsRepository,
    private val shareCards: ShareCardMaker,
) : ViewModel() {

    private val selection = MutableStateFlow<Set<Long>>(emptySet())
    private val busy = MutableStateFlow(false)
    private val seenGroups = HashSet<String>()

    /** Lifetime totals when the user last went to Review from here ([bytes, items]); survives process death. */
    private val baseline = savedStateHandle.getStateFlow<LongArray?>(KEY_BASELINE, null)

    private val candidates = repository.snapshot.map { it?.let(QuickWinRules::candidates) }

    private val progress = combine(index.indexingState, analysis.state, repository.snapshot) { idx, an, snap ->
        QuickWinProgress(idx.running, an.running, snap?.photosAnalyzed ?: 0, snap?.photoCount ?: 0) to idx
    }

    private val result = combine(baseline, preferences.cleanupTotals) { base, totals ->
        QuickWinRules.result(base?.let { CleanupTotals(it[0], it[1]) }, totals)
    }

    private val share = combine(preferences.cleanupTotals, stats.observeBySource(), stats.observeTrackingSince()) { totals, bySource, since ->
        ShareCardFormat.content(totals, bySource, since)
    }

    val uiState: StateFlow<QuickWinUiState> = combine(
        candidates,
        combine(selection, busy, ::Pair),
        progress,
        swipe.observeStagedTotal(),
        combine(result, share, ::Pair),
    ) { c, (sel, isBusy), (prog, idx), staged, (res, shareContent) ->
        val cand = c ?: QuickWinCandidates.Empty
        val effective = QuickWinRules.effectiveSelection(cand, sel)
        QuickWinUiState(
            loading = c == null,
            candidates = cand,
            selected = effective,
            selectedBytes = QuickWinRules.selectedBytes(cand, effective),
            progress = prog,
            indexing = idx,
            staged = staged,
            busy = isBusy,
            result = res,
            share = shareContent,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), QuickWinUiState())

    private val _events = Channel<QuickWinEvent>(Channel.BUFFERED)
    val events: Flow<QuickWinEvent> = _events.receiveAsFlow()

    private val _shareIntents = Channel<Intent>(Channel.BUFFERED)
    val shareIntents: Flow<Intent> = _shareIntents.receiveAsFlow()

    private val _preview = MutableStateFlow<Bitmap?>(null)

    /** The share card as it will be sent, for the result screen. */
    val preview: StateFlow<Bitmap?> = _preview.asStateFlow()

    init {
        // Duplicates need the content hashes of the analysis; start it now (the user is waiting), like the cleanup hub.
        viewModelScope.launch { analysis.requestNow() }
        // Pre-select the extra copies of every group as it is found; un-ticked copies stay un-ticked.
        candidates.filterNotNull().onEach { c ->
            val (groups, ids) = QuickWinRules.preselectNew(c, seenGroups)
            seenGroups += groups
            if (ids.isNotEmpty()) selection.update { it + ids }
        }.launchIn(viewModelScope)
        // Something was freed through this flow: it is done for good.
        viewModelScope.launch {
            result.filterNotNull().first()
            preferences.setQuickWinStatus(QuickWinStatus.COMPLETED)
        }
    }

    fun toggle(id: Long) {
        if (busy.value || id !in uiState.value.candidates.sizes) return
        selection.update { if (id in it) it - id else it + id }
    }

    fun selectAllVideos() = selection.update { it + uiState.value.candidates.videoIds }

    fun clearVideos() = selection.update { it - uiState.value.candidates.videoIds }

    /**
     * Stages the selection (duplicates and videos under their smart-cleanup sources, so Stats credits smart cleanup)
     * and opens Review. Remembers the lifetime totals first: what Review frees is measured against them.
     */
    fun review() {
        val state = uiState.value
        if (!state.canReview) return
        busy.value = true
        viewModelScope.launch {
            try {
                if (baseline.value == null) {
                    val totals = preferences.cleanupTotals.first()
                    savedStateHandle[KEY_BASELINE] = longArrayOf(totals.bytesFreed, totals.itemsRemoved)
                }
                val dupIds = state.selected.filter { it in state.candidates.duplicateExtraIds }
                val videoIds = state.selected.filter { it in state.candidates.videoIds }
                val dup = if (dupIds.isEmpty()) StageOutcome(0, 0) else repository.stage(dupIds, SmartCard.DUPLICATES)
                val vid = if (videoIds.isEmpty()) StageOutcome(0, 0) else repository.stage(videoIds, SmartCard.LARGE_VIDEOS)
                selection.update { it - state.selected }
                _events.send(QuickWinEvent.OpenReview(StageOutcome(dup.staged + vid.staged, dup.protectedSkipped + vid.protectedSkipped)))
            } finally {
                busy.value = false
            }
        }
    }

    /**
     * Closing before the end: never offered again. [then] (leaving the screen) runs once the flag is stored, so the
     * write is not cancelled with this view model.
     */
    fun dismiss(then: () -> Unit) {
        viewModelScope.launch {
            // A finished quick win stays completed (the preference never goes back from COMPLETED either).
            if (uiState.value.result == null) preferences.setQuickWinStatus(QuickWinStatus.DISMISSED)
            then()
        }
    }

    fun renderPreview(palette: ShareCardPalette) {
        val content = uiState.value.share ?: return
        viewModelScope.launch { _preview.value = shareCards.render(content, palette) }
    }

    fun share(palette: ShareCardPalette) {
        val content = uiState.value.share ?: return
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                shareCards.shareIntent(content, palette)?.let { _shareIntents.send(it) }
            } finally {
                busy.value = false
            }
        }
    }

    private companion object {
        const val KEY_BASELINE = "quick_win_baseline"
    }
}
