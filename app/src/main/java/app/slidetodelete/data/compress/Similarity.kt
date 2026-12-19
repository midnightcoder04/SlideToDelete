package app.slidetodelete.data.compress

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * The "looks identical" gate: compares a re-encoded photo with the original it was made from. Pure Kotlin; callers
 * feed both images as ARGB rows, top to bottom, in strips (see [Accumulator]) so a 50 MP photo never needs a second
 * full-size copy in memory.
 *
 * Measures, all on 8-bit BT.601 YCbCr (the JPEG working space):
 * - SSIM on luminance at full resolution in 8x8 windows, averaged per [TILE]-pixel tile: the mean over the whole
 *   image and the worst tile, so damage in one small region is not averaged away;
 * - the same for chroma (the lower of Cb and Cr per window). Android's JPEG encoder always halves chroma resolution
 *   (4:2:0); camera JPEGs already are 4:2:0 so this costs them nothing, but sharp colour detail (coloured text and
 *   lines in screenshots or graphics saved as PNG) would bleed, and this check catches it;
 * - SSIM on luminance and on both chroma channels of a box-downscaled copy (long side about [REDUCED_LONG_SIDE]),
 *   which is roughly what a full-screen view shows and catches banding and colour bleeding;
 * - mean shifts of luminance and chroma, over the whole image and per tile. SSIM barely reacts to a uniform
 *   brightness or colour shift, so a colour cast cannot pass on structure alone.
 */
object Similarity {

    /**
     * All gate thresholds, in one place so they can be tuned after device tests. Chosen conservatively: an encode
     * that is visually lossless scores about 0.98-0.99+ mean SSIM at full resolution and 0.99+ downscaled, while
     * visible blur, blocking or noise removal pull textured tiles well below 0.9. Shifts are in 8-bit code values;
     * about 1-2 values of mean chroma is around the smallest colour difference people notice side by side. Chroma
     * SSIM stays near 1 for photos (little fine colour detail) and drops at sharp coloured edges.
     */
    data class Thresholds(
        /** Mean full-resolution luminance SSIM over all windows. */
        val meanLuma: Double = 0.97,
        /** Worst tile's full-resolution luminance SSIM. */
        val worstTileLuma: Double = 0.92,
        /** Mean full-resolution chroma SSIM (lower of Cb and Cr per window). */
        val meanChroma: Double = 0.97,
        /** Worst tile's full-resolution chroma SSIM. */
        val worstTileChroma: Double = 0.90,
        /** Luminance SSIM of the downscaled image. */
        val reducedLuma: Double = 0.985,
        /** Cb and Cr SSIM of the downscaled image. */
        val reducedChroma: Double = 0.98,
        /** Largest whole-image mean luminance shift. */
        val lumaShift: Double = 1.5,
        /** Largest whole-image mean Cb or Cr shift. */
        val chromaShift: Double = 1.5,
        /** Largest mean luminance shift in any tile. */
        val tileLumaShift: Double = 3.0,
        /** Largest mean Cb or Cr shift in any tile. */
        val tileChromaShift: Double = 3.0,
    )

    val DEFAULT = Thresholds()

    /** Tile edge in pixels for the per-tile checks. Strips passed to [Accumulator.addStrip] are multiples of it. */
    const val TILE = 128

    /** SSIM window edge in pixels. */
    const val WINDOW = 8

    /** Long side of the downscaled comparison. */
    const val REDUCED_LONG_SIDE = 1024

    /** Tiles smaller than this (in pixels, at the right and bottom edges) are left out of the worst-tile checks. */
    private const val MIN_TILE_PIXELS = TILE * TILE / 4

    private const val C1 = (0.01 * 255) * (0.01 * 255)
    private const val C2 = (0.03 * 255) * (0.03 * 255)

    /** What the comparison found. */
    data class Report(
        val meanLuma: Double,
        val worstTileLuma: Double,
        val meanChroma: Double,
        val worstTileChroma: Double,
        val reducedLuma: Double,
        val reducedCb: Double,
        val reducedCr: Double,
        val lumaShift: Double,
        val chromaShift: Double,
        val worstTileLumaShift: Double,
        val worstTileChromaShift: Double,
    ) {
        /** Names of the checks that failed; empty when the copy matches. */
        fun failures(t: Thresholds = DEFAULT): List<String> = buildList {
            if (meanLuma < t.meanLuma) add("meanLuma")
            if (worstTileLuma < t.worstTileLuma) add("worstTileLuma")
            if (meanChroma < t.meanChroma) add("meanChroma")
            if (worstTileChroma < t.worstTileChroma) add("worstTileChroma")
            if (reducedLuma < t.reducedLuma) add("reducedLuma")
            if (min(reducedCb, reducedCr) < t.reducedChroma) add("reducedChroma")
            if (lumaShift > t.lumaShift) add("lumaShift")
            if (chromaShift > t.chromaShift) add("chromaShift")
            if (worstTileLumaShift > t.tileLumaShift) add("tileLumaShift")
            if (worstTileChromaShift > t.tileChromaShift) add("tileChromaShift")
        }

        fun passes(t: Thresholds = DEFAULT): Boolean = failures(t).isEmpty()
    }

