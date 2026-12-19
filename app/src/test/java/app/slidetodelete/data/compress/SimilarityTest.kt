package app.slidetodelete.data.compress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt
import kotlin.random.Random

/** The "looks identical" gate on synthetic photos with damage of known strength. */
class SimilarityTest {

    private val w = 640
    private val h = 480

    /**
     * A deterministic photo-like image: value noise at several scales (strong at coarse scales, weak at fine ones,
     * like natural images), colour varying across the frame, a few hard edges, and a little sensor-like noise.
     */
    private fun photo(width: Int = w, height: Int = h, seed: Int = 7): IntArray {
        val rnd = Random(seed)
        val scales = listOf(96 to 70.0, 24 to 35.0, 6 to 18.0, 2 to 8.0)
        val grids = scales.map { (step, _) -> Array((height / step) + 2) { DoubleArray((width / step) + 2) { rnd.nextDouble(-1.0, 1.0) } } }
        val out = IntArray(width * height)
        for (y in 0 until height) for (x in 0 until width) {
            var v = 0.0
            scales.forEachIndexed { i, (step, amp) ->
                val gx = x.toDouble() / step; val gy = y.toDouble() / step
                val x0 = gx.toInt(); val y0 = gy.toInt(); val fx = gx - x0; val fy = gy - y0
                val g = grids[i]
                val top = g[y0][x0] * (1 - fx) + g[y0][x0 + 1] * fx
                val bottom = g[y0 + 1][x0] * (1 - fx) + g[y0 + 1][x0 + 1] * fx
                v += amp * (top * (1 - fy) + bottom * fy)
            }
            if ((x / 80 + y / 60) % 5 == 0) v += 40.0 // hard-edged blocks
            v += rnd.nextDouble(-2.0, 2.0)
            val base = 120 + v
            val r = base + 30.0 * x / width
            val g = base + 10.0 * y / height
            val b = base - 25.0 * x / width
            out[y * width + x] = argb(r, g, b)
        }
        return out
    }

    private fun argb(r: Double, g: Double, b: Double): Int =
        (0xFF shl 24) or (clamp(r) shl 16) or (clamp(g) shl 8) or clamp(b)

    private fun clamp(v: Double) = v.roundToInt().coerceIn(0, 255)
    private fun r(p: Int) = (p shr 16) and 0xFF
    private fun g(p: Int) = (p shr 8) and 0xFF
    private fun b(p: Int) = p and 0xFF

    private fun map(src: IntArray, f: (x: Int, y: Int, p: Int) -> Int) = IntArray(src.size) { f(it % w, it / w, src[it]) }

    private fun boxBlur(src: IntArray, radius: Int, region: IntRange? = null, rows: IntRange? = null) = map(src) { x, y, p ->
        if ((region != null && x !in region) || (rows != null && y !in rows)) return@map p
        var sr = 0; var sg = 0; var sb = 0; var n = 0
        for (dy in -radius..radius) for (dx in -radius..radius) {
            val xx = (x + dx).coerceIn(0, w - 1); val yy = (y + dy).coerceIn(0, h - 1)
            val q = src[yy * w + xx]; sr += r(q); sg += g(q); sb += b(q); n++
        }
        argb(sr.toDouble() / n, sg.toDouble() / n, sb.toDouble() / n)
    }

    /** Every [block] x [block] block replaced by its mean: what a very low-quality encode does. */
    private fun blocking(src: IntArray, block: Int, region: IntRange? = null, rows: IntRange? = null): IntArray {
        val out = src.copyOf()
        for (by in 0 until h step block) for (bx in 0 until w step block) {
            if ((region != null && bx !in region) || (rows != null && by !in rows)) continue
            var sr = 0; var sg = 0; var sb = 0; var n = 0
            for (y in by until minOf(by + block, h)) for (x in bx until minOf(bx + block, w)) {
                val q = src[y * w + x]; sr += r(q); sg += g(q); sb += b(q); n++
            }
            val m = argb(sr.toDouble() / n, sg.toDouble() / n, sb.toDouble() / n)
            for (y in by until minOf(by + block, h)) for (x in bx until minOf(bx + block, w)) out[y * w + x] = m
        }
        return out
    }

