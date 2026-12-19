package app.slidetodelete.feature.move

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.db.MoveItemEntity
import app.slidetodelete.data.db.MoveKind
import app.slidetodelete.data.db.MoveState
import app.slidetodelete.data.delete.DeletionEngine
import app.slidetodelete.data.delete.RemovalMode
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.move.DestinationInfo
import app.slidetodelete.data.move.DestinationVerdict
import app.slidetodelete.data.move.MoveDestinations
import app.slidetodelete.data.move.MoveProgress
import app.slidetodelete.data.move.MoveQueueStatus
import app.slidetodelete.data.move.MoveRepository
import app.slidetodelete.navigation.AppRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Count and bytes of a group of items. */
data class MoveTotal(val count: Int = 0, val bytes: Long = 0L)

private fun List<MoveItemEntity>.total() = MoveTotal(size, sumOf { it.sizeBytes })

data class MovesUiState(
    val loaded: Boolean = false,
    val destination: DestinationInfo? = null,
    val destinationVerdict: DestinationVerdict? = null,
    val drafts: List<MoveItemEntity> = emptyList(),
    val queue: List<MoveItemEntity> = emptyList(),
    val status: MoveQueueStatus = MoveQueueStatus(),
    val progress: MoveProgress = MoveProgress(false, null, null),
    /** What happens to phone copies of what is confirmed now (the "Skip trash" setting). */
    val removalMode: RemovalMode = RemovalMode.TRASH,
    val originalAccess: Boolean = true,
    val removal: RemovalFlowState = RemovalFlowState(),
    val protectedSkipped: Int = 0,
) {
    val draftTotal: MoveTotal get() = drafts.total()
    val draftHasPhotosOrVideos: Boolean get() = drafts.any { it.kind == MoveKind.MEDIA && it.mediaType != MediaType.AUDIO }
    val waiting: MoveTotal get() = queue.filter { it.state == MoveState.QUEUED || it.state == MoveState.COPYING }.total()
    val moved: MoveTotal get() = queue.filter { it.state == MoveState.DONE }.total()
    val awaiting: MoveTotal get() = queue.filter { it.state == MoveState.AWAITING_REMOVAL && it.kind == MoveKind.MEDIA }.total()
    val failed: MoveTotal get() = queue.filter { it.state == MoveState.FAILED || it.state == MoveState.CANCELLED }.total()
    val finished: Int get() = queue.count { it.state in FINISHED }

    /** Enough free space for every draft, or unknown. */
    val draftFits: Boolean get() = destination?.freeBytes?.let { it >= draftTotal.bytes } ?: true

    private companion object {
        val FINISHED = setOf(MoveState.DONE, MoveState.COPIED_KEPT, MoveState.FAILED, MoveState.CANCELLED)
    }
}

@HiltViewModel
class MovesViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: MoveRepository,
    private val destinations: MoveDestinations,
    private val access: AccessRepository,
    engine: DeletionEngine,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<AppRoute.Moves>()
    private val removalFlow = PhoneCopyRemovalFlow(repository, engine, viewModelScope)

    private data class Local(
        val destination: DestinationInfo? = null,
        val verdict: DestinationVerdict? = null,
        val removalMode: RemovalMode = RemovalMode.TRASH,
        val originalAccess: Boolean = true,
        val protectedSkipped: Int = 0,
        val loaded: Boolean = false,
    )

    private val local = MutableStateFlow(Local(protectedSkipped = route.protectedSkipped))

    val uiState: StateFlow<MovesUiState> = combine(
        repository.observeItems(),
        repository.status,
        repository.progress,
        removalFlow.state,
        local,
    ) { items, status, progress, removal, l ->
        MovesUiState(
            loaded = l.loaded,
            destination = l.destination,
            destinationVerdict = l.verdict,
            drafts = items.filter { it.state == MoveState.DRAFT },
            queue = items.filter { it.state != MoveState.DRAFT },
            status = status,
            progress = progress,
            removalMode = l.removalMode,
            originalAccess = l.originalAccess,
            removal = removal,
            protectedSkipped = l.protectedSkipped,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MovesUiState())

    init {
        refresh()
        // The free space and availability change as items are copied or the drive is pulled.
        repository.status.map { it }.distinctUntilChanged().onEach { refresh() }.launchIn(viewModelScope)
        repository.progress.map { it.itemId }.distinctUntilChanged().onEach { refresh() }.launchIn(viewModelScope)
    }

    fun refresh() {
        viewModelScope.launch {
            val info = destinations.describe()
            val mode = repository.removalMode()
            local.update { it.copy(destination = info, removalMode = mode, originalAccess = access.hasOriginalMediaAccess(), loaded = true) }
        }
    }

    fun onDestinationPicked(uri: Uri) {
        val verdict = destinations.accept(uri)
        local.update { it.copy(verdict = verdict) }
        refresh()
    }

    fun onVerdictShown() = local.update { it.copy(verdict = null) }

    fun onProtectedShown() = local.update { it.copy(protectedSkipped = 0) }

    fun confirm() {
        val state = uiState.value
        val destination = state.destination ?: return
        if (state.drafts.isEmpty() || !destination.available) return
        viewModelScope.launch {
            repository.confirmDrafts(state.removalMode)
            refresh()
        }
    }

    fun discardDrafts() {
        viewModelScope.launch { repository.discardDrafts() }
    }

    fun pause() = repository.pause()

    fun resume() {
        viewModelScope.launch { repository.start() }
    }

    fun cancel() {
        viewModelScope.launch { repository.cancel() }
    }

    fun retryFailed() {
        viewModelScope.launch { repository.retryFailed() }
    }

    fun clearFinished() {
        viewModelScope.launch { repository.clearFinished() }
    }

    fun removePhoneCopies() = removalFlow.start()

    fun keepPhoneCopies() {
        viewModelScope.launch {
            repository.keepPhoneCopies(uiState.value.queue.filter { it.state == MoveState.AWAITING_REMOVAL && it.kind == MoveKind.MEDIA })
        }
    }

    fun onRequestLaunched() = removalFlow.onRequestLaunched()

    fun onRequestResult(confirmed: Boolean) = removalFlow.onResult(confirmed)

    fun onRemovalMessageShown() = removalFlow.onMessageShown()

    fun onOriginalAccessResult() = refresh()
}