    /** Compares two whole images given as ARGB arrays of [width] x [height]. */
    fun compare(width: Int, height: Int, original: IntArray, candidate: IntArray): Report =
        Accumulator(width, height).apply { addStrip(original, candidate, height) }.finish()

    /**
     * Streams both images strip by strip. Each strip holds [rows] full rows starting where the previous one ended;
     * every strip but the last must be a multiple of [TILE] rows. Arrays may be larger than `width * rows`.
     */
    class Accumulator(private val width: Int, private val height: Int) {
        init {
            require(width > 0 && height > 0) { "empty image" }
        }

        private var nextRow = 0
        private val minTilePixels = min(MIN_TILE_PIXELS.toLong(), width.toLong() * height).toInt()

        // Full-resolution Y, Cb, Cr of the current band (at most TILE rows), reused.
        private val bandA = Array(3) { FloatArray(width * min(TILE, height)) }
        private val bandB = Array(3) { FloatArray(width * min(TILE, height)) }

        private val tileCols = (width + TILE - 1) / TILE
        private val tileSsim = DoubleArray(tileCols)
        private val tileChroma = DoubleArray(tileCols)
        private val tileWindows = IntArray(tileCols)
        private val tileDy = DoubleArray(tileCols)
        private val tileDcb = DoubleArray(tileCols)
        private val tileDcr = DoubleArray(tileCols)
        private val tilePixels = IntArray(tileCols)

        private var ssimSum = 0.0
        private var chromaSum = 0.0
        private var windows = 0L
        private var worstTile = Double.POSITIVE_INFINITY
        private var worstTileChroma = Double.POSITIVE_INFINITY
        private var worstTileLumaShift = 0.0
        private var worstTileChromaShift = 0.0
        private var sumDy = 0.0
        private var sumDcb = 0.0
        private var sumDcr = 0.0

        // Downscaled sums (box filter with an integer factor).
        private val factor = max(1, ceil(max(width, height).toDouble() / REDUCED_LONG_SIDE).toInt())
        private val rw = (width + factor - 1) / factor
        private val rh = (height + factor - 1) / factor
        private val redA = Array(3) { FloatArray(rw * rh) }
        private val redB = Array(3) { FloatArray(rw * rh) }

        fun addStrip(original: IntArray, candidate: IntArray, rows: Int) {
            require(rows > 0 && nextRow + rows <= height) { "strip outside the image" }
            require(nextRow + rows == height || rows % TILE == 0) { "strips must be multiples of $TILE rows" }
            require(original.size >= width * rows && candidate.size >= width * rows) { "strip too short" }
            var r = 0
            while (r < rows) {
                val band = min(TILE, rows - r)
                addBand(original, candidate, r, band)
                r += band
            }
        }

        /** One band of up to [TILE] rows starting at row [from] of the strip arrays. */
        private fun addBand(a: IntArray, b: IntArray, from: Int, rows: Int) {
            tileSsim.fill(0.0); tileChroma.fill(0.0); tileWindows.fill(0); tileDy.fill(0.0); tileDcb.fill(0.0); tileDcr.fill(0.0); tilePixels.fill(0)
            val top = nextRow
            for (y in 0 until rows) {
                val src = (from + y) * width
                val dst = y * width
                val ry = ((top + y) / factor) * rw
                for (x in 0 until width) {
                    val p = a[src + x]
                    val q = b[src + x]
                    val ar = (p shr 16 and 0xFF).toFloat(); val ag = (p shr 8 and 0xFF).toFloat(); val ab = (p and 0xFF).toFloat()
                    val br = (q shr 16 and 0xFF).toFloat(); val bg = (q shr 8 and 0xFF).toFloat(); val bb = (q and 0xFF).toFloat()
                    val ya = 0.299f * ar + 0.587f * ag + 0.114f * ab
                    val yb = 0.299f * br + 0.587f * bg + 0.114f * bb
                    val cba = 128f - 0.168736f * ar - 0.331264f * ag + 0.5f * ab
                    val cbb = 128f - 0.168736f * br - 0.331264f * bg + 0.5f * bb
                    val cra = 128f + 0.5f * ar - 0.418688f * ag - 0.081312f * ab
                    val crb = 128f + 0.5f * br - 0.418688f * bg - 0.081312f * bb
                    bandA[0][dst + x] = ya; bandA[1][dst + x] = cba; bandA[2][dst + x] = cra
                    bandB[0][dst + x] = yb; bandB[1][dst + x] = cbb; bandB[2][dst + x] = crb
                    val tc = x / TILE
                    tileDy[tc] += (yb - ya).toDouble()
                    tileDcb[tc] += (cbb - cba).toDouble()
                    tileDcr[tc] += (crb - cra).toDouble()
                    tilePixels[tc]++
                    val ri = ry + x / factor
                    redA[0][ri] += ya; redA[1][ri] += cba; redA[2][ri] += cra
                    redB[0][ri] += yb; redB[1][ri] += cbb; redB[2][ri] += crb
                }
            }
            // 8x8 windows (clipped at the edges), attributed to the tile they start in.
            var wy = 0
            while (wy < rows) {
                val wh = min(WINDOW, rows - wy)
                var wx = 0
                while (wx < width) {
                    val ww = min(WINDOW, width - wx)
                    val tc = wx / TILE
                    tileSsim[tc] += windowSsim(bandA[0], bandB[0], width, wx, wy, ww, wh)
                    tileChroma[tc] += min(
                        windowSsim(bandA[1], bandB[1], width, wx, wy, ww, wh),
                        windowSsim(bandA[2], bandB[2], width, wx, wy, ww, wh),
                    )
                    tileWindows[tc]++
                    wx += WINDOW
                }
                wy += WINDOW
            }
            for (tc in 0 until tileCols) {
                ssimSum += tileSsim[tc]
                chromaSum += tileChroma[tc]
                windows += tileWindows[tc]
                sumDy += tileDy[tc]; sumDcb += tileDcb[tc]; sumDcr += tileDcr[tc]
                val n = tilePixels[tc]
                if (n > 0 && n >= minTilePixels) {
                    worstTile = min(worstTile, tileSsim[tc] / tileWindows[tc])
                    worstTileChroma = min(worstTileChroma, tileChroma[tc] / tileWindows[tc])
                    worstTileLumaShift = max(worstTileLumaShift, abs(tileDy[tc] / n))
                    worstTileChromaShift = max(worstTileChromaShift, max(abs(tileDcb[tc] / n), abs(tileDcr[tc] / n)))
                }
            }
            nextRow += rows
        }

