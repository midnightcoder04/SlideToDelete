package app.slidetodelete.data.compress

import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.EncoderUtil
import app.slidetodelete.data.db.AnalysisDao
import app.slidetodelete.data.db.CompressDao
import app.slidetodelete.data.db.CompressJobEntity
import app.slidetodelete.data.db.toModel
import app.slidetodelete.data.delete.BatchOutcome
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.prefs.UserPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The compression queue and its candidates. Queuing never touches files; the worker processes items one at a time
 * ([CompressionWorker]); originals of finished items are trashed only from the UI through DeletionEngine, after
 * [originalsReadyForTrash] confirmed each copy still exists.
 */
@OptIn(UnstableApi::class)
@Singleton
class CompressionRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val dao: CompressDao,
    private val analysisDao: AnalysisDao,
    private val preferences: UserPreferencesRepository,
    private val scheduler: CompressionScheduler,
    private val clock: Clock,
) {
    private val resolver: ContentResolver get() = context.contentResolver

    /** Whether the device has an HEVC encoder (estimates assume H.264 otherwise). */
    val hevcAvailable: Boolean by lazy {
        runCatching { EncoderUtil.getSupportedEncoders(MimeTypes.VIDEO_H265).isNotEmpty() }.getOrDefault(false)
    }

    val settings: Flow<CompressionSettings> = preferences.compressionSettings
    val queueMode: Flow<QueueMode> = preferences.compressQueueMode

    fun observeJobs(): Flow<List<CompressJobEntity>> = dao.observeAll()

    fun observeBusyIds(): Flow<Set<Long>> = dao.observeBusyMediaIds().map { it.toSet() }

    /** [OutputNaming.copyKey]s of the compressed copies in the library: their originals are not offered again. */
    fun observeCopiedKeys(): Flow<Set<String>> =
        dao.observeCompressedCopies().map { rows -> rows.mapNotNullTo(HashSet()) { OutputNaming.copyKey(it.relativePath, it.displayName) } }

    fun observeCandidates(): Flow<List<MediaItem>> =
        dao.observeCandidates(PhotoMath.MIN_PHOTO_BYTES, CANDIDATE_LIMIT).map { rows -> rows.map { it.toModel() } }

    /** Stores [ids] as the hand-over selection and returns its key for `AppRoute.Compress`. */
    suspend fun writeSelection(ids: List<Long>): String {
        analysisDao.replaceSet(SELECTION_SET, ids)
        return SELECTION_SET
    }

    suspend fun selection(setKey: String): List<MediaItem> = dao.setMembers(setKey).map { it.toModel() }

    /**
     * Queues [items] with [settings] (preset per type, estimate from the index) and, with [start], starts the worker.
     * Items already queued, running, or compressed with their copy still present are not queued twice. [automatic]
     * marks auto-shrink jobs. Returns how many were added.
     */
    suspend fun enqueue(items: List<MediaItem>, settings: CompressionSettings, automatic: Boolean = false, start: Boolean = true): Int {
        val busy = dao.observeBusyMediaIds().first().toSet()
        val now = clock.millis()
        // Only photos and videos are ever compressed.
        val jobs = items.distinctBy { it.id }.filter { it.id !in busy && it.type != MediaType.AUDIO }.map { item ->
            val estimate = CandidateEstimator.estimate(item, settings, hevcAvailable)?.estimatedBytes ?: item.sizeBytes
            newJob(item, now).copy(
                preset = if (item.type == MediaType.VIDEO) settings.videoPreset.key else settings.photoPreset.key,
                maxDimension = settings.photoMaxDimension.key,
                estimatedBytes = estimate,
                automatic = automatic,
            )
        }
        if (jobs.isNotEmpty()) {
            dao.insert(jobs)
            if (start) scheduler.start()
        }
        return jobs.size
    }

    /**
     * Queues "motion photo to still" for [items] ([clipBytes]: each item's embedded clip, from the analysis, for the
     * estimate only; the pipeline reads the layout again from the file). Returns how many were added.
     */
    suspend fun enqueueStills(items: List<MediaItem>, clipBytes: Map<Long, Long>): Int {
        val busy = dao.observeBusyMediaIds().first().toSet()
        val now = clock.millis()
        val jobs = items.distinctBy { it.id }.filter { it.id !in busy && it.type == MediaType.IMAGE }.map { item ->
            newJob(item, now).copy(
                kind = JobKind.MOTION_STILL,
                preset = STILL_PRESET,
                estimatedBytes = (item.sizeBytes - (clipBytes[item.id] ?: 0L)).coerceAtLeast(0L),
            )
        }
        if (jobs.isNotEmpty()) {
            dao.insert(jobs)
            scheduler.start()
        }
        return jobs.size
    }

    /** Queues a trim of [item] to [selection]; the job id, or null when the item is already busy. */
    suspend fun enqueueTrim(item: MediaItem, selection: TrimSelection): Long? {
        if (item.type != MediaType.VIDEO) return null
        if (item.id in dao.observeBusyMediaIds().first()) return null
        val job = newJob(item, clock.millis()).copy(
            kind = JobKind.TRIM,
            preset = TRIM_PRESET,
            trimStartMillis = selection.startMillis,
            trimEndMillis = selection.endMillis,
            estimatedBytes = TrimMath.estimateBytes(item.sizeBytes, item.durationMillis ?: 0L, selection),
        )
        val id = dao.insert(listOf(job)).first()
        scheduler.start()
        return id
    }

    /**
     * The job the "Shrink" swipe queues for [item]: the default presets (photos "Looks identical", videos
     * [VideoPreset.DEFAULT]) whatever the Compress screen is set to, so a quick swipe never makes a visibly worse copy.
     * What happens to the original afterwards still follows the user's setting, like every other job. Null for audio.
     * The caller inserts it (inside the swipe's transaction) and starts the queue later with [resume].
     */
    fun swipeShrinkJob(item: MediaItem, now: Long): CompressJobEntity? {
        if (item.type == MediaType.AUDIO) return null
        val settings = SWIPE_SETTINGS
        val estimate = CandidateEstimator.estimate(item, settings, hevcAvailable)?.estimatedBytes ?: item.sizeBytes
        return newJob(item, now).copy(
            preset = if (item.type == MediaType.VIDEO) settings.videoPreset.key else settings.photoPreset.key,
            maxDimension = settings.photoMaxDimension.key,
            estimatedBytes = estimate,
        )
    }

    /** Starts the queue unless the user paused it on the Compress screen (as auto-shrink does). */
    suspend fun startUnlessPaused() {
        if (preferences.compressQueueMode.first() != QueueMode.PAUSED && dao.queuedCount() > 0) scheduler.start()
    }

    private fun newJob(item: MediaItem, now: Long) = CompressJobEntity(
        mediaId = item.id,
        mediaType = item.type,
        uri = item.uri,
        displayName = item.displayName,
        originalSizeBytes = item.sizeBytes,
        originalModifiedSeconds = item.dateModifiedSeconds,
        preset = "",
        maxDimension = PhotoMaxDimension.ORIGINAL.key,
        state = JobState.QUEUED,
        estimatedBytes = item.sizeBytes,
        createdAtMillis = now,
        updatedAtMillis = now,
    )

    /** The indexed photo or video [id], or null when it left the index. */
    suspend fun mediaItem(id: Long): MediaItem? = dao.media(listOf(id)).firstOrNull()?.toModel()?.takeIf { it.type != MediaType.AUDIO }

    fun observeJob(id: Long): Flow<CompressJobEntity?> = dao.observeAll().map { jobs -> jobs.firstOrNull { it.id == id } }

    /** The answer to a trim's question: [trash] moves the original to "waiting for the trash request", else it is kept. */
    suspend fun decide(jobId: Long, trash: Boolean) {
        val job = dao.get(jobId) ?: return
        if (job.state == JobState.DONE && job.originalState == OriginalState.AWAITING_DECISION) {
            dao.update(CompressQueue.decided(job, trash, clock.millis()))
        }
    }

    suspend fun pause() = scheduler.pause()

    suspend fun resume() = scheduler.start()

    /** Cancels everything queued and the item in progress (its partial output is removed; its original untouched). */
    suspend fun cancel() {
        preferences.setCompressQueueMode(QueueMode.CANCELLING)
        val now = clock.millis()
        dao.updateAll(dao.withState(JobState.QUEUED).map { CompressQueue.cancelQueued(it, now) })
        scheduler.stop()
    }

    suspend fun clearFinished() = dao.clearFinished()

    /**
     * Done items whose original waits for the trash request (and match [include]), after re-checking that each copy is
     * still in the library with the size that was verified. Items whose copy vanished are switched to "keep the
     * original" instead.
     */
    suspend fun originalsReadyForTrash(include: (CompressJobEntity) -> Boolean = { true }): List<CompressJobEntity> = withContext(Dispatchers.IO) {
        val now = clock.millis()
        dao.withState(JobState.DONE).filter { it.originalState == OriginalState.AWAITING_TRASH && include(it) }.mapNotNull { job ->
            if (copyIntact(job)) {
                job
            } else {
                dao.update(CompressQueue.outputMissing(job, now))
                null
            }
        }
    }

    /** Records which originals DeletionEngine confirmed gone. */
    suspend fun onOriginalsSettled(jobs: List<CompressJobEntity>, outcome: BatchOutcome) {
        val removed = outcome.removedIds.toSet()
        val now = clock.millis()
        dao.updateAll(jobs.filter { it.mediaId in removed }.map { CompressQueue.originalTrashed(it, now) })
    }

    private fun copyIntact(job: CompressJobEntity): Boolean {
        val uri = job.outputUri?.toUri() ?: return false
        val expected = job.outputSizeBytes ?: return false
        val args = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_EXCLUDE)
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE)
        }
        return try {
            resolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), args, null)?.use { c ->
                c.moveToFirst() && !c.isNull(0) && c.getLong(0) == expected
            } ?: false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    companion object {
        /** smart_set_member key for selections handed to the Compress screen. */
        const val SELECTION_SET = "compress:selection"
        const val CANDIDATE_LIMIT = 2_000

        /** `compress_job.preset` of jobs without a preset (stills, trims). */
        const val STILL_PRESET = "still"
        const val TRIM_PRESET = "trim"

        /** Presets of the "Shrink" swipe action: the defaults, see [swipeShrinkJob]. */
        val SWIPE_SETTINGS = CompressionSettings()
    }
}
