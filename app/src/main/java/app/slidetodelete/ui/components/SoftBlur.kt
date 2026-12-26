package app.slidetodelete.ui.components

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import coil3.size.Size
import coil3.transform.Transformation
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Shrinks a picture to [SIDE] pixels, blurs it and darkens it by [dim] (0..1) once, while it loads. Enlarged to fill a card it looks like a live blur
 * of the full picture, but costs no more to draw than any other image: a live blur is computed again for every frame.
 */
class SoftBlur(private val dim: Float) : Transformation() {
    override val cacheKey = "soft-blur-$SIDE-$RADIUS-$dim"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val factor = SIDE.toFloat() / max(input.width, input.height)
        val width = (input.width * factor).roundToInt().coerceAtLeast(1)
        val height = (input.height * factor).roundToInt().coerceAtLeast(1)
        val pixels = IntArray(width * height)
        input.scale(width, height).getPixels(pixels, 0, width, 0, 0, width, height)
        val blurred = darken(blur(pixels, width, height, RADIUS, PASSES), dim)
        return createBitmap(width, height).apply { setPixels(blurred, 0, width, 0, 0, width, height) }
    }

    companion object {
        private const val SIDE = 96
        private const val RADIUS = 3
        private const val PASSES = 3

        /** Mixes [dim] of black into every pixel. */
        internal fun darken(pixels: IntArray, dim: Float): IntArray {
            val keep = 1f - dim
            fun channel(p: Int, shift: Int) = ((p shr shift and 0xFF) * keep).roundToInt() shl shift
            return IntArray(pixels.size) { i -> (0xFF shl 24) or channel(pixels[i], 16) or channel(pixels[i], 8) or channel(pixels[i], 0) }
        }

        /** Repeated box blur, close to a Gaussian after three [passes]. Edge pixels repeat outwards. The result is opaque. */
        internal fun blur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int): IntArray {
            var from = pixels.copyOf()
            var to = IntArray(pixels.size)
            repeat(passes) {
                blurLines(from, to, lines = height, length = width, lineStep = width, step = 1, radius)
                from = to.also { to = from }
                blurLines(from, to, lines = width, length = height, lineStep = 1, step = width, radius)
                from = to.also { to = from }
            }
            return from
        }

        private fun blurLines(from: IntArray, to: IntArray, lines: Int, length: Int, lineStep: Int, step: Int, radius: Int) {
            val window = 2 * radius + 1
            for (line in 0 until lines) {
                val start = line * lineStep
                for (i in 0 until length) {
                    var r = 0
                    var g = 0
                    var b = 0
                    for (k in -radius..radius) {
                        val p = from[start + (i + k).coerceIn(0, length - 1) * step]
                        r += p shr 16 and 0xFF
                        g += p shr 8 and 0xFF
                        b += p and 0xFF
                    }
                    to[start + i * step] = (0xFF shl 24) or (r / window shl 16) or (g / window shl 8) or (b / window)
                }
            }
        }
    }
}