        fun finish(): Report {
            check(nextRow == height) { "only $nextRow of $height rows were added" }
            // Box filter: divide each cell by the number of pixels it collected.
            for (cy in 0 until rh) {
                val ch = min(factor, height - cy * factor)
                for (cx in 0 until rw) {
                    val n = (ch * min(factor, width - cx * factor)).toFloat()
                    val i = cy * rw + cx
                    for (c in 0 until 3) {
                        redA[c][i] /= n
                        redB[c][i] /= n
                    }
                }
            }
            val pixels = width.toDouble() * height
            val mean = ssimSum / windows
            val meanChroma = chromaSum / windows
            return Report(
                meanLuma = mean,
                worstTileLuma = if (worstTile.isInfinite()) mean else worstTile,
                meanChroma = meanChroma,
                worstTileChroma = if (worstTileChroma.isInfinite()) meanChroma else worstTileChroma,
                reducedLuma = meanSsim(redA[0], redB[0], rw, rh),
                reducedCb = meanSsim(redA[1], redB[1], rw, rh),
                reducedCr = meanSsim(redA[2], redB[2], rw, rh),
                lumaShift = abs(sumDy / pixels),
                chromaShift = max(abs(sumDcb / pixels), abs(sumDcr / pixels)),
                worstTileLumaShift = worstTileLumaShift,
                worstTileChromaShift = worstTileChromaShift,
            )
        }
    }

    /** Mean SSIM of two planes over 8x8 windows with a stride of half a window (overlapping), clipped at edges. */
    internal fun meanSsim(a: FloatArray, b: FloatArray, w: Int, h: Int): Double {
        val stride = WINDOW / 2
        var sum = 0.0
        var n = 0
        var y = 0
        while (true) {
            val wh = min(WINDOW, h - y)
            var x = 0
            while (true) {
                val ww = min(WINDOW, w - x)
                sum += windowSsim(a, b, w, x, y, ww, wh)
                n++
                if (x + WINDOW >= w) break
                x += stride
            }
            if (y + WINDOW >= h) break
            y += stride
        }
        return sum / n
    }

    /** SSIM of one window of [ww] x [wh] pixels at ([x0], [y0]) in planes of row length [stride]. */
    private fun windowSsim(a: FloatArray, b: FloatArray, stride: Int, x0: Int, y0: Int, ww: Int, wh: Int): Double {
        var sa = 0.0; var sb = 0.0; var saa = 0.0; var sbb = 0.0; var sab = 0.0
        for (y in y0 until y0 + wh) {
            val row = y * stride
            for (x in x0 until x0 + ww) {
                val va = a[row + x].toDouble()
                val vb = b[row + x].toDouble()
                sa += va; sb += vb; saa += va * va; sbb += vb * vb; sab += va * vb
            }
        }
        val n = (ww * wh).toDouble()
        val ma = sa / n
        val mb = sb / n
        val va = max(0.0, saa / n - ma * ma)
        val vb = max(0.0, sbb / n - mb * mb)
        val cov = sab / n - ma * mb
        return ((2 * ma * mb + C1) * (2 * cov + C2)) / ((ma * ma + mb * mb + C1) * (va + vb + C2))
    }
}
