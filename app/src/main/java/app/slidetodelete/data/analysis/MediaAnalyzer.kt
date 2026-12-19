package app.slidetodelete.data.analysis

import android.os.Process
import androidx.sqlite.db.SimpleSQLiteQuery
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.db.AnalysisDao
import app.slidetodelete.data.db.AnalysisTargetRow
import app.slidetodelete.data.db.MediaAnalysisEntity
import app.slidetodelete.data.db.MotionState
import app.slidetodelete.data.db.VisualState
import app.slidetodelete.data.compress.MotionScan
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.smart.SmartQueries
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.Clock
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

/** Progress of one analysis run. [total] is the number of items the current phase has to process. */
data class AnalysisProgress(val phase: Phase, val processed: Int, val total: Int) {
    enum class Phase { PREPARING, VISUAL, MOTION, PARTIAL_HASH, FULL_HASH }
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
 * first), motion-photo checks of JPEG/HEIC photos, partial hashes for size collisions, full hashes for partial
 * collisions.
 */
@Singleton
class MediaAnalyzer @Inject constructor(
    private val dao: AnalysisDao,
    private val reader: MediaContentReader,
    private val access: AccessRepository,
    private val clock: Clock,
) {
    /**
     * One background-priority thread for all decoding and hashing. On Dispatchers.IO the analysis ran at default
     * priority and competed with the UI on equal terms (about 170% CPU on a device while scrolling); a single
     * THREAD_PRIORITY_BACKGROUND thread bounds it to one core that the scheduler deprioritises whenever the app is
     * drawing. Binder calls (MediaStore thumbnails) carry the caller's priority into the media provider.
     */
    private val dispatcher by lazy {
        Executors.newSingleThreadExecutor { task ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                task.run()
            }, "media-analysis").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }

    suspend fun run(onProgress: (AnalysisProgress) -> Unit = {}): AnalysisResult = withContext(dispatcher) {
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

        // --- Motion photos: the size of each embedded clip --------------------------------------------
        val originalAvailable = access.hasOriginalMediaAccess()
        val motionTargets = targets.filter { it.mediaType == MediaType.IMAGE && AnalysisCachePlanner.needsMotion(it.mimeType, rows[it.id]) }
        var motionDone = 0
        for (batch in motionTargets.chunked(BATCH)) {
            val updated = batch.map { t ->
                currentCoroutineContext().ensureActive()
                row(rows, stamps.getValue(t.id)).withMotion(reader.motionScan(t.uri, originalAvailable))
            }
            save(rows, updated)
            motionDone += batch.size
            onProgress(AnalysisProgress(AnalysisProgress.Phase.MOTION, motionDone, motionTargets.size))
        }

        // --- Original-bytes rule ------------------------------------------------------------------------
        // Hashes are only read from original bytes. Items marked "withheld" are retried once that access exists.
        val retry = rows.values.filter { DuplicateEligibility.needsRetry(it.hashSource, originalAvailable) }
        if (retry.isNotEmpty()) {
            save(rows, retry.map { it.copy(partialHash = null, fullHash = null, hashFailed = false, hashSource = HashSource.NONE) })
        }

        // --- Partial hashes within size collisions ---------------------------------------------------
        val partialIds = DuplicateGrouper.needingPartial(hashEntries(targets, rows))
        var partialDone = 0
        for (batch in partialIds.chunked(BATCH)) {
            val updated = batch.map { id ->
                currentCoroutineContext().ensureActive()
                val read = if (DuplicateEligibility.mayRead(originalAvailable)) reader.partialHash(byId.getValue(id).uri) else HashRead.OriginalUnavailable
                row(rows, stamps.getValue(id)).withRead(read, full = false)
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
            val read = if (DuplicateEligibility.mayRead(originalAvailable)) {
                reader.fullHash(byId.getValue(id).uri) { context.ensureActive() }
            } else {
                HashRead.OriginalUnavailable
            }
            save(rows, listOf(row(rows, stamps.getValue(id)).withRead(read, full = true)))
            fullDone++
            onProgress(AnalysisProgress(AnalysisProgress.Phase.FULL_HASH, fullDone, fullIds.size))
        }

        AnalysisResult.Done(visualTargets.size, partialIds.size, fullIds.size, plan.dropIds.size)
    }

    /** Records a motion-photo check; the clip size is kept for unsupported ones too (shown as a count only). */
    private fun MediaAnalysisEntity.withMotion(scan: MotionScan?): MediaAnalysisEntity {
        val now = clock.millis()
        return when (scan) {
            null -> copy(motionState = MotionState.FAILED, motionVideoBytes = null, motionUnsupported = null, updatedAtMillis = now)
            MotionScan.NotMotion -> copy(motionState = MotionState.NONE, motionVideoBytes = null, motionUnsupported = null, updatedAtMillis = now)
            is MotionScan.Convertible ->
                copy(motionState = MotionState.CONVERTIBLE, motionVideoBytes = scan.layout.videoBytes, motionUnsupported = null, updatedAtMillis = now)
            is MotionScan.Unsupported ->
                copy(motionState = MotionState.UNSUPPORTED, motionVideoBytes = scan.videoBytes, motionUnsupported = scan.reason.name, updatedAtMillis = now)
        }
    }

    /** Applies a hash read: a hash of original bytes, a withheld original (hashes cleared), or a failure. */
    private fun MediaAnalysisEntity.withRead(read: HashRead, full: Boolean): MediaAnalysisEntity {
        val now = clock.millis()
        return when (read) {
            is HashRead.Hashed -> if (full) {
                copy(fullHash = read.hash, hashFailed = false, hashSource = HashSource.ORIGINAL, updatedAtMillis = now)
            } else {
                copy(partialHash = read.hash, hashFailed = false, hashSource = HashSource.ORIGINAL, updatedAtMillis = now)
            }
            HashRead.OriginalUnavailable ->
                copy(partialHash = null, fullHash = null, hashSource = DuplicateEligibility.sourceFor(read), updatedAtMillis = now)
            HashRead.Failed -> copy(hashFailed = true, updatedAtMillis = now)
        }
    }

    private fun row(rows: Map<Long, MediaAnalysisEntity>, stamp: ChangeStamp): MediaAnalysisEntity =
        rows[stamp.id] ?: AnalysisCachePlanner.freshRow(stamp, clock.millis())

    private suspend fun save(rows: MutableMap<Long, MediaAnalysisEntity>, updated: List<MediaAnalysisEntity>) {
        dao.upsertAnalysis(updated)
        updated.forEach { rows[it.mediaId] = it }
    }

    private fun hashEntries(targets: List<AnalysisTargetRow>, rows: Map<Long, MediaAnalysisEntity>) = targets.map { t ->
        val r = rows[t.id]
        HashEntry(t.id, t.sizeBytes, r?.partialHash, r?.fullHash, r?.hashFailed ?: false, r?.hashSource ?: HashSource.NONE)
    }

    private companion object {
        /** Items per database write; small enough that a stop loses little work. */
        const val BATCH = 24
        const val CHUNK = 500
    }
}
