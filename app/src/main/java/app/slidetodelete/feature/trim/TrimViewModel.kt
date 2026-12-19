package app.slidetodelete.feature.trim

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slidetodelete.data.compress.CompressionProgress
import app.slidetodelete.data.compress.CompressionRepository
import app.slidetodelete.data.compress.CompressionScheduler
import app.slidetodelete.data.compress.OriginalHandling
import app.slidetodelete.data.compress.TrimHandle
import app.slidetodelete.data.compress.TrimMath
import app.slidetodelete.data.compress.TrimSelection
import app.slidetodelete.data.db.CompressJobEntity
import app.slidetodelete.data.delete.DeletionEngine
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.feature.compress.CompressMessage
import app.slidetodelete.feature.compress.OriginalsTrashFlow
import app.slidetodelete.navigation.AppRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class TrimUiState(
    val loading: Boolean = true,
    val item: MediaItem? = null,
    /** The video left the library (or was never a video). */
    val unavailable: Boolean = false,
    val durationMillis: Long = 0L,
    val selection: TrimSelection = TrimSelection(0L, 0L),
    val thumbnails: List<ImageBitmap> = emptyList(),
    /** The queued trim, once saved. */
    val job: CompressJobEntity? = null,
    val progress: CompressionProgress = CompressionProgress(false, null, null),
    /** The video is already queued, or waits for a decision on the Compress screen. */
    val alreadyBusy: Boolean = false,
    val originals: OriginalHandling = OriginalHandling.DEFAULT,
    val trashRequest: PendingIntent? = null,
    val trashing: Boolean = false,
    val message: CompressMessage? = null,
) {
    val valid: Boolean get() = item != null && TrimMath.isValid(selection, durationMillis)
    val savingBytes: Long get() = item?.let { TrimMath.savingBytes(it.sizeBytes, durationMillis, selection) } ?: 0L
    val saved: Boolean get() = job != null
}

/**
 * The trim screen: picks the kept range, queues a TRIM job (processed by the compression worker through the usual
 * verify-then-publish pipeline), then asks once whether the original goes to the system trash.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TrimViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @param:ApplicationContext private val context: Context,
    private val repository: CompressionRepository,
    scheduler: CompressionScheduler,
    engine: DeletionEngine,
) : ViewModel() {

    private val mediaId = savedStateHandle.toRoute<AppRoute.Trim>().mediaId

    private data class Local(
        val loading: Boolean = true,
        val item: MediaItem? = null,
        val unavailable: Boolean = false,
        val durationMillis: Long = 0L,
        val selection: TrimSelection = TrimSelection(0L, 0L),
        val thumbnails: List<ImageBitmap> = emptyList(),
        val jobId: Long? = null,
        val alreadyBusy: Boolean = false,
    )

    private val local = MutableStateFlow(Local(jobId = savedStateHandle.get<Long>(KEY_JOB)))
    private val handle = savedStateHandle
    private val trash = OriginalsTrashFlow(repository, engine, viewModelScope)

    val uiState: StateFlow<TrimUiState> = combine(
        local,
        local.flatMapLatest { l -> l.jobId?.let { repository.observeJob(it) } ?: flowOf(null) },
        scheduler.progress,
        repository.settings,
        trash.state,
    ) { l, job, progress, settings, t ->
        TrimUiState(
            loading = l.loading,
            item = l.item,
            unavailable = l.unavailable,
            durationMillis = l.durationMillis,
            selection = l.selection,
            thumbnails = l.thumbnails,
            job = job,
            progress = progress,
            alreadyBusy = l.alreadyBusy,
            originals = settings.originals,
            trashRequest = t.request,
            trashing = t.trashing,
            message = t.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrimUiState())

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val item = repository.mediaItem(mediaId)
        if (item == null || item.type != app.slidetodelete.data.media.MediaType.VIDEO) {
            local.update { it.copy(loading = false, unavailable = true) }
            return
        }
        val (duration, frames) = withContext(Dispatchers.IO) { probe(item) }
        val total = duration ?: item.durationMillis ?: 0L
        local.update {
            it.copy(
                loading = false,
                item = item,
                durationMillis = total,
                selection = if (it.selection.endMillis > 0) it.selection else TrimMath.full(total),
                thumbnails = frames,
            )
        }
    }

    /** Duration and a strip of small frames, evenly spaced. Read-only. */
    private fun probe(item: MediaItem): Pair<Long?, List<ImageBitmap>> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, item.uri.toUri())
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            val frames = if (duration != null && duration > 0) {
                (0 until FRAMES).mapNotNull { i ->
                    val atUs = duration * 1000L * (2 * i + 1) / (2 * FRAMES)
                    runCatching {
                        retriever.getScaledFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, FRAME_PX, FRAME_PX)
                    }.getOrNull()?.let { bitmap: Bitmap -> bitmap.asImageBitmap() }
                }
            } else {
                emptyList()
            }
            duration to frames
        } catch (_: RuntimeException) {
            null to emptyList()
        } finally {
            runCatching { retriever.release() }
        }
    }

    // --- Selection ---------------------------------------------------------------------------------

    fun move(handle: TrimHandle, positionMillis: Long) {
        if (local.value.jobId != null) return
        local.update { it.copy(selection = TrimMath.move(it.selection, handle, positionMillis, it.durationMillis)) }
    }

    fun nudge(handle: TrimHandle, steps: Int) {
        if (local.value.jobId != null) return
        local.update { it.copy(selection = TrimMath.nudge(it.selection, handle, steps, it.durationMillis)) }
    }

    // --- Saving ------------------------------------------------------------------------------------

    fun save() {
        val state = uiState.value
        val item = state.item ?: return
        if (!state.valid || state.saved) return
        viewModelScope.launch {
            val id = repository.enqueueTrim(item, state.selection)
            if (id == null) {
                local.update { it.copy(alreadyBusy = true) }
            } else {
                handle[KEY_JOB] = id
                local.update { it.copy(jobId = id) }
            }
        }
    }

    /** The one question after a trim: [moveToTrash] sends the original to the system trash request, else both stay. */
    fun decide(moveToTrash: Boolean) {
        val job = uiState.value.job ?: return
        viewModelScope.launch {
            repository.decide(job.id, moveToTrash)
            if (moveToTrash) trash.start { it.id == job.id }
        }
    }

    fun onTrashRequestLaunched() = trash.onRequestLaunched()

    fun onTrashResult(confirmed: Boolean) = trash.onResult(confirmed)

    fun onMessageShown() = trash.onMessageShown()

    private companion object {
        const val KEY_JOB = "trimJobId"
        const val FRAMES = 8
        const val FRAME_PX = 160
    }
}
