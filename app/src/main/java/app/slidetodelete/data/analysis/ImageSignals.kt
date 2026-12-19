package app.slidetodelete.data.analysis

import kotlin.math.max
import kotlin.math.roundToInt

/** A greyscale image, values 0..255, row-major. */
class GrayImage(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(width > 0 && height > 0 && pixels.size == width * height) { "bad image ${width}x$height/${pixels.size}" }
    }

    operator fun get(x: Int, y: Int): Int = pixels[y * width + x]
}

/** Visual signals for one photo. */
data class VisualSignals(
    /** Null when the image has too little structure for its hash to mean anything (all-black, plain sky). */
    val dhash: Long?,
    val sharpness: Double,
    val luminance: Double,
)

/**
 * Pure image measurements over greyscale pixel arrays. Callers decode a small bitmap (never full size) and pass
 * its ARGB pixels to [analyze]; everything is normalised to a fixed working size so scores from images of
 * different resolutions are comparable.
 */
object ImageSignals {
    /** Long edge of the working image for sharpness and luminance. */
    const val WORK_LONG_EDGE = 256

    /**
     * Below this mean absolute difference (grey levels) between horizontal neighbours on the 9x8 hash grid the
     * image has too little horizontal structure for a meaningful hash (flat images, vertical gradients).
     */
    const val MIN_HORIZONTAL_CONTRAST = 2.0

    /**
     * Hashes with fewer than this many set (or unset) bits come from images that simply get darker or lighter
     * across the frame; unrelated images of that kind all hash alike, so they are not used for similarity.
     */
    const val MIN_MIXED_BITS = 5

    fun analyze(argb: IntArray, width: Int, height: Int): VisualSignals = analyze(grayFromArgb(argb, width, height))

    fun analyze(gray: GrayImage): VisualSignals {
        val work = normalised(gray)
        return VisualSignals(dHash(gray), laplacianVariance(work), meanLuminance(work))
    }

    /** ITU-R BT.601 luma of packed ARGB pixels (the first width x height of [argb]). Alpha is ignored. */
    fun grayFromArgb(argb: IntArray, width: Int, height: Int): GrayImage {
        val out = IntArray(width * height)
        for (i in out.indices) {
            val p = argb[i]
            val r = (p shr 16) and 0xff
            val g = (p shr 8) and 0xff
            val b = p and 0xff
            out[i] = (299 * r + 587 * g + 114 * b + 500) / 1000
        }
        return GrayImage(width, height, out)
    }

    /** Scaled so the long edge is [WORK_LONG_EDGE]; smaller images are left as they are (never upscaled). */
    fun normalised(image: GrayImage, longEdge: Int = WORK_LONG_EDGE): GrayImage {
        val current = max(image.width, image.height)
        if (current <= longEdge) return image
        val w = max(1, (image.width.toLong() * longEdge / current).toInt())
        val h = max(1, (image.height.toLong() * longEdge / current).toInt())
        return resize(image, w, h)
    }

    /** Box-filter resize: every target pixel is the mean of the source pixels it covers. */
    fun resize(image: GrayImage, width: Int, height: Int): GrayImage {
        val out = IntArray(width * height)
        for (ty in 0 until height) {
            val y0 = (ty.toLong() * image.height / height).toInt()
            val y1 = max(y0 + 1, ((ty + 1).toLong() * image.height / height).toInt())
            for (tx in 0 until width) {
                val x0 = (tx.toLong() * image.width / width).toInt()
                val x1 = max(x0 + 1, ((tx + 1).toLong() * image.width / width).toInt())
                var sum = 0L
                for (y in y0 until y1) {
                    val row = y * image.width
                    for (x in x0 until x1) sum += image.pixels[row + x]
                }
                out[ty * width + tx] = (sum.toDouble() / ((y1 - y0) * (x1 - x0))).roundToInt()
            }
        }
        return GrayImage(width, height, out)
    }

    /**
     * 64-bit difference hash: shrink to 9x8 and set one bit per horizontally adjacent pair where the left pixel
     * is brighter. Null for degenerate images (see [MIN_HORIZONTAL_CONTRAST], [MIN_MIXED_BITS]), whose hashes
     * would make unrelated pictures look alike.
     */
    fun dHash(image: GrayImage): Long? {
        val small = resize(image, 9, 8)
        var contrast = 0.0
        for (y in 0 until 8) for (x in 0 until 8) contrast += kotlin.math.abs(small[x, y] - small[x + 1, y])
        if (contrast / 64 < MIN_HORIZONTAL_CONTRAST) return null
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                if (small[x, y] > small[x + 1, y]) hash = hash or (1L shl bit)
                bit++
            }
        }
        val ones = java.lang.Long.bitCount(hash)
        return if (ones < MIN_MIXED_BITS || ones > 64 - MIN_MIXED_BITS) null else hash
    }

    fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /** Variance of the 4-neighbour Laplacian over interior pixels; 0 for images under 3x3. */
    fun laplacianVariance(image: GrayImage): Double {
        if (image.width < 3 || image.height < 3) return 0.0
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until image.height - 1) {
            for (x in 1 until image.width - 1) {
                val l = (image[x - 1, y] + image[x + 1, y] + image[x, y - 1] + image[x, y + 1] - 4 * image[x, y]).toDouble()
                sum += l
                sumSq += l * l
                n++
            }
        }
        val mean = sum / n
        return (sumSq / n - mean * mean).coerceAtLeast(0.0)
    }

    fun meanLuminance(image: GrayImage): Double = image.pixels.average()
}
