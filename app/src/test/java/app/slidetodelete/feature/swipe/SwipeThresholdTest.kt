package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.SwipeDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SwipeThresholdTest {

    private val w = 1000f
    private val h = 1600f
    private val fling = 1500f

    private fun decide(dx: Float, dy: Float, vx: Float = 0f, vy: Float = 0f) =
        SwipeThreshold.decide(dx, dy, vx, vy, w, h, fling)

    @Test fun distancePastThresholdCommits() {
        assertEquals(SwipeDecision.DELETE, decide(-360f, 40f))
        assertEquals(SwipeDecision.KEEP, decide(360f, -40f))
        assertEquals(SwipeDecision.LATER, decide(30f, -410f))
    }

    @Test fun shortDragSpringsBack() {
        assertNull(decide(-340f, 0f))
        assertNull(decide(340f, 0f))
        assertNull(decide(0f, -390f))
        assertNull(decide(0f, 0f))
    }

    @Test fun downIsUnused() {
        assertNull(decide(0f, 900f))
        assertNull(decide(10f, 300f, vy = 5000f))
    }

    @Test fun fastFlingCommitsShortDrag() {
        assertEquals(SwipeDecision.DELETE, decide(-120f, 0f, vx = -2000f))
        assertEquals(SwipeDecision.KEEP, decide(120f, 0f, vx = 2000f))
        assertEquals(SwipeDecision.LATER, decide(0f, -120f, vy = -2000f))
    }

    @Test fun flickBackTowardsCentreCancels() {
        assertNull(decide(-200f, 0f, vx = 3000f))
        assertNull(decide(200f, 0f, vx = -3000f))
        assertNull(decide(0f, -200f, vy = 3000f))
    }

    @Test fun slowReleaseDoesNotCommit() {
        assertNull(decide(-200f, 0f, vx = -1000f))
    }

    @Test fun tinyDragUsesVelocityDirection() {
        assertEquals(SwipeDecision.KEEP, decide(5f, 5f, vx = 2500f, vy = 100f))
        assertEquals(SwipeDecision.LATER, decide(-2f, -3f, vx = 100f, vy = -2500f))
    }

    @Test fun dominantAxisWins() {
        assertEquals(SwipeDecision.DELETE, decide(-500f, -450f))
        assertEquals(SwipeDecision.LATER, decide(-300f, -600f))
    }

    @Test fun indicatorProgressScalesWithDistance() {
        assertEquals(SwipeIndicator.None, SwipeThreshold.indicator(0f, 0f, w, h))
        val half = SwipeThreshold.indicator(-175f, 0f, w, h)
        assertEquals(SwipeDecision.DELETE, half.decision)
        assertEquals(0.5f, half.progress, 0.001f)
        assertEquals(1f, SwipeThreshold.indicator(800f, 0f, w, h).progress, 0f)
        assertEquals(SwipeDecision.LATER, SwipeThreshold.indicator(0f, -200f, w, h).decision)
        assertNull(SwipeThreshold.indicator(0f, 200f, w, h).decision)
    }

    @Test fun unmeasuredCardNeverCommits() {
        assertNull(SwipeThreshold.decide(-900f, 0f, -9000f, 0f, 0f, 0f, fling))
        assertEquals(SwipeIndicator.None, SwipeThreshold.indicator(-900f, 0f, 0f, 0f))
    }
}
