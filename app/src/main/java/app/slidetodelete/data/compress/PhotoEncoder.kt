package app.slidetodelete.data.compress

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

/**
 * Re-encodes a JPEG/PNG photo as a JPEG at the planned quality and size, then copies its EXIF (dates, GPS, camera)
 * from the original bytes. The decoder applies the EXIF orientation to the pixels, so the copy is stored upright
 * with orientation "normal". Animated PNGs, motion photos and PNGs with transparency are skipped.
 */
@Singleton
class PhotoEncoder @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val resolver: ContentResolver get() = context.contentResolver

    /** First bytes of [uri], for [PhotoRules]. */
    suspend fun head(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        try {
            resolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(PhotoRules.HEAD_BYTES)
                var read = 0
                while (read < buffer.size) {
                    val n = input.read(buffer, read, buffer.size - read)
                    if (n < 0) break
                    read += n
                }
                buffer.copyOf(read)
            }
        } catch (_: IOException) {
            null
        }
    }

    suspend fun encode(original: Uri, plan: PhotoPlan, outputPath: String): EncodeResult = withContext(Dispatchers.IO) {
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, original)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val long = max(w, h)
                val cap = max(plan.target.width, plan.target.height)
                if (long > cap) {
                    val scale = cap.toDouble() / long
                    decoder.setTargetSize(max(1, (w * scale).toInt()), max(1, (h * scale).toInt()))
                }
            }
        } catch (_: IOException) {
            return@withContext EncodeResult.Skipped(SkipReason.UNREADABLE)
        } catch (_: OutOfMemoryError) {
            return@withContext EncodeResult.Failed(FailReason.UNEXPECTED)
        } catch (_: RuntimeException) {
            return@withContext EncodeResult.Skipped(SkipReason.UNREADABLE)
        }
        try {
            currentCoroutineContext().ensureActive()
            if (bitmap.hasAlpha() && hasTransparentPixels(bitmap)) return@withContext EncodeResult.Skipped(SkipReason.HAS_TRANSPARENCY)
            val ok = FileOutputStream(outputPath).use { bitmap.compress(Bitmap.CompressFormat.JPEG, plan.quality, it) }
            if (!ok) return@withContext EncodeResult.Failed(FailReason.ENCODER_ERROR)
            currentCoroutineContext().ensureActive()
            copyExif(original, outputPath)
            EncodeResult.Ok(
                OutputExpectation(isVideo = false, displayWidth = bitmap.width, displayHeight = bitmap.height),
            )
        } catch (_: IOException) {
            EncodeResult.Failed(FailReason.ENCODER_ERROR)
        } finally {
            bitmap.recycle()
        }
    }

    /** Copies EXIF from the original (read through its original-bytes URI, so GPS is intact). */
    private fun copyExif(original: Uri, outputPath: String) {
        val values = resolver.openInputStream(original)?.use { input ->
            val exif = ExifInterface(input)
            ExifCopy.valuesToCopy(exif::getAttribute)
        } ?: emptyMap()
        val out = ExifInterface(outputPath)
        values.forEach { (tag, value) -> out.setAttribute(tag, value) }
        out.setAttribute(ExifInterface.TAG_ORIENTATION, ExifCopy.ORIENTATION_NORMAL)
        out.saveAttributes()
    }

    private fun hasTransparentPixels(bitmap: Bitmap): Boolean {
        val row = IntArray(bitmap.width)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            if (row.any { (it ushr 24) != 0xFF }) return true
        }
        return false
    }
}
