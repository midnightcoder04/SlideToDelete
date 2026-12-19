package app.slidetodelete.data.compress

import android.content.Context
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/** A probed source video, plus the metadata to carry over. */
data class VideoInfo(
    val source: VideoSource,
    val rotationDegrees: Int,
    /** MediaFormat colour transfer of the video track, when known. */
    val colorTransfer: Int?,
    val colorStandard: Int?,
    val colorRange: Int?,
    /** ISO 6709 location ("+37.42-122.08/"), from the original bytes. */
    val location: String?,
)

/** Read-only probes of media files and URIs: dimensions, duration, tracks, HDR, decodability. Never writes. */
@Singleton
class MediaProbe @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    /** Probes a source video; null when it cannot be read. */
    suspend fun video(uri: Uri, sizeBytes: Long): VideoInfo? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val width = retriever.int(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) ?: return@withContext null
            val height = retriever.int(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT) ?: return@withContext null
            val duration = retriever.long(MediaMetadataRetriever.METADATA_KEY_DURATION) ?: return@withContext null
            val frames = retriever.long(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
            val fps = retriever.float(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                ?: frames?.takeIf { duration > 0 }?.let { (it * 1000f / duration) }
            val tracks = trackFormats(uri)
            val video = tracks.firstOrNull { it.mime().startsWith("video/") }
            val audio = tracks.firstOrNull { it.mime().startsWith("audio/") }
            val transfer = video?.intOrNull(MediaFormat.KEY_COLOR_TRANSFER)
                ?: retriever.int(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)
            VideoInfo(
                source = VideoSource(
                    sizeBytes = sizeBytes,
                    width = width,
                    height = height,
                    durationMillis = duration,
                    frameRate = fps?.takeIf { it in 1f..240f },
                    videoBitrate = video?.intOrNull(MediaFormat.KEY_BIT_RATE),
                    hasAudio = audio != null || retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes",
                    audioBitrate = audio?.intOrNull(MediaFormat.KEY_BIT_RATE),
                    isHdr = isHdrTransfer(transfer),
                ),
                rotationDegrees = retriever.int(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) ?: 0,
                colorTransfer = transfer,
                colorStandard = video?.intOrNull(MediaFormat.KEY_COLOR_STANDARD)
                    ?: retriever.int(MediaMetadataRetriever.METADATA_KEY_COLOR_STANDARD),
                colorRange = video?.intOrNull(MediaFormat.KEY_COLOR_RANGE)
                    ?: retriever.int(MediaMetadataRetriever.METADATA_KEY_COLOR_RANGE),
                location = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION),
            )
        } catch (_: RuntimeException) {
            null
        } catch (_: IOException) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Probes a finished video output (a scratch file path or a content URI). */
    suspend fun videoOutput(path: String?, uri: Uri?, sizeBytes: Long): OutputProbe = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            if (path != null) retriever.setDataSource(path) else retriever.setDataSource(context, uri)
            val width = retriever.int(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val height = retriever.int(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val rotation = retriever.int(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) ?: 0
            val duration = retriever.long(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val displayed = if (width != null && height != null) OutputVerifier.displayed(width, height, rotation) else null
            // "Playable": a frame from the middle decodes.
            val frame = duration?.let { retriever.getFrameAtTime(it * 500L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }
            frame?.recycle()
            OutputProbe(
                sizeBytes = sizeBytes,
                decodable = frame != null,
                displayWidth = displayed?.first,
                displayHeight = displayed?.second,
                durationMillis = duration,
                hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes",
                hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes",
                isHdr = isHdrTransfer(retriever.int(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)),
            )
        } catch (_: RuntimeException) {
            OutputProbe(sizeBytes, decodable = false, displayWidth = null, displayHeight = null)
        } catch (_: IOException) {
            OutputProbe(sizeBytes, decodable = false, displayWidth = null, displayHeight = null)
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Displayed size of an image (EXIF orientation applied), or null. [open] gives a fresh stream each call. */
    suspend fun imageDisplaySize(open: () -> InputStream?): Pair<Int, Int>? = withContext(Dispatchers.IO) {
        try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open()?.use { BitmapFactory.decodeStream(it, null, options) }
            if (options.outWidth <= 0 || options.outHeight <= 0) return@withContext null
            val rotation = open()?.use { exifRotation(ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) } ?: 0
            OutputVerifier.displayed(options.outWidth, options.outHeight, rotation)
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /** Probes a finished photo: reads its format and displayed size, and decodes it (subsampled) to prove it is readable. */
    suspend fun imageOutput(open: () -> InputStream?, sizeBytes: Long): OutputProbe = withContext(Dispatchers.IO) {
        val size = imageDisplaySize(open)
        var mime: String? = null
        val decodable = try {
            val options = BitmapFactory.Options().apply { inSampleSize = 8 }
            val bitmap = open()?.use { BitmapFactory.decodeStream(it, null, options) }
            mime = options.outMimeType
            bitmap?.let { it.recycle(); true } ?: false
        } catch (_: IOException) {
            false
        } catch (_: RuntimeException) {
            false
        }
        OutputProbe(sizeBytes, decodable, size?.first, size?.second, mimeType = mime)
    }

    fun fileStream(path: String): () -> InputStream? = { FileInputStream(path) }

    private fun trackFormats(uri: Uri): List<MediaFormat> {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
        } catch (_: IOException) {
            emptyList()
        } catch (_: RuntimeException) {
            emptyList()
        } finally {
            extractor.release()
        }
    }

    private fun MediaFormat.mime(): String = getString(MediaFormat.KEY_MIME).orEmpty()

    private fun MediaFormat.intOrNull(key: String): Int? =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null

    private fun MediaMetadataRetriever.int(key: Int): Int? = extractMetadata(key)?.trim()?.toIntOrNull()
    private fun MediaMetadataRetriever.long(key: Int): Long? = extractMetadata(key)?.trim()?.toLongOrNull()
    private fun MediaMetadataRetriever.float(key: Int): Float? = extractMetadata(key)?.trim()?.toFloatOrNull()

    companion object {
        /** Degrees the EXIF orientation rotates by (transposed/transverse count as 90/270; mirroring keeps the size). */
        fun exifRotation(orientation: Int): Int = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
            ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
            else -> 0
        }

        /** MediaFormat.COLOR_TRANSFER_ST2084 (PQ) and COLOR_TRANSFER_HLG. */
        fun isHdrTransfer(transfer: Int?): Boolean = transfer == MediaFormat.COLOR_TRANSFER_ST2084 || transfer == MediaFormat.COLOR_TRANSFER_HLG
    }
}

/** ISO 6709 location strings as MediaMetadataRetriever reports them, e.g. "+37.4219-122.0840/" or "+37.42-122.08+12.5/". */
object Iso6709 {
    private val PATTERN = Regex("""^([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""")

    /** Latitude and longitude in degrees, or null when absent or out of range. */
    fun parse(value: String?): Pair<Float, Float>? {
        val match = value?.trim()?.let { PATTERN.find(it) } ?: return null
        val lat = match.groupValues[1].toFloatOrNull() ?: return null
        val lon = match.groupValues[2].toFloatOrNull() ?: return null
        if (lat !in -90f..90f || lon !in -180f..180f) return null
        if (lat == 0f && lon == 0f) return null // What redacted files report.
        return lat to lon
    }
}
