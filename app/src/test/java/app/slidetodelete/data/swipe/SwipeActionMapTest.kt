package app.slidetodelete.data.swipe

import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.swipe.SwipeAction.DELETE
import app.slidetodelete.data.swipe.SwipeAction.FAVORITE
import app.slidetodelete.data.swipe.SwipeAction.KEEP
import app.slidetodelete.data.swipe.SwipeAction.LATER
import app.slidetodelete.data.swipe.SwipeAction.MOVE_TO_ALBUM
import app.slidetodelete.data.swipe.SwipeAction.SHARE
import app.slidetodelete.data.swipe.SwipeAction.SHRINK
import app.slidetodelete.data.swipe.SwipeDirection.DOWN
import app.slidetodelete.data.swipe.SwipeDirection.LEFT
import app.slidetodelete.data.swipe.SwipeDirection.RIGHT
import app.slidetodelete.data.swipe.SwipeDirection.UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeActionMapTest {

    private val defaults = SwipeActionMap.DEFAULT

    /** Every action at most once, whatever happened. */
    private fun assertUnique(map: SwipeActionMap) {
        val actions = map.assigned.map { it.second }
        assertEquals("duplicate in $map", actions.size, actions.toSet().size)
    }

    @Test fun defaultsAreLeftDeleteRightKeepUpLaterDownShare() {
        assertEquals(DELETE, defaults.actionFor(LEFT))
        assertEquals(KEEP, defaults.actionFor(RIGHT))
        assertEquals(LATER, defaults.actionFor(UP))
        assertEquals(SHARE, defaults.actionFor(DOWN))
        assertTrue(defaults.isDefault)
        assertEquals(listOf(LEFT to DELETE, UP to LATER, DOWN to SHARE, RIGHT to KEEP), defaults.assigned)
    }

    @Test fun nothingStoredMeansDefaults() {
        assertEquals(defaults, SwipeActionMap.decode(null))
        assertEquals(defaults, SwipeActionMap.decode(""))
    }

    @Test fun assigningAFreeActionReplacesTheDirectionsAction() {
        val map = defaults.assign(DOWN, FAVORITE)
        assertEquals(FAVORITE, map.actionFor(DOWN))
        assertNull(map.directionOf(SHARE))
        assertFalse(map.isDefault)
        assertUnique(map)
    }

    @Test fun assigningAnActionThatIsOnAnotherDirectionSwapsThem() {
        val map = defaults.assign(DOWN, DELETE)
        assertEquals(DELETE, map.actionFor(DOWN))
        assertEquals(SHARE, map.actionFor(LEFT))
        assertEquals(LEFT, defaults.swapPartner(DOWN, DELETE))
        assertNull(defaults.swapPartner(LEFT, DELETE))
        assertUnique(map)
    }

    @Test fun swappingWithAnEmptyDirectionLeavesTheOtherOneEmpty() {
        val map = defaults.assign(DOWN, null).assign(DOWN, KEEP)
        assertEquals(KEEP, map.actionFor(DOWN))
        assertNull(map.actionFor(RIGHT))
        assertUnique(map)
    }

    @Test fun reassigningTheSameActionChangesNothing() {
        assertEquals(defaults, defaults.assign(LEFT, DELETE))
    }

    @Test fun aDirectionCanDoNothing() {
        val map = defaults.assign(UP, null)
        assertNull(map.actionFor(UP))
        assertEquals(3, map.assigned.size)
        assertEquals(map, SwipeActionMap.decode(map.encode()))
    }

    @Test fun anyAssignmentSequenceKeepsActionsUnique() {
        var map = defaults
        val random = kotlin.random.Random(7)
        repeat(500) {
            val direction = SwipeDirection.entries.random(random)
            val action = (SwipeAction.entries + listOf<SwipeAction?>(null)).random(random)
            map = map.assign(direction, action)
            assertUnique(map)
            assertEquals(map, SwipeActionMap.decode(map.encode()))
            if (action != null) assertEquals(action, map.actionFor(direction))
        }
    }

    @Test fun resetGoesBackToDefaults() {
        val changed = defaults.assign(LEFT, SHRINK).assign(UP, MOVE_TO_ALBUM).assign(DOWN, null)
        assertFalse(changed.isDefault)
        // "Reset to defaults" stores DEFAULT; reading it back gives the defaults again.
        assertEquals(defaults, SwipeActionMap.decode(SwipeActionMap.DEFAULT.encode()))
    }

    @Test fun encodingIsStableAndReadable() {
        assertEquals("left=delete,up=later,down=share,right=keep", defaults.encode())
        assertEquals("left=none,up=later,down=share,right=keep", defaults.assign(LEFT, null).encode())
    }

    @Test fun damagedValuesAreRepairedWithoutDuplicates() {
        val map = SwipeActionMap.decode("left=delete,right=delete,up=bogus,sideways=keep,down=shrink,garbage")
        assertEquals(DELETE, map.actionFor(LEFT))
        assertNull(map.actionFor(RIGHT))
        assertNull(map.actionFor(UP))
        assertEquals(SHRINK, map.actionFor(DOWN))
        assertUnique(map)
    }

    @Test fun onlyShareDoesNotAdvance() {
        assertEquals(listOf(SHARE), SwipeAction.entries.filterNot { it.advances })
        assertEquals(SwipeDecision.FAVORITE, FAVORITE.decision)
        assertEquals(SwipeDecision.MOVE, MOVE_TO_ALBUM.decision)
        assertEquals(SwipeDecision.SHRINK, SHRINK.decision)
    }

    @Test fun keysAreStable() {
        assertEquals(listOf("delete", "keep", "later", "share", "favorite", "album", "shrink"), SwipeAction.entries.map { it.key })
        assertEquals(listOf("left", "up", "down", "right"), SwipeDirection.entries.map { it.key })
    }

    @Test fun audioCannotBeFavouritedMovedOrShrunk() {
        listOf(FAVORITE, MOVE_TO_ALBUM, SHRINK).forEach { assertEquals(ActionBlock.NOT_FOR_AUDIO, it.blockFor(MediaType.AUDIO)) }
        listOf(DELETE, KEEP, LATER, SHARE).forEach { assertNull(it.blockFor(MediaType.AUDIO)) }
        SwipeAction.entries.forEach { assertNull(it.blockFor(MediaType.IMAGE, albumAccepts = true)) }
        assertEquals(ActionBlock.ALBUM_REFUSES_TYPE, MOVE_TO_ALBUM.blockFor(MediaType.IMAGE, albumAccepts = false))
        // No album chosen yet is not a block: the picker opens.
        assertNull(MOVE_TO_ALBUM.blockFor(MediaType.VIDEO, albumAccepts = null))
    }
}
