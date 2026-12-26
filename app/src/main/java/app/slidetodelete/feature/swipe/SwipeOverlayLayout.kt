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
 * What the overlay on the swipe card shows. [buttons] are the direction buttons drawn after Undo, in display order
 * (see [SwipeOverlayLayout.order]; empty when hidden). [keepWidthDp] is the width of the Keep button in the bottom row
 * and [rowGapDp] the gap between the buttons there. [albumChip]: "Move to an album" is on a direction, so the album chip is shown.
 */
data class SwipeOverlaySpec(
    val placement: ControlsPlacement,
    val buttons: List<Pair<SwipeDirection, SwipeAction>>,
    val albumChip: Boolean,
    val keepWidthDp: Float = SwipeOverlayLayout.KEEP_WIDTH_DP,
    val rowGapDp: Float = SwipeOverlayLayout.ROW_GAP_DP,
) {
    /** Where Keep is in [buttons], or -1 when no direction keeps. */
    val keepIndex: Int get() = buttons.indexOfFirst { it.second == SwipeAction.KEEP }
}

/** Pure layout choice for the swipe card overlay, from the setting, the directions and the card area size in dp. */
object SwipeOverlayLayout {
    /** Touch target of one button (the visible shape is a little smaller). */
    const val TOUCH_TARGET_DP = 48f

    /** Inner padding of the column's backdrop, top and bottom together. */
    const val COLUMN_CHROME_DP = 8f

    /** Keep is the main button of the row: wider than the others, unless the row has no room for that. */
    const val KEEP_WIDTH_DP = 68f

    /** Gap between two buttons of the row; dropped where a narrow card needs the space for the buttons themselves. */
    const val ROW_GAP_DP = 4f

    /** Start and end padding of the block at the bottom of the card, together. */
    const val ROW_PADDING_DP = 20f

    fun spec(buttons: SwipeButtons, actions: SwipeActionMap, widthDp: Float, heightDp: Float): SwipeOverlaySpec {
        val albumChip = actions.directionOf(SwipeAction.MOVE_TO_ALBUM) != null
        if (buttons == SwipeButtons.HIDDEN) return SwipeOverlaySpec(ControlsPlacement.UNDO_ONLY, emptyList(), albumChip)
        val ordered = order(actions.assigned)
        // Places in the row: both sides of Keep are as wide as the fuller one.
        val side = beforeKeep((ordered.size - 1).coerceAtLeast(0))
        val free = widthDp - ROW_PADDING_DP - 2 * side * TOUCH_TARGET_DP
        val gap = if (free - 2 * side * ROW_GAP_DP >= TOUCH_TARGET_DP) ROW_GAP_DP else 0f
        // A wide card letterboxes most photos at the sides, so a column there covers the least of the picture. It has
        // to fit, though (every direction; Undo goes on the info line); a short window (split screen) falls back to the
        // bottom row.
        val columnHeight = ordered.size * TOUCH_TARGET_DP + COLUMN_CHROME_DP
        val column = ordered.isNotEmpty() && widthDp > heightDp && columnHeight <= heightDp
        return SwipeOverlaySpec(
            placement = if (column) ControlsPlacement.END_COLUMN else ControlsPlacement.BOTTOM_ROW,
            buttons = ordered,
            albumChip = albumChip,
            keepWidthDp = (free - 2 * side * gap).coerceIn(TOUCH_TARGET_DP, KEEP_WIDTH_DP),
            rowGapDp = gap,
        )
    }

    /**
     * Display order of the direction buttons: Keep in the middle of the row that starts with Undo, the others around it
     * in [SwipeDirection] order. With all four directions in use that is Undo, two sides of two and Keep between them.
     * With an even number of buttons the extra one goes before Keep. Without Keep the order is just the directions'.
     */
    fun order(assigned: List<Pair<SwipeDirection, SwipeAction>>): List<Pair<SwipeDirection, SwipeAction>> {
        val keep = assigned.firstOrNull { it.second == SwipeAction.KEEP } ?: return assigned
        val others = assigned - keep
        // Undo takes the first place before Keep.
        val before = beforeKeep(others.size) - 1
        return others.take(before) + keep + others.drop(before)
    }

    /** Buttons before Keep, Undo included, with [others] direction buttons besides Keep. */
    private fun beforeKeep(others: Int): Int = (others + 2) / 2
}
