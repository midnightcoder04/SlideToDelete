package app.slidetodelete.feature.compress

import android.app.PendingIntent
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.compress.AutoOriginalAction
import app.slidetodelete.data.compress.AutoShrinkPlanner
import app.slidetodelete.data.compress.Candidate
import app.slidetodelete.data.compress.CandidateEstimator
import app.slidetodelete.data.compress.CompressionProgress
import app.slidetodelete.data.compress.CompressionRepository
import app.slidetodelete.data.compress.CompressionScheduler
import app.slidetodelete.data.compress.CompressionSettings
import app.slidetodelete.data.compress.JobState
import app.slidetodelete.data.compress.OriginalState
import app.slidetodelete.data.compress.PhotoMaxDimension
import app.slidetodelete.data.compress.PhotoPreset
import app.slidetodelete.data.compress.QueueMode
import app.slidetodelete.data.compress.VideoPreset
import app.slidetodelete.data.db.CompressJobEntity
import app.slidetodelete.data.delete.DeletionEngine
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.navigation.AppRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class CompressTab { VIDEOS, PHOTOS }

sealed interface CompressMessage {
    data class Queued(val count: Int) : CompressMessage
    data class OriginalsTrashed(val count: Int, val savedBytes: Long) : CompressMessage
    data object TrashCancelled : CompressMessage
    data object NothingToTrash : CompressMessage
}

data class CompressUiState(
    val loading: Boolean = true,
    /** Presets for the next batch (start from the Settings defaults). */
    val settings: CompressionSettings = CompressionSettings(),
    val tab: CompressTab = CompressTab.VIDEOS,
    val videos: List<Candidate> = emptyList(),
    val photos: List<Candidate> = emptyList(),
    /** Items handed over from Browse or a smart view; null when showing the whole library. */
    val handedOver: Int? = null,
    /** Handed-over items that are not worth compressing or not supported. */
    val handedOverDropped: Int = 0,
    val selected: Set<Long> = emptySet(),
    val jobs: List<CompressJobEntity> = emptyList(),
    val queueMode: QueueMode = QueueMode.ACTIVE,
    val progress: CompressionProgress = CompressionProgress(false, null, null),
    val needsOriginalAccess: Boolean = false,
    val trashRequest: PendingIntent? = null,
    val trashing: Boolean = false,
    val message: CompressMessage? = null,
) {
    val candidates: List<Candidate> get() = if (tab == CompressTab.VIDEOS) videos else photos
    private val all: List<Candidate> get() = videos + photos
    val selectedCandidates: List<Candidate> get() = all.filter { it.item.id in selected }
    val selectedSaving: Long get() = selectedCandidates.sumOf { it.savingBytes }

    val queued: Int get() = jobs.count { it.state == JobState.QUEUED }
    val running: CompressJobEntity? get() = jobs.firstOrNull { it.state == JobState.RUNNING }
    val queueActive: Boolean get() = queued > 0 || running != null
    val finished: List<CompressJobEntity> get() = jobs.filter { it.state.finished }
    val awaitingTrash: List<CompressJobEntity> get() = jobs.filter { it.state == JobState.DONE && it.originalState == OriginalState.AWAITING_TRASH }

    /** Trimmed copies whose original waits for the user's answer (trash or keep). */
    val awaitingDecision: List<CompressJobEntity> get() = jobs.filter { it.state == JobState.DONE && it.originalState == OriginalState.AWAITING_DECISION }

    /** Queued auto-shrink items (they run only while charging). */
    val queuedAutomatic: Int get() = jobs.count { it.state == JobState.QUEUED && it.automatic }
    val savedTotal: Long get() = jobs.filter { it.state == JobState.DONE }.sumOf { (it.savedBytes ?: 0L).coerceAtLeast(0L) }
}

