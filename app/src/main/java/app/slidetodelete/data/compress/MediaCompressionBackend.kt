package app.slidetodelete.data.compress

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.core.net.toUri
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.db.CompressJobEntity
import app.slidetodelete.data.delete.CompressionCleanup
import app.slidetodelete.data.media.MediaType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The Android side of [CompressionPipeline]: MediaStore reads of the original (always through
 * `MediaStore.setRequireOriginal`, so location metadata is intact), Transformer / ImageDecoder encodes into the
 * app's cache, and new pending MediaStore items for outputs. Nothing here writes to, moves or deletes an original;
 * partial outputs are removed through [CompressionCleanup] in `data/delete`.
 */
@Singleton
class MediaCompressionBackend @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val access: AccessRepository,
    private val probe: MediaProbe,
    private val videos: VideoEncoder,
    private val photos: PhotoEncoder,
    private val cleanup: CompressionCleanup,
) : CompressionBackend {

    private val resolver: ContentResolver get() = context.contentResolver

    /** Probed metadata of the current item, kept between [prepare] and [encode]. */
    private var currentVideo: VideoInfo? = null

    /** The decoded original of the current photo, kept between ladder rungs and their comparisons. */
    private var currentPhoto: DecodedPhoto? = null

    override suspend fun source(job: CompressJobEntity): SourceInfo? = withContext(Dispatchers.IO) {
        val uri = job.uri.toUri()
        val args = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_EXCLUDE)
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE)
        }
        try {
            resolver.query(uri, SOURCE_PROJECTION, args, null)?.use { c ->
                if (!c.moveToFirst()) return@use null
                fun str(col: String) = c.getColumnIndexOrThrow(col).let { if (c.isNull(it)) null else c.getString(it) }
                fun long(col: String) = c.getColumnIndexOrThrow(col).let { if (c.isNull(it)) null else c.getLong(it) }
                SourceInfo(
                    uri = uri.toString(),
                    displayName = str(MediaStore.MediaColumns.DISPLAY_NAME) ?: job.displayName,
                    relativePath = str(MediaStore.MediaColumns.RELATIVE_PATH),
                    mimeType = str(MediaStore.MediaColumns.MIME_TYPE),
                    sizeBytes = long(MediaStore.MediaColumns.SIZE) ?: 0L,
                    modifiedSeconds = long(MediaStore.MediaColumns.DATE_MODIFIED) ?: 0L,
                    dateTakenMillis = long(MediaStore.MediaColumns.DATE_TAKEN),
                    isVideo = job.mediaType == MediaType.VIDEO,
                    volumeName = str(MediaStore.MediaColumns.VOLUME_NAME),
                )
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override fun hasOriginalAccess(): Boolean = access.hasOriginalMediaAccess()

    override suspend fun prepare(job: CompressJobEntity, source: SourceInfo): Plan<PreparedPlan> {
        val original = originalUri(source) ?: return Plan.Skip(SkipReason.NEEDS_LOCATION_ACCESS)
        val relativePath = OutputNaming.relativePath(source.relativePath, source.isVideo)
            ?: return Plan.Skip(SkipReason.FOLDER_NOT_WRITABLE)
        return if (source.isVideo) prepareVideo(job, source, original, relativePath) else preparePhoto(job, source, original, relativePath)
    }

    private suspend fun prepareVideo(job: CompressJobEntity, source: SourceInfo, original: Uri, relativePath: String): Plan<PreparedPlan> {
        val info = probe.video(original, source.sizeBytes) ?: return Plan.Skip(SkipReason.UNREADABLE)
        currentVideo = info
        return when (val p = VideoMath.plan(info.source, VideoPreset.fromKey(job.preset), videos.capabilities(info))) {
            is Plan.Skip -> p
            is Plan.Go -> {
                val (w, h) = OutputVerifier.displayed(p.plan.target.width, p.plan.target.height, info.rotationDegrees)
                Plan.Go(
                    PreparedPlan(
                        video = p.plan,
                        expectation = OutputExpectation(
                            isVideo = true,
                            displayWidth = w,
                            displayHeight = h,
                            durationMillis = info.source.durationMillis,
                            hasAudio = info.source.hasAudio,
                            hdr = p.plan.hdr,
                        ),
                        extension = "mp4",
                        mimeType = "video/mp4",
                        relativePath = relativePath,
                        displayName = OutputNaming.displayName(source.displayName, "mp4"),
                    ),
                )
            }
        }
    }

    private suspend fun preparePhoto(job: CompressJobEntity, source: SourceInfo, original: Uri, relativePath: String): Plan<PreparedPlan> {
        val preset = PhotoPreset.fromKey(job.preset)
        val head = photos.head(original) ?: return Plan.Skip(SkipReason.UNREADABLE)
        if (PhotoRules.isAnimatedPng(head)) return Plan.Skip(SkipReason.ANIMATED)
        if (PhotoRules.isMotionPhoto(head)) return Plan.Skip(SkipReason.MOTION_PHOTO)
        if (preset.checkedAgainstOriginal && PhotoRules.hasGainMap(head)) return Plan.Skip(SkipReason.GAIN_MAP)
        val (w, h) = probe.imageDisplaySize { resolver.openInputStream(original) } ?: return Plan.Skip(SkipReason.UNREADABLE)
        // The quality the JPEG was saved at makes the estimate honest: one already at or below the first rung is
        // skipped here, before anything is encoded.
        val photoSource = PhotoSource(source.sizeBytes, w, h, source.mimeType, JpegQuality.estimate(head))
        return when (val p = PhotoMath.plan(photoSource, preset, PhotoMaxDimension.fromKey(job.maxDimension))) {
            is Plan.Skip -> p
            is Plan.Go -> Plan.Go(
                PreparedPlan(
                    photo = p.plan,
                    expectation = OutputExpectation(
                        isVideo = false,
                        displayWidth = p.plan.target.width,
                        displayHeight = p.plan.target.height,
                        mimeType = PhotoEncoder.JPEG_MIME,
                    ),
                    extension = "jpg",
                    mimeType = PhotoEncoder.JPEG_MIME,
                    relativePath = relativePath,
                    displayName = OutputNaming.displayName(source.displayName, "jpg"),
                ),
            )
        }
    }

    override fun createScratch(job: CompressJobEntity, plan: PreparedPlan): ScratchRef =
        ScratchRef(File(cleanup.scratchDir, "job-${job.id}.${plan.extension}").absolutePath)

    override suspend fun encode(source: SourceInfo, plan: PreparedPlan, scratch: ScratchRef, onProgress: (Float) -> Unit): EncodeResult {
        val original = originalUri(source) ?: return EncodeResult.Skipped(SkipReason.NEEDS_LOCATION_ACCESS)
        plan.video?.let { video ->
            val info = currentVideo
            val metadata = VideoMetadata(
                creationTimeMillis = source.dateTakenMillis ?: source.modifiedSeconds.takeIf { it > 0 }?.times(1000),
                location = Iso6709.parse(info?.location),
            )
            return videos.encode(original, video, metadata, plan.expectation, scratch.path, onProgress)
        }
        plan.photo?.let { photo ->
            val decoded = currentPhoto ?: when (val d = photos.decode(original, photo)) {
                is DecodeResult.Skipped -> return EncodeResult.Skipped(d.reason)
                is DecodeResult.Failed -> return EncodeResult.Failed(d.reason)
                is DecodeResult.Ok -> d.photo.also { currentPhoto = it }
            }
            onProgress(PhotoEncoder.DECODED)
            val result = photos.encode(original, decoded, photo, scratch.path)
            // Without a comparison to come, the decoded original is not needed any more.
            if (!photo.checkedAgainstOriginal || result !is EncodeResult.Ok) releasePhoto()
            onProgress(PhotoEncoder.ENCODED)
            return result
        }
        return EncodeResult.Failed(FailReason.UNEXPECTED)
    }

    override suspend fun compareWithOriginal(source: SourceInfo, plan: PreparedPlan, scratch: ScratchRef, onProgress: (Float) -> Unit): SimilarityVerdict {
        val decoded = currentPhoto ?: return SimilarityVerdict.Unavailable
        val verdict = photos.compare(decoded, scratch.path, onProgress)
        // A match ends the ladder: the reference is no longer needed while the copy is saved.
        if (verdict is SimilarityVerdict.Match) releasePhoto()
        return verdict
    }

    private fun releasePhoto() {
        currentPhoto?.release()
        currentPhoto = null
    }

    override suspend fun probeScratch(scratch: ScratchRef, plan: PreparedPlan): OutputProbe {
        val size = File(scratch.path).length()
        return if (plan.video != null) {
            probe.videoOutput(scratch.path, null, size)
        } else {
            probe.imageOutput(probe.fileStream(scratch.path), size)
        }
    }

    override suspend fun createOutput(source: SourceInfo, plan: PreparedPlan): OutputRef? = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, plan.displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, plan.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, plan.relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            source.dateTakenMillis?.let { put(MediaStore.MediaColumns.DATE_TAKEN, it) }
        }
        try {
            resolver.insert(collection(source.isVideo, source.volumeName), values)?.let { OutputRef(it.toString()) }
        } catch (_: IllegalArgumentException) {
            null // MediaStore refuses this folder for this media type.
        } catch (_: IllegalStateException) {
            null
        }
    }

    override suspend fun writeOutput(output: OutputRef, scratch: ScratchRef) = withContext(Dispatchers.IO) {
        val out = resolver.openOutputStream(output.uri.toUri(), "wt") ?: throw IOException("no output stream")
        out.use { sink ->
            FileInputStream(scratch.path).use { input ->
                val buffer = ByteArray(COPY_BUFFER)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    sink.write(buffer, 0, n)
                }
            }
        }
    }

    override suspend fun probeOutput(output: OutputRef, plan: PreparedPlan): OutputProbe {
        val uri = output.uri.toUri()
        val size = withContext(Dispatchers.IO) {
            try {
                resolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L
            } catch (_: IOException) {
                0L
            }
        }
        return if (plan.video != null) {
            probe.videoOutput(null, uri, size)
        } else {
            probe.imageOutput({ resolver.openInputStream(uri) }, size)
        }
    }

    override suspend fun publishOutput(output: OutputRef, source: SourceInfo) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
            // Keeps the copy at the original's place in date-sorted galleries.
            put(MediaStore.MediaColumns.DATE_TAKEN, source.dateTakenMillis ?: (source.modifiedSeconds * 1000))
        }
        if (resolver.update(output.uri.toUri(), values, null, null) <= 0) throw IOException("publish failed")
    }

    override suspend fun discardOutput(output: OutputRef) {
        cleanup.discardPendingOutput(output.uri)
    }

    override fun deleteScratch(scratch: ScratchRef) {
        cleanup.deleteScratch(File(scratch.path))
        currentVideo = null
        releasePhoto()
    }

    /** The original-bytes URI, or null when the platform refuses it (no ACCESS_MEDIA_LOCATION). */
    private fun originalUri(source: SourceInfo): Uri? = try {
        if (access.hasOriginalMediaAccess()) MediaStore.setRequireOriginal(source.uri.toUri()) else null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun collection(video: Boolean, volumeName: String?): Uri {
        val volume = volumeName?.takeIf { it in MediaStore.getExternalVolumeNames(context) } ?: MediaStore.VOLUME_EXTERNAL_PRIMARY
        return if (video) MediaStore.Video.Media.getContentUri(volume) else MediaStore.Images.Media.getContentUri(volume)
    }

    private companion object {
        const val COPY_BUFFER = 256 * 1024
        val SOURCE_PROJECTION = arrayOf(
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.VOLUME_NAME,
        )
    }
}
