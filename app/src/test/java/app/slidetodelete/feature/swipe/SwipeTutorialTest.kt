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

    @Test fun defaultsGiveLeftRightVerticalThenFinish() {
        val steps = SwipeTutorial.steps(SwipeActionMap.DEFAULT)
        assertEquals(
            listOf(
                TutorialStep.Swipe(listOf(LEFT to SwipeAction.DELETE)),
                TutorialStep.Swipe(listOf(RIGHT to SwipeAction.KEEP)),
                TutorialStep.Swipe(listOf(UP to SwipeAction.LATER, DOWN to SwipeAction.SHARE)),
                TutorialStep.Finish,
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
                TutorialStep.Finish,
            ),
            SwipeTutorial.steps(map),
        )
    }

    @Test fun directionsSetToNothingAreLeftOut() {
        val noVertical = SwipeActionMap.DEFAULT.assign(UP, null).assign(DOWN, null)
        assertEquals(3, SwipeTutorial.steps(noVertical).size)
        val noLeft = SwipeActionMap.DEFAULT.assign(LEFT, null)
        assertEquals(
            listOf(
                TutorialStep.Swipe(listOf(RIGHT to SwipeAction.KEEP)),
                TutorialStep.Swipe(listOf(UP to SwipeAction.LATER, DOWN to SwipeAction.SHARE)),
                TutorialStep.Finish,
            ),
            SwipeTutorial.steps(noLeft),
        )
        val nothing = SwipeActionMap.decode("left=none,up=none,down=none,right=none")
        assertEquals(listOf(TutorialStep.Finish), SwipeTutorial.steps(nothing))
    }

    @Test fun neverMoreThanFourSteps() {
        SwipeAction.entries.forEach { a ->
            val map = SwipeActionMap.DEFAULT.assign(UP, a)
            assertTrue(SwipeTutorial.steps(map).size <= 4)
            assertEquals(TutorialStep.Finish, SwipeTutorial.steps(map).last())
        }
    }

    @Test fun onlyTheAskedDirectionAdvances() {
        val steps = SwipeTutorial.steps(SwipeActionMap.DEFAULT)
        assertEquals(0, SwipeTutorial.afterSwipe(steps, 0, RIGHT))
        assertEquals(1, SwipeTutorial.afterSwipe(steps, 0, LEFT))
        assertEquals(2, SwipeTutorial.afterSwipe(steps, 1, RIGHT))
        // The vertical step takes either assigned vertical direction.
        assertEquals(3, SwipeTutorial.afterSwipe(steps, 2, UP))
        assertEquals(3, SwipeTutorial.afterSwipe(steps, 2, DOWN))
        assertEquals(2, SwipeTutorial.afterSwipe(steps, 2, LEFT))
        // Swiping on the last step does nothing; only "Start swiping" or "Skip" closes it.
        assertEquals(3, SwipeTutorial.afterSwipe(steps, 3, LEFT))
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
