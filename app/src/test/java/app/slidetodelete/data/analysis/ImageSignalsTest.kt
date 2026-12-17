package app.slidetodelete.data.analysis

import app.slidetodelete.data.db.MediaAnalysisEntity
import app.slidetodelete.data.db.VisualState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Synthetic images for the visual-signal tests, as ARGB pixel arrays. */
object Synthetic {
    fun argb(width: Int, height: Int, gray: (x: Int, y: Int) -> Int) = IntArray(width * height) { i ->
        val g = gray(i % width, i / width).coerceIn(0, 255)
        (0xff shl 24) or (g shl 16) or (g shl 8) or g
    }

    fun flat(value: Int, w: Int = 200, h: Int = 150) = argb(w, h) { _, _ -> value }

    fun checkerboard(cell: Int, w: Int = 200, h: Int = 150) = argb(w, h) { x, y -> if ((x / cell + y / cell) % 2 == 0) 230 else 25 }

    fun horizontalGradient(w: Int = 200, h: Int = 150) = argb(w, h) { x, _ -> x * 255 / w }

    fun verticalGradient(w: Int = 200, h: Int = 150) = argb(w, h) { _, y -> y * 255 / h }

    fun verticalStripes(w: Int = 200, h: Int = 150) = argb(w, h) { x, _ -> if ((x / 20) % 2 == 0) 220 else 40 }

    fun radial(w: Int = 200, h: Int = 150) =
        argb(w, h) { x, y -> 255 - minOf(255, (kotlin.math.hypot((x - w / 2).toDouble(), (y - h / 2).toDouble()) * 2.5).toInt()) }

    /** Five visually unrelated pictures (pairwise dHash distance around 30). */
    fun distinct() = listOf(checkerboard(25), waves(), waves(phase = PI), verticalStripes(), radial())

    fun waves(w: Int = 200, h: Int = 150, phase: Double = 0.0) =
        argb(w, h) { x, y -> (128 + 100 * sin(2 * PI * x / 50.0 + phase) * sin(2 * PI * y / 70.0)).toInt() }

    /** A blurred copy of [pixels] (box blur of the given radius), for sharpness comparisons. */
    fun blurred(pixels: IntArray, w: Int, h: Int, radius: Int): IntArray {
        val gray = IntArray(w * h) { pixels[it] and 0xff }
        return argb(w, h) { x, y ->
            var sum = 0
            var n = 0
            for (dy in -radius..radius) for (dx in -radius..radius) {
                val xx = (x + dx).coerceIn(0, w - 1)
                val yy = (y + dy).coerceIn(0, h - 1)
                sum += gray[yy * w + xx]
                n++
            }
            sum / n
        }
    }

    fun noisy(pixels: IntArray, w: Int, h: Int, amplitude: Int, seed: Int): IntArray {
        val r = Random(seed)
        return argb(w, h) { x, y -> (pixels[y * w + x] and 0xff) + r.nextInt(-amplitude, amplitude + 1) }
    }
}

class ImageSignalsTest {

    private fun gray(argb: IntArray, w: Int = 200, h: Int = 150) = ImageSignals.grayFromArgb(argb, w, h)

    @Test fun lumaUsesBt601Weights() {
        val img = ImageSignals.grayFromArgb(intArrayOf(0xffff0000.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt(), -1), 4, 1)
        assertEquals(listOf(76, 150, 29, 255), img.pixels.toList())
    }

    @Test fun luminanceOfFlatImages() {
        assertEquals(0.0, ImageSignals.analyze(Synthetic.flat(0), 200, 150).luminance, 0.01)
        assertEquals(128.0, ImageSignals.analyze(Synthetic.flat(128), 200, 150).luminance, 0.01)
        assertEquals(127.5, ImageSignals.analyze(Synthetic.checkerboard(10), 200, 150).luminance, 1.0)
    }

    @Test fun flatImagesHaveNoHashAndNoSharpness() {
        val black = ImageSignals.analyze(Synthetic.flat(0), 200, 150)
        assertNull(black.dhash)
        assertEquals(0.0, black.sharpness, 1e-9)
        assertNull(ImageSignals.analyze(Synthetic.flat(200), 200, 150).dhash)
    }

    @Test fun blurLowersSharpness() {
        val sharp = Synthetic.checkerboard(6)
        val soft = Synthetic.blurred(sharp, 200, 150, 2)
        val softer = Synthetic.blurred(sharp, 200, 150, 5)
        val s0 = ImageSignals.analyze(sharp, 200, 150).sharpness
        val s1 = ImageSignals.analyze(soft, 200, 150).sharpness
        val s2 = ImageSignals.analyze(softer, 200, 150).sharpness
        assertTrue("sharp $s0 > soft $s1", s0 > s1 * 2)
        assertTrue("soft $s1 > softer $s2", s1 > s2)
    }

