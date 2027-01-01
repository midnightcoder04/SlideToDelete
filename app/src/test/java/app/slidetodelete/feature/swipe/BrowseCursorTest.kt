package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseCursorTest {

    private fun cursor(index: Int, vararg ids: Long) = BrowseCursor(ids.toList(), index)

    @Test fun movesAndStopsAtBothEnds() {
        val start = cursor(0, 1, 2, 3)
        assertEquals(2L, start.next().current)
        assertEquals(start, start.previous())
        assertFalse(start.hasPrevious)
        val end = start.next().next()
        assertEquals(3L, end.current)
        assertFalse(end.hasNext)
        assertEquals(end, end.next())
        assertEquals(2L, end.previous().current)
    }

    @Test fun emptyDeckHasNothing() {
        val empty = cursor(0)
        assertNull(empty.current)
        assertFalse(empty.hasNext || empty.hasPrevious)
        assertEquals(empty, empty.next())
        assertEquals(emptyList<Long>(), empty.window(2, 4))
    }

    @Test fun removingShowsTheNextOneAndAtTheEndTheOneBefore() {
        assertEquals(2L, cursor(0, 1, 2, 3).without(1).current)
        assertEquals(3L, cursor(1, 1, 2, 3).without(2).current)
        assertEquals(2L, cursor(2, 1, 2, 3).without(3).current)
        assertNull(cursor(0, 1).without(1).current)
        assertEquals(cursor(1, 1, 2), cursor(1, 1, 2).without(9))
    }

    @Test fun undoReturnsToTheItem() {
        val after = cursor(1, 1, 2, 3).without(2).next()
        assertNull(after.at(2))
        assertEquals(2L, after.withIds(listOf(1, 2, 3)).at(2)?.current)
    }

    @Test fun staysOnTheItemWhenTheDeckChangesAroundIt() {
        assertEquals(cursor(2, 9, 1, 2, 3), cursor(1, 1, 2, 3).withIds(listOf(9, 1, 2, 3)))
        // Several gone at once: the next one left, then the last one before.
        assertEquals(4L, cursor(1, 1, 2, 3, 4).withIds(listOf(1, 4)).current)
        assertEquals(1L, cursor(1, 1, 2, 3, 4).withIds(listOf(1)).current)
        // A new round has none of the old items.
        assertEquals(7L, cursor(2, 1, 2, 3).withIds(listOf(7, 8)).current)
    }

    @Test fun comesBackToTheSavedItemOrTheSamePosition() {
        val ids = listOf(1L, 2L, 3L)
        assertEquals(3L, BrowseCursor.restore(ids, BrowsePlace(3, 0)).current)
        assertEquals(2L, BrowseCursor.restore(ids, BrowsePlace(99, 1)).current)
        assertEquals(3L, BrowseCursor.restore(ids, BrowsePlace(99, 40)).current)
        assertEquals(1L, BrowseCursor.restore(ids, null).current)
        assertNull(BrowseCursor.restore(emptyList(), BrowsePlace(1, 1)).current)
    }

    @Test fun windowStaysInsideTheDeck() {
        assertEquals(listOf(1L, 2L, 3L), cursor(0, 1, 2, 3, 4).window(2, 2))
        assertEquals(listOf(2L, 3L, 4L), cursor(3, 1, 2, 3, 4).window(2, 2))
    }

    @Test fun placesRoundTripNewestFirstAndAreLimited() {
        var stored: String? = null
        repeat(BrowsePlaces.MAX_DECKS + 5) { stored = BrowsePlaces.with(stored, "folder:$it", BrowsePlace(it + 100L, it)) }
        assertNull(BrowsePlaces.place(stored, "folder:4"))
        assertEquals(BrowsePlace(105, 5), BrowsePlaces.place(stored, "folder:5"))
        stored = BrowsePlaces.with(stored, "folder:5", BrowsePlace(7, 8))
        assertEquals(BrowsePlace(7, 8), BrowsePlaces.place(stored, "folder:5"))
        assertEquals(BrowsePlaces.MAX_DECKS, stored.lines().size)
    }

    @Test fun unreadablePlacesAreIgnored() {
        assertNull(BrowsePlaces.place(null, "all"))
        assertNull(BrowsePlaces.place("", "all"))
        assertNull(BrowsePlaces.place("x y all\n5\n6 all", "all"))
        assertEquals(BrowsePlace(1, 2), BrowsePlaces.place("1 2 a key", "a key"))
    }

    @Test fun onlyUpAndDownDoSomethingWhileBrowsing() {
        assertEquals(SwipeAction.DELETE, BROWSE_ACTIONS.actionFor(SwipeDirection.UP))
        assertEquals(SwipeAction.SHARE, BROWSE_ACTIONS.actionFor(SwipeDirection.DOWN))
        assertNull(BROWSE_ACTIONS.actionFor(SwipeDirection.LEFT))
        assertNull(BROWSE_ACTIONS.actionFor(SwipeDirection.RIGHT))
        // The tutorial then is a single step, for up and down together.
        val steps = SwipeTutorial.steps(BROWSE_ACTIONS)
        assertEquals(1, steps.size)
        assertTrue(SwipeTutorial.asksFor(steps, 0, SwipeDirection.UP))
        assertFalse(SwipeTutorial.asksFor(steps, 0, SwipeDirection.LEFT))
    }
}
