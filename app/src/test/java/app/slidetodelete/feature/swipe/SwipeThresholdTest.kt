package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.SwipeDirection
import app.slidetodelete.data.swipe.SwipeDirection.DOWN
import app.slidetodelete.data.swipe.SwipeDirection.LEFT
import app.slidetodelete.data.swipe.SwipeDirection.RIGHT
import app.slidetodelete.data.swipe.SwipeDirection.UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SwipeThresholdTest {

    private val w = 1000f
    private val h = 1600f
    private val fling = 1500f

    private fun decide(dx: Float, dy: Float, vx: Float = 0f, vy: Float = 0f, active: Set<SwipeDirection> = SwipeThreshold.ALL) =
        SwipeThreshold.decide(dx, dy, vx, vy, w, h, fling, active)

    @Test fun distancePastThresholdCommits() {
        assertEquals(LEFT, decide(-360f, 40f))
        assertEquals(RIGHT, decide(360f, -40f))
        assertEquals(UP, decide(30f, -410f))
        assertEquals(DOWN, decide(30f, 410f))
    }

    @Test fun shortDragSpringsBack() {
        assertNull(decide(-340f, 0f))
        assertNull(decide(340f, 0f))
        assertNull(decide(0f, -390f))
        assertNull(decide(0f, 390f))
        assertNull(decide(0f, 0f))
    }

    @Test fun directionWithoutActionNeverCommits() {
        val noDown = setOf(LEFT, RIGHT, UP)
        assertNull(decide(0f, 900f, active = noDown))
        assertNull(decide(10f, 300f, vy = 5000f, active = noDown))
        assertEquals(SwipeIndicator.None, SwipeThreshold.indicator(0f, 900f, w, h, noDown))
        assertEquals(UP, decide(0f, -900f, active = noDown))
    }

    @Test fun fastFlingCommitsShortDrag() {
        assertEquals(LEFT, decide(-120f, 0f, vx = -2000f))
        assertEquals(RIGHT, decide(120f, 0f, vx = 2000f))
        assertEquals(UP, decide(0f, -120f, vy = -2000f))
        assertEquals(DOWN, decide(0f, 120f, vy = 2000f))
    }

    @Test fun flickBackTowardsCentreCancels() {
        assertNull(decide(-200f, 0f, vx = 3000f))
        assertNull(decide(200f, 0f, vx = -3000f))
        assertNull(decide(0f, -200f, vy = 3000f))
        assertNull(decide(0f, 200f, vy = -3000f))
    }

    @Test fun slowReleaseDoesNotCommit() {
        assertNull(decide(-200f, 0f, vx = -1000f))
    }

    @Test fun tinyDragUsesVelocityDirection() {
        assertEquals(RIGHT, decide(5f, 5f, vx = 2500f, vy = 100f))
        assertEquals(UP, decide(-2f, -3f, vx = 100f, vy = -2500f))
        assertEquals(DOWN, decide(-2f, 3f, vx = 100f, vy = 2500f))
    }

    @Test fun dominantAxisWins() {
        assertEquals(LEFT, decide(-500f, -450f))
        assertEquals(UP, decide(-300f, -600f))
        assertEquals(DOWN, decide(300f, 600f))
    }

    @Test fun indicatorProgressScalesWithDistance() {
        assertEquals(SwipeIndicator.None, SwipeThreshold.indicator(0f, 0f, w, h))
        val half = SwipeThreshold.indicator(-175f, 0f, w, h)
        assertEquals(LEFT, half.direction)
        assertEquals(0.5f, half.progress, 0.001f)
        assertEquals(1f, SwipeThreshold.indicator(800f, 0f, w, h).progress, 0f)
        assertEquals(UP, SwipeThreshold.indicator(0f, -200f, w, h).direction)
        val down = SwipeThreshold.indicator(0f, 200f, w, h)
        assertEquals(DOWN, down.direction)
        assertEquals(0.5f, down.progress, 0.001f)
    }

    @Test fun unmeasuredCardNeverCommits() {
        assertNull(SwipeThreshold.decide(-900f, 0f, -9000f, 0f, 0f, 0f, fling))
        assertEquals(SwipeIndicator.None, SwipeThreshold.indicator(-900f, 0f, 0f, 0f))
    }
}