    @Test fun sharpnessIsComparableAcrossResolutions() {
        // The same scene at 2x resolution normalises to the same working size, so scores stay close.
        val small = Synthetic.argb(256, 192) { x, y -> if ((x / 16 + y / 16) % 2 == 0) 220 else 30 }
        val large = Synthetic.argb(512, 384) { x, y -> if ((x / 32 + y / 32) % 2 == 0) 220 else 30 }
        val a = ImageSignals.analyze(small, 256, 192).sharpness
        val b = ImageSignals.analyze(large, 512, 384).sharpness
        assertTrue("$a vs $b", b in a * 0.5..a * 2.0)
    }

    @Test fun dHashIsStableUnderNoiseAndScaling() {
        val base = Synthetic.waves()
        val h0 = ImageSignals.dHash(gray(base))!!
        val noisy = ImageSignals.dHash(gray(Synthetic.noisy(base, 200, 150, 6, seed = 1)))!!
        // Low-contrast cells flip a few bits; well inside the burst limit and far from unrelated images (>30).
        assertTrue(ImageSignals.hamming(h0, noisy) <= 6)
        val big = Synthetic.argb(400, 300) { x, y -> (128 + 100 * sin(2 * PI * (x / 2) / 50.0) * sin(2 * PI * (y / 2) / 70.0)).toInt() }
        assertTrue(ImageSignals.hamming(h0, ImageSignals.dHash(ImageSignals.grayFromArgb(big, 400, 300))!!) <= 4)
    }

    @Test fun degenerateImagesHaveNoHash() {
        // Gradients hash to all-zero bits (any image darkening to the right would match), vertical structure
        // gives no horizontal differences at all.
        assertNull(ImageSignals.dHash(gray(Synthetic.horizontalGradient())))
        assertNull(ImageSignals.dHash(gray(Synthetic.verticalGradient())))
        assertNull(ImageSignals.dHash(gray(Synthetic.flat(90))))
    }

    @Test fun differentImagesHaveDistantHashes() {
        val hashes = Synthetic.distinct().map { ImageSignals.dHash(gray(it)) }
        hashes.forEach { assertNotNull(it) }
        for (i in hashes.indices) for (j in i + 1 until hashes.size) {
            assertTrue("pair $i,$j too close", ImageSignals.hamming(hashes[i]!!, hashes[j]!!) > 12)
        }
    }

    @Test fun resizeAveragesBoxes() {
        val img = GrayImage(4, 2, intArrayOf(0, 10, 20, 30, 40, 50, 60, 70))
        assertEquals(listOf(25, 45), ImageSignals.resize(img, 2, 1).pixels.toList())
        assertEquals(img.pixels.toList(), ImageSignals.normalised(img).pixels.toList())
    }
}

class AnalysisCachePlannerTest {

    private fun row(id: Long, size: Long, modified: Long, visual: Int = VisualState.DONE) =
        MediaAnalysisEntity(id, size, modified, partialHash = "p$id", visualState = visual, updatedAtMillis = 1)

    @Test fun rowsAreReusedOnlyWhileTheChangeStampHolds() {
        val media = listOf(ChangeStamp(1, 100, 10), ChangeStamp(2, 200, 20), ChangeStamp(3, 300, 30))
        val cached = listOf(
            row(1, 100, 10), // unchanged
            row(2, 201, 20), // size changed
            row(3, 300, 31), // edited in place
            row(4, 400, 40), // removed from the index
        )
        val plan = AnalysisCachePlanner.plan(media, cached)
        assertEquals(listOf(2L, 3L, 4L), plan.dropIds)
        assertEquals(setOf(1L), plan.valid.keys)
    }

    @Test fun visualSignalsAreComputedOncePerStamp() {
        assertTrue(AnalysisCachePlanner.needsVisual(isPhoto = true, row = null))
        assertTrue(AnalysisCachePlanner.needsVisual(true, row(1, 1, 1, VisualState.PENDING)))
        assertFalse(AnalysisCachePlanner.needsVisual(true, row(1, 1, 1, VisualState.DONE)))
        assertFalse(AnalysisCachePlanner.needsVisual(true, row(1, 1, 1, VisualState.FAILED)))
        assertFalse(AnalysisCachePlanner.needsVisual(isPhoto = false, row = null))
    }

    @Test fun freshRowCarriesTheStampAndNoSignals() {
        val r = AnalysisCachePlanner.freshRow(ChangeStamp(5, 50, 7), nowMillis = 99)
        assertEquals(MediaAnalysisEntity(5, 50, 7, updatedAtMillis = 99), r)
        assertNull(r.fullHash)
        assertEquals(VisualState.PENDING, r.visualState)
    }
}
