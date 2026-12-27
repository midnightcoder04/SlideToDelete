package app.slidetodelete.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlideMathTest {
    @Test fun sharesOfWhatIsLeftAddUpToTheWholeWayEvenWhenTheEstimateChanges() {
        var left = 1_000f
        var done = 0f
        for (step in 1..20) {
            val now = step / 20f
            if (step == 8) left += 300f // rows turned out taller
            left -= left * GlideMath.share(done, now)
            done = now
        }
        assertEquals(0f, left, 0.01f)
        assertEquals(1f, GlideMath.share(1f, 1f))
    }

    @Test fun longerWaysTakeLongerUpToALimit() {
        assertTrue(GlideMath.millis(200f, 5_000f) < GlideMath.millis(-4_000f, 5_000f))
        assertEquals(GlideMath.millis(5_000f, 5_000f), GlideMath.millis(90_000f, 5_000f))
    }

    @Test fun itemsLeft() {
        assertEquals(6, GlideMath.itemsLeft(1_200f, 200f))
        assertEquals(0, GlideMath.itemsLeft(1_200f, 0f))
    }
}