    private fun noise(src: IntArray, amplitude: Double, seed: Int = 3): IntArray {
        val rnd = Random(seed)
        return map(src) { _, _, p ->
            fun n() = rnd.nextDouble(-amplitude, amplitude)
            argb(r(p) + n(), g(p) + n(), b(p) + n())
        }
    }

    private fun report(original: IntArray, candidate: IntArray) = Similarity.compare(w, h, original, candidate)

    private val original = photo()

    @Test fun identicalScoresOne() {
        val rep = report(original, original.copyOf())
        assertEquals(1.0, rep.meanLuma, 1e-9)
        assertEquals(1.0, rep.worstTileLuma, 1e-9)
        assertEquals(1.0, rep.meanChroma, 1e-9)
        assertEquals(1.0, rep.worstTileChroma, 1e-9)
        assertEquals(1.0, rep.reducedLuma, 1e-9)
        assertEquals(1.0, rep.reducedCb, 1e-9)
        assertEquals(1.0, rep.reducedCr, 1e-9)
        assertEquals(0.0, rep.lumaShift, 1e-9)
        assertEquals(0.0, rep.worstTileChromaShift, 1e-9)
        assertTrue(rep.passes())
    }

    @Test fun mildHighQualityStyleChangesPass() {
        // +-1 code value of independent noise per channel: the rounding noise of a near-lossless encode.
        val rep = report(original, noise(original, 1.0))
        assertTrue("$rep", rep.passes())
        assertTrue(rep.meanLuma > 0.98)
    }

    @Test fun blurFails() {
        val rep = report(original, boxBlur(original, 1)) // 3x3 box blur
        assertFalse("$rep", rep.passes())
        assertTrue("meanLuma" in rep.failures())
    }

    @Test fun blockingFails() {
        val rep = report(original, blocking(original, 8))
        assertFalse("$rep", rep.passes())
        assertTrue("meanLuma" in rep.failures())
    }

    @Test fun visibleNoiseFails() {
        val rep = report(original, noise(original, 12.0))
        assertFalse("$rep", rep.passes())
    }

    @Test fun aColourCastFailsEvenWhenLuminanceIsUnchanged() {
        // R +6 and G -3.06 cancel in BT.601 luminance: structure and brightness are untouched, the colour is not.
        val cast = map(original) { _, _, p -> argb(r(p) + 6.0, g(p) - 3.06, b(p).toDouble()) }
        val rep = report(original, cast)
        assertTrue("$rep", rep.meanLuma > 0.99)
        assertTrue(rep.lumaShift < 0.5)
        assertFalse(rep.passes())
        assertTrue("chromaShift" in rep.failures())
    }

    @Test fun aBrightnessShiftFailsAlthoughSsimHardlyMoves() {
        val brighter = map(original) { _, _, p -> argb(r(p) + 4.0, g(p) + 4.0, b(p) + 4.0) }
        val rep = report(original, brighter)
        assertTrue("$rep", rep.meanLuma > 0.99)
        assertTrue("lumaShift" in rep.failures())
    }

    @Test fun damageInOneSmallRegionIsCaughtByTheWorstTile() {
        // 64x64 of heavy blocking in a 640x480 photo: about 1.3% of the pixels.
        val damaged = blocking(original, 8, region = 256 until 320, rows = 128 until 192)
        val rep = report(original, damaged)
        assertTrue("mean alone would pass: $rep", rep.meanLuma >= Similarity.DEFAULT.meanLuma)
        assertFalse(rep.passes())
        assertTrue("worstTileLuma" in rep.failures())
    }

    @Test fun aLocalColourCastIsCaughtByTheTileChromaCheck() {
        val cast = map(original) { x, y, p -> if (x in 0 until 128 && y in 0 until 128) argb(r(p) + 10.0, g(p) - 5.1, b(p).toDouble()) else p }
        val rep = report(original, cast)
        assertTrue("$rep", rep.chromaShift <= Similarity.DEFAULT.chromaShift)
        assertTrue("tileChromaShift" in rep.failures())
    }

