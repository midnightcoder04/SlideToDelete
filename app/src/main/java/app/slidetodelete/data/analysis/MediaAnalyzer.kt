package app.slidetodelete.data.analysis

import android.os.Process
import androidx.sqlite.db.SimpleSQLiteQuery
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.categories.CategoryAnalyzer
import app.slidetodelete.data.categories.CategoryRegistry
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
    enum class Phase { PREPARING, VISUAL, MOTION, PARTIAL_HASH, FULL_HASH, CATEGORIES }
}

/** A run the user asked for at [sinceMillis]; [everything] redoes all results, otherwise only files that could not be read. */
data class AnalyseAgain(val sinceMillis: Long, val everything: Boolean)

sealed interface AnalysisResult {
    data class Done(val visual: Int, val partialHashes: Int, val fullHashes: Int, val pruned: Int, val categorised: Int = 0) : AnalysisResult
    data object NoAccess : AnalysisResult
}

/**
 * Computes and caches per-item signals (see [MediaAnalysisEntity]). Resumable by construction: every batch is
 * written before the next starts and finished work is never redone while the change stamp holds, so a stopped
 * run picks up where it left off. Read-only towards user files.
 *
 * Order: prune and invalidate the cache, partial hashes for size collisions, full hashes for partial collisions (few
 * files, so duplicates are known long before a large library is through), visual signals for photos (newest first, so
 * recent shots show up first), motion-photo checks of JPEG/HEIC photos, then photo categories. Categories decode every
 * photo a second time, which is cheap next to classifying it: done in one go, similar, blurry and dark photos would take
 * several times as long to show up.
 */
@Singleton
class MediaAnalyzer @Inject constructor(
    private val dao: AnalysisDao,
    private val reader: MediaContentReader,
    private val access: AccessRepository,
    private val clock: Clock,
    private val categories: CategoryAnalyzer,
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

    /** [again]: the user asked to analyse again. Otherwise files that could not be read get another try once a day. */
    suspend fun run(again: AnalyseAgain? = null, onProgress: (AnalysisProgress) -> Unit = {}): AnalysisResult = withContext(dispatcher) {
        if (!access.hasMediaAccess()) return@withContext AnalysisResult.NoAccess
        try {
            dao.resetAnalysis(again?.sinceMillis ?: (clock.millis() - RETRY_MILLIS), everything = again?.everything == true)
            analyse(onProgress)
        } finally {
            categories.finishRun(reader.takeDecodeNanos())
        }
    }

    private suspend fun analyse(onProgress: (AnalysisProgress) -> Unit): AnalysisResult {
        onProgress(AnalysisProgress(AnalysisProgress.Phase.PREPARING, 0, 0))

        val q = SmartQueries.analysisTargets()
        val targets = dao.analysisTargets(SimpleSQLiteQuery(q.sql, q.args.toTypedArray()))
        val stamps = targets.associate { it.id to ChangeStamp(it.id, it.sizeBytes, it.dateModifiedSeconds) }
        val plan = AnalysisCachePlanner.plan(stamps.values, dao.allAnalysis())
        plan.dropIds.chunked(CHUNK).forEach { dao.deleteAnalysis(it) }
        val rows = HashMap(plan.valid)
        val byId = targets.associateBy { it.id }

        // Loads the model on this background thread; without it categories are skipped (and stay unclassified).
        val categoriesOn = categories.isAvailable
        val categoryVersion = CategoryRegistry.version
        fun wantsCategory(t: AnalysisTargetRow) =
            categoriesOn && AnalysisCachePlanner.needsCategory(t.isPhoto, rows[t.id], categoryVersion)

        val originalAvailable = access.hasOriginalMediaAccess()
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

        // --- Visual signals ----------------------------------------------------------------------------
        val visualTargets = targets.filter { AnalysisCachePlanner.needsVisual(it.isPhoto, rows[it.id]) }
        var visualDone = 0
        for (batch in visualTargets.chunked(BATCH)) {
            val updated = batch.map { t ->
                currentCoroutineContext().ensureActive()
                val signals = reader.inspect(t.uri, visual = true, categories = null)?.visual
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

        // --- Photo categories ------------------------------------------------------------------------
        val categoryTargets = targets.filter(::wantsCategory)
        var categoryDone = 0
        for (batch in categoryTargets.chunked(BATCH)) {
            val updated = batch.map { t ->
                currentCoroutineContext().ensureActive()
                val result = reader.inspect(t.uri, visual = false, categories = categories)
                AnalysisCachePlanner.withCategory(row(rows, stamps.getValue(t.id)), result?.category, categoryVersion, clock.millis())
            }
            save(rows, updated)
            categoryDone += batch.size
            onProgress(AnalysisProgress(AnalysisProgress.Phase.CATEGORIES, categoryDone, categoryTargets.size))
        }

        return AnalysisResult.Done(visualTargets.size, partialIds.size, fullIds.size, plan.dropIds.size, categoryDone)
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
        const val RETRY_MILLIS = 24 * 60 * 60 * 1000L
    }
}
