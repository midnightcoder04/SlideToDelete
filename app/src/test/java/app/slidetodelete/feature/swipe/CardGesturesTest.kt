package app.slidetodelete.feature.swipe

import androidx.compose.ui.geometry.Offset
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeDecision
import app.slidetodelete.data.swipe.SwipeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardGesturesTest {

    @Test fun aQuickStillTouchOfTwoFingersIsATap() {
        assertTrue(TwoFingerTap.isTap(maxFingers = 2, durationMillis = 120, movedPx = 4f, touchSlopPx = 20f))
    }

    @Test fun pinchesHoldsAndOtherFingerCountsAreNot() {
        assertFalse(TwoFingerTap.isTap(2, 120, 60f, 20f))
        assertFalse(TwoFingerTap.isTap(2, 900, 4f, 20f))
        assertFalse(TwoFingerTap.isTap(1, 120, 4f, 20f))
        assertFalse(TwoFingerTap.isTap(3, 120, 4f, 20f))
    }

    @Test fun anUndoneCardComesBackFromTheSideItLeftBy() {
        val map = SwipeActionMap.DEFAULT
        assertEquals(SwipeDirection.LEFT, map.directionOf(SwipeDecision.DELETE))
        assertEquals(SwipeDirection.UP, map.directionOf(SwipeDecision.LATER))
        assertNull(map.directionOf(SwipeDecision.MOVE))
        assertEquals(SwipeDirection.DOWN, map.assign(SwipeDirection.DOWN, SwipeAction.MOVE_TO_ALBUM).directionOf(SwipeDecision.MOVE))
        assertEquals(Offset(-100f, 0f), SwipeDirection.LEFT.offScreen(100f, 200f))
        assertEquals(Offset(0f, 200f), SwipeDirection.DOWN.offScreen(100f, 200f))
        assertEquals(Offset.Zero, null.offScreen(100f, 200f))
    }
}
