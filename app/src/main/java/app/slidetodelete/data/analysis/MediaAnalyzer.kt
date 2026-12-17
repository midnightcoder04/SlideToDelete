package app.slidetodelete.data.analysis

import androidx.sqlite.db.SimpleSQLiteQuery
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.db.AnalysisDao
import app.slidetodelete.data.db.AnalysisTargetRow
import app.slidetodelete.data.db.MediaAnalysisEntity
import app.slidetodelete.data.db.VisualState
import app.slidetodelete.data.smart.SmartQueries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** Progress of one analysis run. [total] is the number of items the current phase has to process. */
data class AnalysisProgress(val phase: Phase, val processed: Int, val total: Int) {
    enum class Phase { PREPARING, VISUAL, PARTIAL_HASH, FULL_HASH }
}

sealed interface AnalysisResult {
    data class Done(val visual: Int, val partialHashes: Int, val fullHashes: Int, val pruned: Int) : AnalysisResult
    data object NoAccess : AnalysisResult
}

/**
 * Computes and caches per-item signals (see [MediaAnalysisEntity]). Resumable by construction: every batch is
 * written before the next starts and finished work is never redone while the change stamp holds, so a stopped
 * run picks up where it left off. Read-only towards user files.
 *
 * Order: prune and invalidate the cache, visual signals for photos (newest first, so recent shots show up
 * first), partial hashes for size collisions, full hashes for partial collisions.
 */
@Singleton
class MediaAnalyzer @Inject constructor(
    private val dao: AnalysisDao,
    private val reader: MediaContentReader,
    private val access: AccessRepository,
    private val clock: Clock,
) {
    suspend fun run(onProgress: (AnalysisProgress) -> Unit = {}): AnalysisResult = withContext(Dispatchers.IO) {
        if (!access.hasMediaAccess()) return@withContext AnalysisResult.NoAccess
        onProgress(AnalysisProgress(AnalysisProgress.Phase.PREPARING, 0, 0))

        val q = SmartQueries.analysisTargets()
        val targets = dao.analysisTargets(SimpleSQLiteQuery(q.sql, q.args.toTypedArray()))
        val stamps = targets.associate { it.id to ChangeStamp(it.id, it.sizeBytes, it.dateModifiedSeconds) }
        val plan = AnalysisCachePlanner.plan(stamps.values, dao.allAnalysis())
        plan.dropIds.chunked(CHUNK).forEach { dao.deleteAnalysis(it) }
        val rows = HashMap(plan.valid)
        val byId = targets.associateBy { it.id }

        // --- Visual signals --------------------------------------------------------------------------
        val visualTargets = targets.filter { AnalysisCachePlanner.needsVisual(it.isPhoto, rows[it.id]) }
        var visualDone = 0
        for (batch in visualTargets.chunked(BATCH)) {
            val updated = batch.map { t ->
                currentCoroutineContext().ensureActive()
                val signals = reader.visualSignals(t.uri)
                row(rows, stamps.getValue(t.id)).copy(
                    visualState = if (signals == null) VisualState.FAILED else VisualState.DONE,
                    dhash = signals?.dhash,
                    sharpness = signals?.sharpness,
                    luminance = signals?.luminance,
                    updatedAtMillis = clock.millis(),
                )
            }
            save(rows, updated)
            visualDone += batch.size
            onProgress(AnalysisProgress(AnalysisProgress.Phase.VISUAL, visualDone, visualTargets.size))
        }

        // --- Partial hashes within size collisions ---------------------------------------------------
        val partialIds = DuplicateGrouper.needingPartial(hashEntries(targets, rows))
        var partialDone = 0
        for (batch in partialIds.chunked(BATCH)) {
            val updated = batch.map { id ->
                currentCoroutineContext().ensureActive()
                val hash = reader.partialHash(byId.getValue(id).uri)
                row(rows, stamps.getValue(id)).copy(partialHash = hash, hashFailed = hash == null, updatedAtMillis = clock.millis())
            }
            save(rows, updated)
            partialDone += batch.size
            onProgress(AnalysisProgress(AnalysisProgress.Phase.PARTIAL_HASH, partialDone, partialIds.size))
        }

        // --- Full hashes within partial collisions ---------------------------------------------------
        val fullIds = DuplicateGrouper.needingFull(hashEntries(targets, rows))
        var fullDone = 0
        val context = currentCoroutineContext()
        for (id in fullIds) {
            context.ensureActive()
            val hash = reader.fullHash(byId.getValue(id).uri) { context.ensureActive() }
            save(rows, listOf(row(rows, stamps.getValue(id)).copy(fullHash = hash, hashFailed = hash == null, updatedAtMillis = clock.millis())))
            fullDone++
            onProgress(AnalysisProgress(AnalysisProgress.Phase.FULL_HASH, fullDone, fullIds.size))
        }

        AnalysisResult.Done(visualTargets.size, partialIds.size, fullIds.size, plan.dropIds.size)
    }

    private fun row(rows: Map<Long, MediaAnalysisEntity>, stamp: ChangeStamp): MediaAnalysisEntity =
        rows[stamp.id] ?: AnalysisCachePlanner.freshRow(stamp, clock.millis())

    private suspend fun save(rows: MutableMap<Long, MediaAnalysisEntity>, updated: List<MediaAnalysisEntity>) {
        dao.upsertAnalysis(updated)
        updated.forEach { rows[it.mediaId] = it }
    }

    private fun hashEntries(targets: List<AnalysisTargetRow>, rows: Map<Long, MediaAnalysisEntity>) = targets.map { t ->
        val r = rows[t.id]
        HashEntry(t.id, t.sizeBytes, r?.partialHash, r?.fullHash, r?.hashFailed ?: false)
    }

    private companion object {
        /** Items per database write; small enough that a stop loses little work. */
        const val BATCH = 24
        const val CHUNK = 500
    }
}
