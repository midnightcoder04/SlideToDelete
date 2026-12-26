package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeDirection.DOWN
import app.slidetodelete.data.swipe.SwipeDirection.LEFT
import app.slidetodelete.data.swipe.SwipeDirection.RIGHT
import app.slidetodelete.data.swipe.SwipeDirection.UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeTutorialTest {

    @Test fun defaultsGiveThreeSteps() {
        val steps = SwipeTutorial.steps(SwipeActionMap.DEFAULT)
        assertEquals(
            listOf(
                TutorialStep.Swipe(listOf(LEFT to SwipeAction.DELETE)),
                TutorialStep.Swipe(listOf(RIGHT to SwipeAction.KEEP)),
                TutorialStep.Swipe(listOf(UP to SwipeAction.LATER, DOWN to SwipeAction.SHARE)),
            ),
            steps,
        )
    }

    @Test fun stepsFollowTheConfiguredActions() {
        val map = SwipeActionMap.of(LEFT to SwipeAction.KEEP, RIGHT to SwipeAction.DELETE, DOWN to SwipeAction.FAVORITE)
        assertEquals(
            listOf(
                TutorialStep.Swipe(listOf(LEFT to SwipeAction.KEEP)),
                TutorialStep.Swipe(listOf(RIGHT to SwipeAction.DELETE)),
                TutorialStep.Swipe(listOf(DOWN to SwipeAction.FAVORITE)),
            ),
            SwipeTutorial.steps(map),
        )
    }

    @Test fun directionsSetToNothingAreLeftOut() {
        val noVertical = SwipeActionMap.DEFAULT.assign(UP, null).assign(DOWN, null)
        assertEquals(2, SwipeTutorial.steps(noVertical).size)
        val noLeft = SwipeActionMap.DEFAULT.assign(LEFT, null)
        assertEquals(
            listOf(
                TutorialStep.Swipe(listOf(RIGHT to SwipeAction.KEEP)),
                TutorialStep.Swipe(listOf(UP to SwipeAction.LATER, DOWN to SwipeAction.SHARE)),
            ),
            SwipeTutorial.steps(noLeft),
        )
        val nothing = SwipeActionMap.decode("left=none,up=none,down=none,right=none")
        assertEquals(listOf(TutorialStep.Finish), SwipeTutorial.steps(nothing))
    }

    @Test fun neverMoreThanThreeSteps() {
        SwipeAction.entries.forEach { a ->
            val map = SwipeActionMap.DEFAULT.assign(UP, a)
            assertTrue(SwipeTutorial.steps(map).size <= 3)
            assertFalse(TutorialStep.Finish in SwipeTutorial.steps(map))
        }
    }

    @Test fun onlyTheAskedDirectionAdvances() {
        val steps = SwipeTutorial.steps(SwipeActionMap.DEFAULT)
        assertEquals(0, SwipeTutorial.afterSwipe(steps, 0, RIGHT))
        assertEquals(1, SwipeTutorial.afterSwipe(steps, 0, LEFT))
        assertEquals(2, SwipeTutorial.afterSwipe(steps, 1, RIGHT))
        // The last step takes either vertical direction but stays, so its message can be read.
        assertTrue(SwipeTutorial.asksFor(steps, 2, UP))
        assertTrue(SwipeTutorial.asksFor(steps, 2, DOWN))
        assertFalse(SwipeTutorial.asksFor(steps, 2, LEFT))
        assertEquals(2, SwipeTutorial.afterSwipe(steps, 2, UP))
        assertEquals(2, SwipeTutorial.afterSwipe(steps, 2, LEFT))
        // Nothing assigned: only the message.
        assertEquals(0, SwipeTutorial.afterSwipe(listOf(TutorialStep.Finish), 0, LEFT))
    }

    @Test fun shownOnceOverARealCard() {
        // Not read yet: hidden, so it never flashes for someone who has seen it.
        assertFalse(SwipeTutorial.visible(seen = null, closedHere = false, hasCard = true))
        assertTrue(SwipeTutorial.visible(seen = false, closedHere = false, hasCard = true))
        // Closed on this screen: gone at once, before the flag is written.
        assertFalse(SwipeTutorial.visible(seen = false, closedHere = true, hasCard = true))
        assertFalse(SwipeTutorial.visible(seen = true, closedHere = false, hasCard = true))
        // Needs a card to practise on.
        assertFalse(SwipeTutorial.visible(seen = false, closedHere = false, hasCard = false))
    }

    @Test fun replayFromSettingsShowsItAgain() {
        // "Show swipe tutorial" writes seen = false; the next deck opened starts a fresh screen (closedHere = false).
        assertTrue(SwipeTutorial.visible(seen = false, closedHere = false, hasCard = true))
    }
}
