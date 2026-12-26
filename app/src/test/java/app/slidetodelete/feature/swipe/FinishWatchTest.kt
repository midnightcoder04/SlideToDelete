package app.slidetodelete.feature.swipe

import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckStats
import app.slidetodelete.data.swipe.SwipeDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FinishWatchTest {
    private val watch = FinishWatch()
    private fun state(left: Int, loading: Boolean = false) =
        SwipeUiState(DeckId.All, loading = loading, cards = emptyList<MediaItem>(), stats = DeckStats(3, 1, left, 1, left))

    @Test fun openingAFinishedDeckIsNoCelebration() = assertFalse(watch.justFinished(state(0)))

    @Test fun theLastSwipeCelebratesOnce() {
        watch.onSwipe()
        assertFalse(watch.justFinished(state(0, loading = true)))
        assertFalse(watch.justFinished(state(1))) // the queue is only behind
        assertTrue(watch.justFinished(state(0)))
        assertFalse(watch.justFinished(state(0)))
        watch.onSwipe() // after an undo
        assertFalse(watch.justFinished(state(0)))
    }

    @Test fun aNewSessionCanBeFinishedAgain() {
        watch.onSwipe()
        assertTrue(watch.justFinished(state(0)))
        watch.onNewSession()
        assertFalse(watch.justFinished(state(0)))
        watch.onSwipe()
        assertTrue(watch.justFinished(state(0)))
    }

    @Test fun everyDecisionButLaterHasASound() {
        assertEquals(SwipeSounds.Sound.DELETE, SwipeSounds.forDecision(SwipeDecision.DELETE))
        assertNull(SwipeSounds.forDecision(SwipeDecision.LATER))
        (SwipeDecision.entries - SwipeDecision.DELETE - SwipeDecision.LATER).forEach { assertEquals(SwipeSounds.Sound.KEEP, SwipeSounds.forDecision(it)) }
    }
}
