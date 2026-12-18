package app.slidetodelete.data.smart

import app.slidetodelete.data.analysis.ImageSignals
import app.slidetodelete.data.analysis.Synthetic
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Dark photos" should find accidental black shots, not dark-mode screenshots or memes (white text on black), which
 * mean luminance alone cannot tell apart.
 */
class DarkPhotosTest {

    private val w = 270
    private val h = 600

    /** Dark-mode chat screenshot: near-black background with rows of white "text" strokes (~4% coverage). */
    private fun darkModeScreenshot() = Synthetic.argb(w, h) { x, y ->
        val inLine = y % 40 in 12..14 && x in 20..(w - 40)
        val glyph = (x / 3) % 3 != 0
        if (inLine && glyph) 235 else 12
    }

    /** Pocket shot: black frame with a little sensor/JPEG noise. */
    private fun accidentalBlackShot() = Synthetic.argb(w, h) { x, y -> 6 + ((x * 7 + y * 13) % 5) - 2 }

    @Test fun meanLuminanceAloneFlagsDarkModeScreenshots() {
        val screenshot = ImageSignals.analyze(darkModeScreenshot(), w, h)
        // This is why the old rule (luminance only) listed them.
        assertTrue("luminance ${screenshot.luminance}", screenshot.luminance < Sensitivity.darkThreshold(Sensitivity.DEFAULT_DARK))
    }

    @Test fun textOnBlackHasTooMuchDetailToCountAsDark() {
        val screenshot = ImageSignals.analyze(darkModeScreenshot(), w, h)
        assertTrue("sharpness ${screenshot.sharpness}", screenshot.sharpness >= Sensitivity.darkMaxDetail(Sensitivity.DEFAULT_DARK))
    }

    @Test fun anAccidentalBlackShotIsStillDark() {
        val black = ImageSignals.analyze(accidentalBlackShot(), w, h)
        assertTrue("luminance ${black.luminance}", black.luminance < Sensitivity.darkThreshold(Sensitivity.DEFAULT_DARK))
        assertTrue("sharpness ${black.sharpness}", black.sharpness < Sensitivity.darkMaxDetail(Sensitivity.DEFAULT_DARK))
        assertTrue(Sensitivity.darkMaxDetail(1f) > Sensitivity.darkMaxDetail(0f))
    }
}
