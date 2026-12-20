package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeButtons
import app.slidetodelete.data.swipe.SwipeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeOverlayLayoutTest {

    private val defaults = SwipeActionMap.DEFAULT

    @Test fun portraitPutsTheButtonsInABottomRow() {
        val spec = SwipeOverlayLayout.spec(SwipeButtons.SMALL, defaults, widthDp = 344f, heightDp = 600f)
        assertEquals(ControlsPlacement.BOTTOM_ROW, spec.placement)
        assertEquals(defaults.assigned, spec.buttons)
    }

    @Test fun landscapePutsThemInAColumnAtTheSide() {
        val spec = SwipeOverlayLayout.spec(SwipeButtons.SMALL, defaults, widthDp = 700f, heightDp = 300f)
        assertEquals(ControlsPlacement.END_COLUMN, spec.placement)
    }

    @Test fun aWindowTooShortForTheColumnFallsBackToTheRow() {
        // 4 directions = 4 x 48 dp + 8 dp = 200 dp (Undo is on the info line, not in the column).
        assertEquals(ControlsPlacement.END_COLUMN, SwipeOverlayLayout.spec(SwipeButtons.SMALL, defaults, 600f, 200f).placement)
        assertEquals(ControlsPlacement.BOTTOM_ROW, SwipeOverlayLayout.spec(SwipeButtons.SMALL, defaults, 600f, 199f).placement)
        // Fewer directions need less height.
        val two = SwipeActionMap.of(SwipeDirection.LEFT to SwipeAction.DELETE, SwipeDirection.RIGHT to SwipeAction.KEEP)
        assertEquals(ControlsPlacement.END_COLUMN, SwipeOverlayLayout.spec(SwipeButtons.SMALL, two, 600f, 110f).placement)
    }

    @Test fun aTypicalPhoneHeldSidewaysGetsTheColumn() {
        // ~360 dp tall screen minus status bar, top bar, progress line and margins leaves about 250 dp.
        assertEquals(ControlsPlacement.END_COLUMN, SwipeOverlayLayout.spec(SwipeButtons.SMALL, defaults, 700f, 250f).placement)
    }

    @Test fun noDirectionsMeansNoColumn() {
        val none = SwipeActionMap.decode("left=none,up=none,down=none,right=none")
        assertEquals(ControlsPlacement.BOTTOM_ROW, SwipeOverlayLayout.spec(SwipeButtons.SMALL, none, 700f, 300f).placement)
    }

    @Test fun hiddenLeavesOnlyUndoInEveryOrientation() {
        listOf(344f to 600f, 700f to 300f).forEach { (w, h) ->
            val spec = SwipeOverlayLayout.spec(SwipeButtons.HIDDEN, defaults, w, h)
            assertEquals(ControlsPlacement.UNDO_ONLY, spec.placement)
            assertTrue(spec.buttons.isEmpty())
        }
    }

    @Test fun buttonsFollowTheConfiguredDirectionsInOrder() {
        val map = SwipeActionMap.of(SwipeDirection.RIGHT to SwipeAction.SHRINK, SwipeDirection.UP to SwipeAction.FAVORITE)
        val spec = SwipeOverlayLayout.spec(SwipeButtons.SMALL, map, 344f, 600f)
        assertEquals(listOf(SwipeDirection.UP to SwipeAction.FAVORITE, SwipeDirection.RIGHT to SwipeAction.SHRINK), spec.buttons)
    }

    @Test fun albumChipOnlyWhenMoveToAnAlbumIsOnADirection() {
        assertFalse(SwipeOverlayLayout.spec(SwipeButtons.SMALL, defaults, 344f, 600f).albumChip)
        val withAlbum = defaults.assign(SwipeDirection.DOWN, SwipeAction.MOVE_TO_ALBUM)
        assertTrue(SwipeOverlayLayout.spec(SwipeButtons.SMALL, withAlbum, 344f, 600f).albumChip)
        // Hidden buttons still show the chip: it is the only way to change the album on this screen.
        assertTrue(SwipeOverlayLayout.spec(SwipeButtons.HIDDEN, withAlbum, 344f, 600f).albumChip)
    }
}
