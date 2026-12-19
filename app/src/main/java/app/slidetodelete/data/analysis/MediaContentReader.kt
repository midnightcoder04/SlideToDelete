package app.slidetodelete.data.analysis

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.provider.MediaStore
import android.util.Size
import androidx.core.graphics.scale
import androidx.core.net.toUri
import app.slidetodelete.data.compress.ChannelBytes
import app.slidetodelete.data.compress.MotionPhoto
import app.slidetodelete.data.compress.MotionScan
import app.slidetodelete.data.categories.CategoryAnalyzer
import app.slidetodelete.data.categories.CategoryDecision
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

/** What [MediaContentReader.inspect] computed from one decode. */
data class Inspection(val visual: VisualSignals?, val category: CategoryDecision?)

/**
 * Read-only access to media content for the analyzer: hashing streams and small decoded bitmaps. Never writes.
 * Bitmaps are always decoded at most [SAMPLE_LONG_EDGE] on the long edge, one at a time, and recycled at once.
 */
@Singleton
class MediaContentReader @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val resolver: ContentResolver get() = context.contentResolver

    /** Pixel buffer reused across [inspect] calls (the analyzer decodes one photo at a time on one thread). */
    private var argbBuffer = IntArray(0)

    /** Nanoseconds spent decoding in [inspect] since the last [takeDecodeNanos]. */
    private var decodeNanos = 0L

    /**
     * Decodes the image at [uri] once and computes what is asked for: visual signals when [visual], its category when
     * [categories] is given. Null if it cannot be decoded; [Inspection.category] is null if classifying failed.
     */
    @Synchronized
    fun inspect(uri: String, visual: Boolean, categories: CategoryAnalyzer?): Inspection? {
        val start = System.nanoTime()
        val bitmap = decodeSmall(uri)
        decodeNanos += System.nanoTime() - start
        bitmap ?: return null
        return try {
            val w = bitmap.width
            val h = bitmap.height
            if (argbBuffer.size < w * h) argbBuffer = IntArray(w * h)
            bitmap.getPixels(argbBuffer, 0, w, 0, 0, w, h)
            val gray = ImageSignals.grayFromArgb(argbBuffer, w, h)
            Inspection(
                visual = if (visual) ImageSignals.analyze(gray) else null,
                category = categories?.decide(bitmap, gray),
            )
        } finally {
            bitmap.recycle()
        }
    }

    /** Decode time accumulated by [inspect], reset to zero. */
    @Synchronized
    fun takeDecodeNanos(): Long = decodeNanos.also { decodeNanos = 0 }

    /**
     * Hashes read the original bytes (`MediaStore.setRequireOriginal`), never the location-redacted view Android
     * serves without ACCESS_MEDIA_LOCATION. If the original is refused the item is reported as
     * [HashRead.OriginalUnavailable] rather than hashed from redacted bytes.
     */
    fun partialHash(uri: String): HashRead = hashOriginal(uri) { ContentHasher.partialHash(it) }

    fun fullHash(uri: String, checkCancelled: () -> Unit): HashRead =
        hashOriginal(uri) { ContentHasher.fullHash(it, checkCancelled) }

    private fun hashOriginal(uri: String, hash: (ByteSource) -> String): HashRead {
        val original = try {
            MediaStore.setRequireOriginal(uri.toUri())
        } catch (_: IllegalArgumentException) {
            return HashRead.Failed // Not a MediaStore item.
        }
        return try {
            withSource(original, hash)?.let { HashRead.Hashed(it) } ?: HashRead.Failed
        } catch (_: UnsupportedOperationException) {
            // MediaProvider refuses requireOriginal without ACCESS_MEDIA_LOCATION.
            HashRead.OriginalUnavailable
        } catch (_: SecurityException) {
            HashRead.OriginalUnavailable
        }
    }

    /**
     * Prefers MediaStore's cached thumbnail (cheap, already downscaled); falls back to a sampled decode of the
     * original. Either way the result is at most [SAMPLE_LONG_EDGE] pixels on its long edge, in software memory.
     */
    private fun decodeSmall(uri: String): Bitmap? {
        val parsed = uri.toUri()
        val thumbnail = try {
            resolver.loadThumbnail(parsed, Size(SAMPLE_LONG_EDGE, SAMPLE_LONG_EDGE), null)
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        val bitmap = thumbnail ?: try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, parsed)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
                val long = max(info.size.width, info.size.height)
                if (long > SAMPLE_LONG_EDGE) {
                    val scale = SAMPLE_LONG_EDGE.toDouble() / long
                    decoder.setTargetSize(
                        max(1, (info.size.width * scale).toInt()),
                        max(1, (info.size.height * scale).toInt()),
                    )
                }
            }
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        } ?: return null
        return normalise(bitmap)
    }

    /** A software ARGB_8888 bitmap (getPixels needs one) no more than twice [SAMPLE_LONG_EDGE] on its long edge. */
    private fun normalise(bitmap: Bitmap): Bitmap? {
        var current = bitmap
        if (current.config != Bitmap.Config.ARGB_8888) {
            val copy = current.copy(Bitmap.Config.ARGB_8888, false)
            current.recycle()
            current = copy ?: return null
        }
        val long = max(current.width, current.height)
        if (long > SAMPLE_LONG_EDGE * 2) {
            val scale = SAMPLE_LONG_EDGE.toDouble() / long
            val scaled = current.scale(max(1, (current.width * scale).toInt()), max(1, (current.height * scale).toInt()))
            if (scaled !== current) current.recycle()
            current = scaled
        }
        return current
    }

    /**
     * Checks a photo for an embedded motion-photo clip. Reads the original bytes when allowed (location redaction could
     * otherwise blank parts of the XMP), else the normal view, whose byte layout is the same. Only the segment headers,
     * the XMP and the end of the file are read, plus the scan data of photos that are motion photos. Null when the file
     * cannot be read.
     */
    fun motionScan(uri: String, original: Boolean): MotionScan? {
        val parsed = uri.toUri()
        val target = if (original) {
            try {
                MediaStore.setRequireOriginal(parsed)
            } catch (_: IllegalArgumentException) {
                parsed
            }
        } else {
            parsed
        }
        return try {
            resolver.openFileDescriptor(target, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { stream -> MotionPhoto.scan(ChannelBytes(stream.channel)) }
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /** Opens [uri] read-only. IO failures give null; SecurityException and UnsupportedOperationException propagate. */
    private fun <T> withSource(uri: android.net.Uri, block: (ByteSource) -> T): T? = try {
        resolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { stream ->
                val channel = stream.channel
                val source = object : ByteSource {
                    override val size: Long = channel.size()
                    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int =
                        channel.read(ByteBuffer.wrap(buffer, offset, length), position)
                }
                block(source)
            }
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val SAMPLE_LONG_EDGE = 512
    }
}
