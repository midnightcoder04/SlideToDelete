package app.slidetodelete.feature.compress

import android.app.PendingIntent
import app.slidetodelete.data.compress.CompressionRepository
import app.slidetodelete.data.db.CompressJobEntity
import app.slidetodelete.data.delete.BatchOutcome
import app.slidetodelete.data.delete.DeletionEngine
import app.slidetodelete.data.delete.DeletionTarget
import app.slidetodelete.data.delete.RemovalMode
import app.slidetodelete.data.stats.FreedSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the trash flow shows: the system request to launch, whether it runs, and its result. */
data class TrashFlowState(
    val request: PendingIntent? = null,
    val trashing: Boolean = false,
    val message: CompressMessage? = null,
)

/**
 * Moves the originals of verified copies (compressed copies, stills, trimmed copies) to the system trash through
 * DeletionEngine, batch by batch, from a screen that can launch the system's trash request. Always the trash
 * ([RemovalMode.TRASH]), never a permanent delete, whatever "Skip trash" says. Stats count what each copy saved,
 * attributed to auto-shrink for automatic jobs.
 */
class OriginalsTrashFlow(
    private val repository: CompressionRepository,
    private val engine: DeletionEngine,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(TrashFlowState())
    val state: StateFlow<TrashFlowState> = _state

    private var jobs: List<CompressJobEntity> = emptyList()
    private val pendingBatches = ArrayDeque<List<DeletionTarget>>()
    private var currentBatch: List<DeletionTarget>? = null
    private var trashedCount = 0
    private var trashedSaved = 0L
    private var include: (CompressJobEntity) -> Boolean = { true }

    /** Starts with every original waiting for the trash request that matches [filter]. */
    fun start(filter: (CompressJobEntity) -> Boolean = { true }) {
        if (_state.value.trashing) return
        include = filter
        _state.update { it.copy(trashing = true) }
        scope.launch {
            jobs = repository.originalsReadyForTrash(filter)
            if (jobs.isEmpty()) {
                finish(CompressMessage.NothingToTrash)
                return@launch
            }
            val plan = engine.prepareReplaced(jobs.map { it.mediaId })
            // Originals already gone elsewhere: nothing to trash, just record it.
            if (plan.vanishedIds.isNotEmpty()) {
                repository.onOriginalsSettled(jobs, BatchOutcome(plan.vanishedIds, 0L, emptyList()))
            }
            trashedCount = 0
            trashedSaved = 0L
            pendingBatches.clear()
            pendingBatches.addAll(plan.batches)
            nextBatch()
        }
    }

    fun onRequestLaunched() = _state.update { it.copy(request = null) }

    fun onMessageShown() = _state.update { it.copy(message = null) }

    fun onResult(confirmed: Boolean) {
        scope.launch {
            val batch = currentBatch
            if (batch == null) {
                // The process was recreated while the dialog was open: re-check everything that was waiting.
                val waiting = repository.originalsReadyForTrash(include)
                val plan = engine.prepareReplaced(waiting.map { it.mediaId })
                val present = plan.batches.flatten().map { it.mediaId }.toSet()
                val gone = waiting.map { it.mediaId }.filter { it !in present }
                if (gone.isNotEmpty()) repository.onOriginalsSettled(waiting, BatchOutcome(gone, 0L, emptyList()))
                finish(null)
                return@launch
            }
            currentBatch = null
            val saved = jobs.associate { it.mediaId to (it.savedBytes ?: 0L).coerceAtLeast(0L) }
            val sources = jobs.filter { it.automatic }.associate { it.mediaId to FreedSource.AUTO_SHRINK }
            val outcome = engine.settleReplaced(batch, saved, sources)
            repository.onOriginalsSettled(jobs, outcome)
            trashedCount += outcome.removedCount
            trashedSaved += outcome.removedIds.sumOf { saved[it] ?: 0L }
            when {
                !confirmed -> finish(if (trashedCount > 0) CompressMessage.OriginalsTrashed(trashedCount, trashedSaved) else CompressMessage.TrashCancelled)
                pendingBatches.isNotEmpty() -> nextBatch()
                else -> finish(CompressMessage.OriginalsTrashed(trashedCount, trashedSaved))
            }
        }
    }

    private suspend fun nextBatch() {
        val batch = pendingBatches.removeFirstOrNull()
        if (batch == null) {
            finish(CompressMessage.OriginalsTrashed(trashedCount, trashedSaved))
            return
        }
        currentBatch = batch
        try {
            _state.update { it.copy(request = engine.requestFor(batch, RemovalMode.TRASH)) }
        } catch (_: SecurityException) {
            currentBatch = null
            finish(CompressMessage.TrashCancelled)
        } catch (_: IllegalArgumentException) {
            engine.settleReplaced(batch, emptyMap())
            currentBatch = null
            finish(CompressMessage.TrashCancelled)
        }
    }

    private fun finish(message: CompressMessage?) {
        pendingBatches.clear()
        if (trashedCount > 0) engine.finish()
        _state.update { it.copy(trashing = false, request = null, message = message) }
    }
}
