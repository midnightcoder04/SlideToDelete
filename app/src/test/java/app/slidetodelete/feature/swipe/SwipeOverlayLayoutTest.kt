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
        assertEquals(defaults.assigned.toSet(), spec.buttons.toSet())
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

    private fun actions(map: SwipeActionMap) = SwipeOverlayLayout.order(map.assigned).map { it.second }

    @Test fun keepIsTheMiddleOfTheFiveControls() {
        // Undo, Delete, Keep, Later, Share.
        assertEquals(listOf(SwipeAction.DELETE, SwipeAction.KEEP, SwipeAction.LATER, SwipeAction.SHARE), actions(defaults))
        // On whichever direction it is, and still running that direction.
        SwipeDirection.entries.forEach { direction ->
            val map = defaults.assign(SwipeDirection.RIGHT, defaults.actionFor(direction)).assign(direction, SwipeAction.KEEP)
            val order = SwipeOverlayLayout.order(map.assigned)
            assertEquals(direction to SwipeAction.KEEP, order[1])
            assertEquals(map.assigned.toSet(), order.toSet())
        }
    }

    @Test fun anActionOnSeveralDirectionsHasOneButton() {
        val map = defaults.assign(SwipeDirection.UP, SwipeAction.DELETE).assign(SwipeDirection.DOWN, SwipeAction.KEEP)
        val buttons = SwipeOverlayLayout.spec(SwipeButtons.SMALL, map, 344f, 600f).buttons
        assertEquals(listOf(SwipeAction.KEEP, SwipeAction.DELETE), buttons.map { it.second })
    }

    @Test fun keepStaysCentralWithFewerDirections() {
        val three = defaults.assign(SwipeDirection.DOWN, null)
        assertEquals(listOf(SwipeAction.DELETE, SwipeAction.KEEP, SwipeAction.LATER), actions(three))
        val two = three.assign(SwipeDirection.UP, null)
        assertEquals(listOf(SwipeAction.KEEP, SwipeAction.DELETE), actions(two)) // Undo, Keep, Delete
        assertEquals(listOf(SwipeAction.KEEP), actions(two.assign(SwipeDirection.LEFT, null)))
    }

    @Test fun withoutKeepTheDirectionsKeepTheirOrder() {
        val map = defaults.assign(SwipeDirection.RIGHT, SwipeAction.SHRINK)
        assertEquals(map.assigned, SwipeOverlayLayout.order(map.assigned))
        assertEquals(-1, SwipeOverlayLayout.spec(SwipeButtons.SMALL, map, 344f, 600f).keepIndex)
        assertTrue(SwipeOverlayLayout.order(emptyList()).isEmpty())
    }

    @Test fun keepIsWiderWhereTheRowHasRoomAndNeverUnderATouchTarget() {
        fun width(card: Float) = SwipeOverlayLayout.spec(SwipeButtons.SMALL, defaults, card, 600f).keepWidthDp
        assertEquals(SwipeOverlayLayout.KEEP_WIDTH_DP, width(344f))
        // A 320 dp screen: 304 dp of card. The whole row still fits.
        assertTrue(width(304f) > SwipeOverlayLayout.TOUCH_TARGET_DP)
        assertTrue(4 * (SwipeOverlayLayout.TOUCH_TARGET_DP + SwipeOverlayLayout.ROW_GAP_DP) + width(304f) + SwipeOverlayLayout.ROW_PADDING_DP <= 304f)
        // Narrower still (split screen): the gaps go before the touch targets do.
        val narrow = SwipeOverlayLayout.spec(SwipeButtons.SMALL, defaults, 262f, 600f)
        assertTrue(narrow.keepWidthDp >= SwipeOverlayLayout.TOUCH_TARGET_DP)
        assertEquals(0f, narrow.rowGapDp)
    }

    @Test fun albumChipOnlyWhenMoveToAnAlbumIsOnADirection() {
        assertFalse(SwipeOverlayLayout.spec(SwipeButtons.SMALL, defaults, 344f, 600f).albumChip)
        val withAlbum = defaults.assign(SwipeDirection.DOWN, SwipeAction.MOVE_TO_ALBUM)
        assertTrue(SwipeOverlayLayout.spec(SwipeButtons.SMALL, withAlbum, 344f, 600f).albumChip)
        // Hidden buttons still show the chip: it is the only way to change the album on this screen.
        assertTrue(SwipeOverlayLayout.spec(SwipeButtons.HIDDEN, withAlbum, 344f, 600f).albumChip)
    }
}
