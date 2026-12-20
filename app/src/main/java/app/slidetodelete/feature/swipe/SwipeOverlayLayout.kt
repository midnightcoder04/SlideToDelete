package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeButtons
import app.slidetodelete.data.swipe.SwipeDirection

/** Where the buttons over the swipe card go. */
enum class ControlsPlacement {
    /** Undo plus one button per direction in a row along the bottom of the card. */
    BOTTOM_ROW,

    /**
     * The direction buttons in a column along the end edge (wide cards: the side bands of the photo are usually empty);
     * Undo sits at the end of the info line, so the column fits a phone held sideways.
     */
    END_COLUMN,

    /** "Buttons on the card: Hidden": only Undo, at the end of the info line. */
    UNDO_ONLY,
}

/**
 * What the overlay on the swipe card shows. [buttons] are the direction buttons drawn after Undo, in [SwipeDirection]
 * order (empty when hidden). [albumChip]: "Move to an album" is on a direction, so the album chip is shown.
 */
data class SwipeOverlaySpec(
    val placement: ControlsPlacement,
    val buttons: List<Pair<SwipeDirection, SwipeAction>>,
    val albumChip: Boolean,
)

/** Pure layout choice for the swipe card overlay, from the setting, the directions and the card area size in dp. */
object SwipeOverlayLayout {
    /** Touch target of one button (the visible circle is 40 dp). */
    const val TOUCH_TARGET_DP = 48f

    /** Inner padding of the column's backdrop, top and bottom together. */
    const val COLUMN_CHROME_DP = 8f

    fun spec(buttons: SwipeButtons, actions: SwipeActionMap, widthDp: Float, heightDp: Float): SwipeOverlaySpec {
        val albumChip = actions.directionOf(SwipeAction.MOVE_TO_ALBUM) != null
        if (buttons == SwipeButtons.HIDDEN) return SwipeOverlaySpec(ControlsPlacement.UNDO_ONLY, emptyList(), albumChip)
        val assigned = actions.assigned
        // A wide card letterboxes most photos at the sides, so a column there covers the least of the picture. It has
        // to fit, though (every direction; Undo goes on the info line); a short window (split screen) falls back to the
        // bottom row.
        val columnHeight = assigned.size * TOUCH_TARGET_DP + COLUMN_CHROME_DP
        val column = assigned.isNotEmpty() && widthDp > heightDp && columnHeight <= heightDp
        return SwipeOverlaySpec(if (column) ControlsPlacement.END_COLUMN else ControlsPlacement.BOTTOM_ROW, assigned, albumChip)
    }
}
