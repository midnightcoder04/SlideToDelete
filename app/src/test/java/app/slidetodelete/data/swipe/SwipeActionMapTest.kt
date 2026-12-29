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
    }

    @Test fun severalDirectionsCanDoTheSame() {
        val map = defaults.assign(DOWN, DELETE)
        assertEquals(listOf(LEFT to DELETE, UP to LATER, DOWN to DELETE, RIGHT to KEEP), map.assigned)
        assertEquals(map, SwipeActionMap.decode(map.encode()))
        // Buttons and undo use the first one.
        assertEquals(listOf(LEFT to DELETE, UP to LATER, RIGHT to KEEP), map.distinct)
        assertEquals(LEFT, map.directionOf(DELETE))
        assertEquals(LEFT, map.directionOf(SwipeDecision.DELETE))
        assertEquals(DOWN, map.assign(LEFT, null).directionOf(DELETE))
    }

    @Test fun favouritesCanTakeThePlaceOfLater() {
        assertEquals(false, defaults.favoriteInsteadOfLater)
        val on = defaults.assign(DOWN, LATER).withFavoriteInsteadOfLater(true)
        assertEquals(listOf(LEFT to DELETE, UP to FAVORITE, DOWN to FAVORITE, RIGHT to KEEP), on.assigned)
        assertEquals(true, on.favoriteInsteadOfLater)
        assertEquals(defaults.assign(DOWN, LATER), on.withFavoriteInsteadOfLater(false))
        // Both in use, or neither: nothing to switch.
        assertNull(defaults.assign(DOWN, FAVORITE).favoriteInsteadOfLater)
        assertNull(defaults.assign(UP, null).favoriteInsteadOfLater)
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

    @Test fun anyAssignmentSequenceSurvivesStoring() {
        var map = defaults
        val random = kotlin.random.Random(7)
        repeat(500) {
            val direction = SwipeDirection.entries.random(random)
            val action = (SwipeAction.entries + listOf<SwipeAction?>(null)).random(random)
            map = map.assign(direction, action)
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

    @Test fun damagedValuesAreRepaired() {
        val map = SwipeActionMap.decode("left=delete,right=delete,up=bogus,sideways=keep,down=shrink,left=keep,garbage")
        assertEquals(DELETE, map.actionFor(LEFT))
        assertEquals(DELETE, map.actionFor(RIGHT))
        assertNull(map.actionFor(UP))
        assertEquals(SHRINK, map.actionFor(DOWN))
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
