package app.slidetodelete.feature.audio

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.data.analysis.MediaAnalysisScheduler
import app.slidetodelete.data.audio.AudioAnalysis
import app.slidetodelete.data.audio.AudioCategory
import app.slidetodelete.data.audio.AudioEntry
import app.slidetodelete.data.audio.AudioRepository
import app.slidetodelete.data.audio.AudioSnapshot
import app.slidetodelete.data.audio.AudioSort
import app.slidetodelete.data.media.MediaIndexScheduler
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.protect.StageOutcome
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AudioUiState(
    val access: AccessStatus = AccessStatus.NOT_REQUESTED,
    /** False until the access state has been read once (avoids flashing the prompt). */
    val accessResolved: Boolean = false,
    val loading: Boolean = true,
    val indexing: Boolean = false,
    val snapshot: AudioSnapshot = AudioSnapshot.Empty,
    val category: AudioCategory? = null,
    val bucketId: Long? = null,
    val sort: AudioSort = AudioSort.SIZE,
    val list: List<AudioEntry> = emptyList(),
    /** Selected ids with their sizes. */
    val selected: Map<Long, Long> = emptyMap(),
    val busy: Boolean = false,
    val autoplay: Boolean = false,
) {
    val hasAccess: Boolean get() = access == AccessStatus.GRANTED
    val selectedCount: Int get() = selected.size
    val selectedBytes: Long get() = selected.values.sum()

    /** Copies "select extra copies" would pick in the duplicates view. */
    val duplicateExtras: List<AudioEntry> get() = snapshot.duplicates.flatMap { it.removable }
}

sealed interface AudioEvent {
    data class Staged(val outcome: StageOutcome) : AudioEvent
    data object ProtectedItem : AudioEvent
    data object ScanStarted : AudioEvent

    /** The selection was drafted for moving; [protectedSkipped] protected files were left out. */
    data class Move(val protectedSkipped: Int) : AudioEvent
}

/**
 * The Audio screen: audio access (asked only here), category cards, the filtered and sorted list, multi-select and
 * staging. Playback lives in the screen ([rememberAudioPlayerState]) so it stops when the screen goes away.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AudioViewModel @Inject constructor(
    private val access: AccessRepository,
    private val repository: AudioRepository,
    private val indexScheduler: MediaIndexScheduler,
    private val analysisScheduler: MediaAnalysisScheduler,
    preferences: UserPreferencesRepository,
    private val moves: app.slidetodelete.data.move.MoveRepository,
) : ViewModel() {

    val permissions: Array<String> = access.permissionsFor(AccessTier.AUDIO)

    private data class Local(
        val category: AudioCategory? = null,
        val bucketId: Long? = null,
        val sort: AudioSort = AudioSort.SIZE,
        val selected: Map<Long, Long> = emptyMap(),
        val busy: Boolean = false,
    )

    private val local = MutableStateFlow(Local())
    private val _events = Channel<AudioEvent>(Channel.BUFFERED)
    val events: Flow<AudioEvent> = _events.receiveAsFlow()

    private val audioStatus = access.state.map { it[AccessTier.AUDIO] }.distinctUntilChanged()

    private val snapshot: Flow<AudioSnapshot?> = audioStatus.flatMapLatest { status ->
        if (status == AccessStatus.GRANTED) repository.observe() else flowOf(null)
    }

    val uiState: StateFlow<AudioUiState> = combine(
        combine(audioStatus, access.resolved) { status, resolved -> status to resolved },
        snapshot,
        indexScheduler.indexingState.map { it.running }.distinctUntilChanged(),
        local,
        preferences.autoplayAudio,
    ) { (status, resolved), snap, indexing, l, autoplay ->
        val s = snap ?: AudioSnapshot.Empty
        // A category or folder that emptied (everything staged) falls back to "all".
        val bucket = l.bucketId?.takeIf { id -> s.folders.any { it.bucketId == id } }
        val listed = AudioAnalysis.list(s, l.category, bucket, l.sort)
        val live = s.entries.mapTo(HashSet()) { it.id }
        AudioUiState(
            access = status,
            accessResolved = resolved,
            loading = status == AccessStatus.GRANTED && snap == null,
            indexing = indexing,
            snapshot = s,
            category = l.category,
            bucketId = bucket,
            sort = l.sort,
            list = listed,
            selected = l.selected.filterKeys { it in live },
            busy = l.busy,
            autoplay = autoplay,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AudioUiState())

    init {
        // With access already granted, make sure the index has caught up with audio added since the last sync.
        if (access.hasAudioAccess()) indexScheduler.requestSync(afterCurrent = true)
    }

    fun onAudioRequestResult(activity: Activity?) {
        viewModelScope.launch {
            access.onAudioRequestResult(activity)
            if (access.hasAudioAccess()) indexScheduler.requestSync(afterCurrent = true)
        }
    }

    fun appSettingsIntent() = access.appSettingsIntent()

    fun setCategory(category: AudioCategory?) = local.update { it.copy(category = category) }

    fun setFolder(bucketId: Long?) = local.update { it.copy(bucketId = bucketId) }

    fun setSort(sort: AudioSort) = local.update { it.copy(sort = sort) }

    fun toggle(entry: AudioEntry) {
        if (entry.isProtected) {
            _events.trySend(AudioEvent.ProtectedItem)
            return
        }
        local.update {
            val sel = if (entry.id in it.selected) it.selected - entry.id else it.selected + (entry.id to entry.item.sizeBytes)
            it.copy(selected = sel)
        }
    }

    fun clearSelection() = local.update { it.copy(selected = emptyMap()) }

    /** Selects every duplicate copy except each group's keeper (and kept or protected copies). */
    fun selectDuplicateExtras() {
        val extras = uiState.value.duplicateExtras
        local.update { l -> l.copy(selected = l.selected + extras.associate { it.id to it.item.sizeBytes }) }
    }

    fun startDuplicateScan() {
        viewModelScope.launch {
            analysisScheduler.requestNow()
            _events.send(AudioEvent.ScanStarted)
        }
    }

    fun stageSelected() {
        val ids = uiState.value.selected.keys.toList()
        if (ids.isEmpty() || local.value.busy) return
        local.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val outcome = repository.stage(ids)
                local.update { it.copy(selected = it.selected - ids.toSet()) }
                _events.send(AudioEvent.Staged(outcome))
            } finally {
                local.update { it.copy(busy = false) }
            }
        }
    }

    /** Hands the selection to the move queue (confirmed on the Moves screen); protected files are left out. */
    fun moveSelected() {
        val ids = uiState.value.selected.keys.toList()
        if (ids.isEmpty() || local.value.busy) return
        local.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val outcome = moves.draftMedia(ids, app.slidetodelete.data.stats.FreedSource.AUDIO_KEY)
                if (outcome.drafted == 0) {
                    _events.send(AudioEvent.Staged(StageOutcome(0, outcome.protectedSkipped)))
                } else {
                    local.update { it.copy(selected = it.selected - ids.toSet()) }
                    _events.send(AudioEvent.Move(outcome.protectedSkipped))
                }
            } finally {
                local.update { it.copy(busy = false) }
            }
        }
    }
}