    @Test fun stripsGiveTheSameResultAsOneWholeImage() {
        val candidate = noise(original, 3.0)
        val whole = report(original, candidate)
        val acc = Similarity.Accumulator(w, h)
        var top = 0
        while (top < h) {
            val rows = minOf(Similarity.TILE * 2, h - top)
            acc.addStrip(original.copyOfRange(top * w, (top + rows) * w), candidate.copyOfRange(top * w, (top + rows) * w), rows)
            top += rows
        }
        val streamed = acc.finish()
        assertEquals(whole.meanLuma, streamed.meanLuma, 1e-9)
        assertEquals(whole.worstTileLuma, streamed.worstTileLuma, 1e-9)
        assertEquals(whole.reducedCr, streamed.reducedCr, 1e-9)
        assertEquals(whole.lumaShift, streamed.lumaShift, 1e-9)
    }

    @Test fun stripsMustBeTileAlignedAndComplete() {
        val acc = Similarity.Accumulator(w, h)
        assertTrue(runCatching { acc.addStrip(original, original, 100) }.isFailure)
        acc.addStrip(original, original, Similarity.TILE)
        assertTrue(runCatching { acc.finish() }.isFailure)
    }

    @Test fun largeImagesAreDownscaledForTheReducedCheck() {
        // 2100 px wide: factor 3, so the reduced image is 700 px; tiny and odd sizes work too.
        val big = 2100 to 300
        val img = photo(big.first, big.second, seed = 11)
        val rep = Similarity.compare(big.first, big.second, img, img.copyOf())
        assertEquals(1.0, rep.reducedLuma, 1e-9)
        val tiny = photo(5, 3)
        assertTrue(Similarity.compare(5, 3, tiny, tiny.copyOf()).passes())
    }

    // --- Chroma subsampling (Android's JPEG encoder always writes 4:2:0) ------------------------------------------

    /** What a 4:2:0 encode does to colour: Cb and Cr averaged over 2x2 blocks, luminance kept. */
    private fun subsample420(src: IntArray): IntArray {
        val out = IntArray(src.size)
        for (by in 0 until h step 2) for (bx in 0 until w step 2) {
            var cb = 0.0; var cr = 0.0; var n = 0
            for (y in by until minOf(by + 2, h)) for (x in bx until minOf(bx + 2, w)) {
                val p = src[y * w + x]
                cb += 128 - 0.168736 * r(p) - 0.331264 * g(p) + 0.5 * b(p)
                cr += 128 + 0.5 * r(p) - 0.418688 * g(p) - 0.081312 * b(p)
                n++
            }
            cb /= n; cr /= n
            for (y in by until minOf(by + 2, h)) for (x in bx until minOf(bx + 2, w)) {
                val p = src[y * w + x]
                val yy = 0.299 * r(p) + 0.587 * g(p) + 0.114 * b(p)
                out[y * w + x] = argb(yy + 1.402 * (cr - 128), yy - 0.344136 * (cb - 128) - 0.714136 * (cr - 128), yy + 1.772 * (cb - 128))
            }
        }
        return out
    }

    @Test fun chromaSubsamplingOfAPhotoPasses() {
        val rep = report(original, subsample420(original))
        assertTrue("$rep", rep.passes())
    }

    @Test fun chromaSubsamplingOfSharpColourDetailFails() {
        // A graphic: white background with one-pixel red and blue lines, like coloured text in a screenshot.
        val graphic = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            when {
                y % 6 == 0 && x % 4 != 3 -> argb(220.0, 30.0, 30.0)
                x % 6 == 2 && y % 5 != 4 -> argb(30.0, 40.0, 210.0)
                else -> argb(250.0, 250.0, 250.0)
            }
        }
        val rep = report(graphic, subsample420(graphic))
        assertFalse("$rep", rep.passes())
        assertTrue(rep.failures().any { it == "meanChroma" || it == "worstTileChroma" })
    }
}