@HiltViewModel
class CompressViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: CompressionRepository,
    scheduler: CompressionScheduler,
    private val engine: DeletionEngine,
    private val access: AccessRepository,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<AppRoute.Compress>()
    private val selectionSet = route.selectionSet

    private val trash = OriginalsTrashFlow(repository, engine, viewModelScope)

    private data class Local(
        val settings: CompressionSettings? = null,
        val tab: CompressTab = CompressTab.VIDEOS,
        val selected: Set<Long> = emptySet(),
        val preselected: Boolean = false,
        val message: CompressMessage? = null,
    )

    private val local = MutableStateFlow(Local())

    private data class Candidates(
        val source: Pair<List<MediaItem>, Boolean>,
        val busy: Set<Long>,
        val copied: Set<String>,
        val defaults: CompressionSettings,
    )

    /** Library candidates, or the handed-over selection loaded once. */
    private val source: Flow<Pair<List<MediaItem>, Boolean>> =
        if (selectionSet != null) flow { emit(repository.selection(selectionSet) to true) }
        else flow { repository.observeCandidates().collect { emit(it to false) } }

    val uiState: StateFlow<CompressUiState> = combine(
        combine(source, repository.observeBusyIds(), repository.observeCopiedKeys(), repository.settings) { s, b, c, st -> Candidates(s, b, c, st) },
        repository.observeJobs(),
        repository.queueMode,
        scheduler.progress,
        combine(local, trash.state) { l, t -> l to t },
    ) { (src, busy, copied, defaults), jobs, mode, progress, (l, t) ->
        val settings = l.settings ?: defaults
        val (items, handedOver) = src
        val ranked = CandidateEstimator.rank(items, settings, repository.hevcAvailable, exclude = busy, copied = copied)
        val videos = ranked.filter { it.item.type == MediaType.VIDEO }
        val photos = ranked.filter { it.item.type == MediaType.IMAGE }
        val visibleIds = ranked.mapTo(HashSet()) { it.item.id }
        if (handedOver && !l.preselected && items.isNotEmpty()) {
            // Pre-select the handed-over items once, and open the tab that has most of them.
            local.update {
                it.copy(
                    selected = visibleIds,
                    preselected = true,
                    tab = if (photos.size > videos.size) CompressTab.PHOTOS else CompressTab.VIDEOS,
                )
            }
        }
        CompressUiState(
            loading = false,
            settings = settings,
            tab = l.tab,
            videos = videos,
            photos = photos,
            handedOver = if (handedOver) items.size else null,
            handedOverDropped = if (handedOver) items.count { it.id !in visibleIds } else 0,
            selected = l.selected.filterTo(HashSet()) { it in visibleIds },
            jobs = jobs,
            queueMode = mode,
            progress = progress,
            needsOriginalAccess = !access.hasOriginalMediaAccess(),
            trashRequest = t.request,
            trashing = t.trashing,
            message = l.message ?: t.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CompressUiState())

    init {
        // Opened from the auto-shrink summary with MANAGE_MEDIA held and "move originals to trash" set: the request
        // for the automatic jobs' originals runs at once; with MANAGE_MEDIA the system completes it without a dialog.
        // This needs the screen (an activity launches the request), which is why it is not done in the background.
        if (route.autoTrash) {
            viewModelScope.launch {
                val handling = repository.settings.first().originals
                if (AutoShrinkPlanner.originalAction(handling, access.canManageMedia()) == AutoOriginalAction.TRASH_ON_OPEN) {
                    trash.start { it.automatic }
                }
            }
        }
    }

    fun needsOriginalAccess(): Boolean = access.hasMediaAccess() && !access.hasOriginalMediaAccess()

    // --- Presets and selection ---------------------------------------------------------------------

    private fun updateSettings(transform: (CompressionSettings) -> CompressionSettings) =
        local.update { it.copy(settings = transform(it.settings ?: uiState.value.settings)) }

    fun setVideoPreset(preset: VideoPreset) = updateSettings { it.copy(videoPreset = preset) }
    fun setPhotoPreset(preset: PhotoPreset) = updateSettings { it.copy(photoPreset = preset) }
    fun setPhotoMax(max: PhotoMaxDimension) = updateSettings { it.copy(photoMaxDimension = max) }

    fun setTab(tab: CompressTab) = local.update { it.copy(tab = tab) }

    fun toggle(id: Long) = local.update { if (id in it.selected) it.copy(selected = it.selected - id) else it.copy(selected = it.selected + id) }

    fun selectAllInTab() = local.update { it.copy(selected = it.selected + uiState.value.candidates.map { c -> c.item.id }) }

    fun clearSelection() = local.update { it.copy(selected = emptySet()) }

    // --- Queue -------------------------------------------------------------------------------------

    fun start() {
        val state = uiState.value
        val items = state.selectedCandidates.map { it.item }
        if (items.isEmpty()) return
        viewModelScope.launch {
            val n = repository.enqueue(items, state.settings)
            local.update { it.copy(selected = emptySet(), message = CompressMessage.Queued(n)) }
        }
    }

    fun pause() {
        viewModelScope.launch { repository.pause() }
    }

    fun resume() {
        viewModelScope.launch { repository.resume() }
    }

    fun cancel() {
        viewModelScope.launch { repository.cancel() }
    }

    fun clearFinished() {
        viewModelScope.launch { repository.clearFinished() }
    }

    fun onMessageShown() {
        local.update { it.copy(message = null) }
        trash.onMessageShown()
    }

    // --- Originals: moved to the system trash through DeletionEngine, never before a verified copy exists ----

    fun moveOriginalsToTrash() = trash.start()

    fun onTrashRequestLaunched() = trash.onRequestLaunched()

    fun onTrashResult(confirmed: Boolean) = trash.onResult(confirmed)

    /** A trimmed copy's original: [moveToTrash] sends just that original to the trash request, else it is kept. */
    fun decide(job: CompressJobEntity, moveToTrash: Boolean) {
        viewModelScope.launch {
            repository.decide(job.id, moveToTrash)
            if (moveToTrash) trash.start { it.id == job.id }
        }
    }

    /** Defaults from Settings, for the "originals" line. */
    suspend fun defaults(): CompressionSettings = repository.settings.first()
}
