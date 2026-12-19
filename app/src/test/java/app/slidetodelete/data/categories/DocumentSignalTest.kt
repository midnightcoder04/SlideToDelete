package app.slidetodelete.data.categories

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * The text detector on synthetic pictures: rendered pages of text (photographed at an angle on a textured table, a
 * whiteboard, a dark-mode screen) against natural-image stand-ins (noise, gradients, soft blobs, checkerboards,
 * stripes, a branch-like silhouette).
 */
class DocumentSignalTest {

    companion object {
        @JvmStatic @BeforeClass fun headless() {
            System.setProperty("java.awt.headless", "true")
        }

        private val WORDS = "total amount invoice receipt date item price tax card change thank you store number qty description".split(" ")

        /** A page of text on a textured table, rotated by [degrees]. */
        fun page(seed: Int, degrees: Double = 6.0, fontSize: Int = 26, ink: Color = Color(25, 25, 35), paper: Color = Color(240, 238, 232)): BufferedImage {
            val r = Random(seed)
            val img = BufferedImage(1200, 1400, BufferedImage.TYPE_INT_RGB)
            for (y in 0 until img.height) for (x in 0 until img.width) {
                val v = 110 + r.nextInt(-30, 30)
                img.setRGB(x, y, Color(v, (v * 0.8).toInt(), (v * 0.6).toInt()).rgb)
            }
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.transform = AffineTransform.getRotateInstance(Math.toRadians(degrees), 600.0, 700.0)
            g.color = paper
            g.fillRect(150, 80, 900, 1240)
            g.color = ink
            g.font = Font(Font.SANS_SERIF, Font.PLAIN, fontSize)
            var y = 140
            while (y < 1280) {
                var x = 190
                while (x < 960) {
                    val w = WORDS[r.nextInt(WORDS.size)]
                    g.drawString(w, x, y)
                    x += g.fontMetrics.stringWidth(w) + 14
                }
                y += (fontSize * 1.5).toInt()
            }
            g.dispose()
            return img
        }

        /** Light text filling a dark screen. */
        fun darkScreen(seed: Int): BufferedImage {
            val r = Random(seed)
            val img = BufferedImage(1000, 750, BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.color = Color(18, 18, 22)
            g.fillRect(0, 0, 1000, 750)
            g.color = Color(225, 225, 225)
            g.font = Font(Font.MONOSPACED, Font.PLAIN, 22)
            var y = 40
            while (y < 730) {
                g.drawString((0 until 6).joinToString(" ") { WORDS[r.nextInt(WORDS.size)] }, 30, y)
                y += 32
            }
            g.dispose()
            return img
        }

        fun argb(w: Int, h: Int, gray: (Int, Int) -> Int) = IntArray(w * h) { i ->
            val v = gray(i % w, i / w).coerceIn(0, 255)
            (0xff shl 24) or (v shl 16) or (v shl 8) or v
        }

        fun score(img: BufferedImage): DocumentEvidence =
            DocumentSignal.analyze(img.getRGB(0, 0, img.width, img.height, null, 0, img.width), img.width, img.height)

        fun score(argb: IntArray, w: Int = 800, h: Int = 600) = DocumentSignal.analyze(argb, w, h)
    }

    @Test fun pagesOfTextScoreHigh() {
        for (seed in 0 until 4) {
            for (angle in listOf(-10.0, 0.0, 8.0)) {
                val e = score(page(seed, angle))
                assertTrue("seed $seed angle $angle: $e", e.score >= 0.8f)
                assertFalse(e.inverted)
            }
        }
    }

    @Test fun largerPrintAndBlueMarkerStillCount() {
        assertTrue(score(page(5, fontSize = 34)).score >= 0.6f)
        // A whiteboard: blue marker on white.
        assertTrue(score(page(6, ink = Color(30, 50, 170), paper = Color(245, 247, 245))).score >= 0.6f)
    }

    @Test fun darkModeScreensAreReadInverted() {
        val e = score(darkScreen(1))
        assertTrue("$e", e.score >= 0.8f)
        assertTrue(e.inverted)
    }

    @Test fun naturalImageStandInsScoreZero() {
        val r = Random(3)
        val noise = IntArray(800 * 600) { val v = r.nextInt(256); (0xff shl 24) or (v shl 16) or (v shl 8) or v }
        assertEquals(0f, score(noise).score, 0f)
        assertEquals(0f, score(argb(800, 600) { x, _ -> x * 255 / 800 }).score, 0f) // gradient
        assertEquals(0f, score(argb(800, 600) { _, _ -> 128 }).score, 0f) // flat
        // Soft waves (sky, skin, out-of-focus backgrounds).
        assertEquals(0f, score(argb(800, 600) { x, y -> (128 + 100 * sin(2 * PI * x / 90.0) * sin(2 * PI * y / 70.0)).toInt() }).score, 0f)
    }

    @Test fun hardEdgesWithoutStrokesAreNotText() {
        // Checkerboard and wide stripes: bimodal, but each block holds one edge at most.
        assertEquals(0f, score(argb(800, 600) { x, y -> if ((x / 40 + y / 40) % 2 == 0) 230 else 25 }).score, 0f)
        assertEquals(0f, score(argb(800, 600) { x, _ -> if ((x / 30) % 2 == 0) 220 else 40 }).score, 0f)
    }

    @Test fun texturedSceneWithAFewThinLinesIsNotText() {
        // Foliage-like texture with dark branches across a bright band.
        val r = Random(9)
        val tex = argb(800, 600) { x, y ->
            if (y < 200) { if ((x + y / 3) % 57 < 2 || (x - y / 2) % 83 < 2) 40 else 225 } else 60 + r.nextInt(150)
        }
        assertTrue(score(tex).score < 0.2f)
    }

    @Test fun tinyImagesAreNotJudged() {
        assertEquals(DocumentEvidence.None, score(argb(20, 20) { _, _ -> 255 }, 20, 20))
    }

    @Test fun scoreIsTheWeakestFeature() {
        assertEquals(1f, DocumentSignal.score(0.3f, 0.1f, 1.5f), 0f)
        assertEquals(0f, DocumentSignal.score(0.05f, 0.1f, 1.5f), 0f) // too little ink
        assertEquals(0f, DocumentSignal.score(0.3f, 0.5f, 1.5f), 0f) // too much texture
        assertEquals(0f, DocumentSignal.score(0.3f, 0.1f, 0.8f), 0f) // single edges, not strokes
        assertEquals(0.5f, DocumentSignal.score(0.16f, 0.1f, 1.5f), 1e-5f)
    }
}
