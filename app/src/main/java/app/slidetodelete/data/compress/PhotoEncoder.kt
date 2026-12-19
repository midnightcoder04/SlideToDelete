package app.slidetodelete.data.compress

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

/**
 * An original decoded once per item, upright (EXIF orientation applied to the pixels) and at the planned size. It
 * is encoded at each rung of the quality ladder and is the reference every result is compared with, so both sides
 * of the comparison come from the same decode. Recycle it with [release].
 */
class DecodedPhoto internal constructor(internal val bitmap: Bitmap) {
    val width: Int get() = bitmap.width
    val height: Int get() = bitmap.height

    fun release() {
        if (!bitmap.isRecycled) bitmap.recycle()
    }
}

sealed interface DecodeResult {
    data class Ok(val photo: DecodedPhoto) : DecodeResult
    data class Skipped(val reason: SkipReason) : DecodeResult
    data class Failed(val reason: FailReason) : DecodeResult
}

/**
 * Re-encodes a JPEG/PNG photo as a JPEG at the planned quality and size ([Bitmap.compress], which always writes 4:2:0
 * chroma), then copies its EXIF (dates, GPS, camera) from the original bytes. The decoder applies the EXIF
 * orientation to the pixels, so the copy is stored upright with orientation "normal": the orientation is applied
 * exactly once. Images with transparency are skipped; for "Looks identical" also gain-map (Ultra HDR) photos and
 * anything that is not 8-bit sRGB, since whether Bitmap.compress keeps a wide-gamut ICC profile differs between
 * Android versions and the comparison works in sRGB. Animated PNGs and motion photos are skipped before decoding.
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

    /** Decodes [original] upright at [plan]'s size and applies the skip rules that need pixels. */
    suspend fun decode(original: Uri, plan: PhotoPlan): DecodeResult = withContext(Dispatchers.IO) {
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
            return@withContext DecodeResult.Skipped(SkipReason.UNREADABLE)
        } catch (_: OutOfMemoryError) {
            return@withContext DecodeResult.Failed(FailReason.UNEXPECTED)
        } catch (_: RuntimeException) {
            return@withContext DecodeResult.Skipped(SkipReason.UNREADABLE)
        }
        val skip = try {
            currentCoroutineContext().ensureActive()
            when {
                plan.checkedAgainstOriginal && hasGainmap(bitmap) -> SkipReason.GAIN_MAP
                plan.checkedAgainstOriginal && !isPlainSrgb(bitmap) -> SkipReason.COLOR_PROFILE
                bitmap.hasAlpha() && hasTransparentPixels(bitmap) -> SkipReason.HAS_TRANSPARENCY
                else -> null
            }
        } catch (e: Throwable) {
            bitmap.recycle()
            throw e
        }
        if (skip != null) {
            bitmap.recycle()
            DecodeResult.Skipped(skip)
        } else {
            DecodeResult.Ok(DecodedPhoto(bitmap))
        }
    }

    /** Encodes [photo] into [outputPath] as a JPEG at [plan]'s quality, with the original's EXIF. */
    suspend fun encode(original: Uri, photo: DecodedPhoto, plan: PhotoPlan, outputPath: String): EncodeResult = withContext(Dispatchers.IO) {
        try {
            currentCoroutineContext().ensureActive()
            val ok = FileOutputStream(outputPath).use { photo.bitmap.compress(Bitmap.CompressFormat.JPEG, plan.quality, it) }
            if (!ok) return@withContext EncodeResult.Failed(FailReason.ENCODER_ERROR)
            currentCoroutineContext().ensureActive()
            copyExif(original, outputPath)
            EncodeResult.Ok(OutputExpectation(isVideo = false, displayWidth = photo.width, displayHeight = photo.height, mimeType = JPEG_MIME))
        } catch (_: IOException) {
            EncodeResult.Failed(FailReason.ENCODER_ERROR)
        } catch (_: OutOfMemoryError) {
            EncodeResult.Failed(FailReason.UNEXPECTED)
        }
    }

    /**
     * Compares the JPEG at [outputPath] with [photo] in strips: [photo] is the very bitmap that was encoded, and the
     * output is decoded region by region (sRGB, no orientation applied; the output is stored upright) so only one
     * strip of it is in memory at a time.
     */
    suspend fun compare(photo: DecodedPhoto, outputPath: String, onProgress: (Float) -> Unit): SimilarityVerdict = withContext(Dispatchers.IO) {
        val w = photo.width
        val h = photo.height
        val decoder = try {
            regionDecoder(outputPath)
        } catch (_: IOException) {
            null
        }
        try {
            if (decoder != null && (decoder.width != w || decoder.height != h)) return@withContext SimilarityVerdict.Unavailable
            val fallback = if (decoder == null) decodeWhole(outputPath) ?: return@withContext SimilarityVerdict.Unavailable else null
            try {
                if (fallback != null && (fallback.width != w || fallback.height != h)) return@withContext SimilarityVerdict.Unavailable
                val strip = min(STRIP_ROWS, h)
                val a = IntArray(w * strip)
                val b = IntArray(w * strip)
                val options = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
                }
                val acc = Similarity.Accumulator(w, h)
                var top = 0
                while (top < h) {
                    currentCoroutineContext().ensureActive()
                    val rows = min(strip, h - top)
                    photo.bitmap.getPixels(a, 0, w, 0, top, w, rows)
                    if (decoder != null) {
                        val region = decoder.decodeRegion(Rect(0, top, w, top + rows), options) ?: return@withContext SimilarityVerdict.Unavailable
                        try {
                            if (region.width != w || region.height != rows) return@withContext SimilarityVerdict.Unavailable
                            region.getPixels(b, 0, w, 0, 0, w, rows)
                        } finally {
                            region.recycle()
                        }
                    } else {
                        fallback!!.getPixels(b, 0, w, 0, top, w, rows)
                    }
                    acc.addStrip(a, b, rows)
                    top += rows
                    onProgress(COMPARE_START + (COMPARE_END - COMPARE_START) * top / h)
                }
                val report = acc.finish()
                if (report.passes()) SimilarityVerdict.Match(report) else SimilarityVerdict.Mismatch(report)
            } finally {
                fallback?.recycle()
            }
        } catch (_: OutOfMemoryError) {
            SimilarityVerdict.Unavailable
        } catch (_: IllegalArgumentException) {
            SimilarityVerdict.Unavailable
        } finally {
            decoder?.recycle()
        }
    }

    @Suppress("DEPRECATION")
    private fun regionDecoder(path: String): BitmapRegionDecoder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) BitmapRegionDecoder.newInstance(path) else BitmapRegionDecoder.newInstance(path, false)

    /** Whole-image decode of an output, for devices whose region decoder cannot read it. */
    private fun decodeWhole(path: String): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(path))) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    /** Copies EXIF from the original (read through its original-bytes URI, so GPS is intact). */
    private fun copyExif(original: Uri, outputPath: String) {
        val values = resolver.openInputStream(original)?.use { input -> ExifCopy.valuesToCopy(ExifInterface(input)::getAttribute) } ?: emptyMap()
        val out = ExifInterface(outputPath)
        values.forEach { (tag, value) -> out.setAttribute(tag, value) }
        out.setAttribute(ExifInterface.TAG_ORIENTATION, ExifCopy.ORIENTATION_NORMAL)
        out.saveAttributes()
    }

    private fun hasGainmap(bitmap: Bitmap): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && bitmap.hasGainmap()

    /** 8-bit sRGB: what the JPEG copy is known to keep on every Android version, and what the comparison works in. */
    private fun isPlainSrgb(bitmap: Bitmap): Boolean =
        bitmap.config == Bitmap.Config.ARGB_8888 && (bitmap.colorSpace?.let { it == ColorSpace.get(ColorSpace.Named.SRGB) } ?: true)

    private fun hasTransparentPixels(bitmap: Bitmap): Boolean {
        val row = IntArray(bitmap.width)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            if (row.any { (it ushr 24) != 0xFF }) return true
        }
        return false
    }

    companion object {
        const val JPEG_MIME = "image/jpeg"

        /** Output rows decoded at a time for the comparison (a multiple of [Similarity.TILE]). */
        const val STRIP_ROWS = 2 * Similarity.TILE

        /** Progress: decode and encode take the first part, the comparison the rest. */
        const val DECODED = 0.05f
        const val ENCODED = 0.35f
        const val COMPARE_START = ENCODED
        const val COMPARE_END = 0.95f
    }
}
