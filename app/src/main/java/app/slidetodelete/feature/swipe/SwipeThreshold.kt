package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.SwipeDirection
import kotlin.math.abs

/** Which way a drag is heading, and how close (0..1) it is to committing. */
data class SwipeIndicator(val direction: SwipeDirection?, val progress: Float) {
    companion object {
        val None = SwipeIndicator(null, 0f)
    }
}

/**
 * Pure swipe geometry over the four directions. Only [active] directions (those with an action) show an indicator or
 * commit; the rest spring back. What a direction does is the caller's business (see `SwipeActionMap`). Offsets and
 * velocities are in pixels (per second for velocities) with y growing downwards, as Compose reports them.
 */
object SwipeThreshold {
    /** Fraction of the card width a horizontal drag must travel to commit on release. */
    const val HORIZONTAL_FRACTION = 0.35f

    /** Fraction of the card height a vertical drag must travel to commit on release. */
    const val VERTICAL_FRACTION = 0.25f

    /** Below this the drag direction is taken from the release velocity instead of the offset. */
    private const val DIRECTION_SLOP_FRACTION = 0.05f

    val ALL: Set<SwipeDirection> = SwipeDirection.entries.toSet()

    /** Direction the drag is heading by its dominant axis, or null for no movement. */
    fun direction(dx: Float, dy: Float): SwipeDirection? = when {
        dx == 0f && dy == 0f -> null
        abs(dx) >= abs(dy) -> if (dx < 0) SwipeDirection.LEFT else SwipeDirection.RIGHT
        dy < 0 -> SwipeDirection.UP
        else -> SwipeDirection.DOWN
    }

    /** Label shown while dragging; [SwipeIndicator.progress] reaches 1 at the commit distance. */
    fun indicator(dx: Float, dy: Float, width: Float, height: Float, active: Set<SwipeDirection> = ALL): SwipeIndicator {
        if (width <= 0f || height <= 0f) return SwipeIndicator.None
        val direction = direction(dx, dy)?.takeIf { it in active } ?: return SwipeIndicator.None
        val travelled = if (direction.vertical) abs(dy) / (height * VERTICAL_FRACTION) else abs(dx) / (width * HORIZONTAL_FRACTION)
        return SwipeIndicator(direction, travelled.coerceIn(0f, 1f))
    }

    /**
     * Direction on release, or null to spring back. Commits when the drag passed the distance threshold, or
     * when it was flung faster than [minFlingVelocity] in the same direction it was dragged (so flicking
     * back towards the centre cancels). Directions outside [active] never commit.
     */
    fun decide(
        dx: Float,
        dy: Float,
        velocityX: Float,
        velocityY: Float,
        width: Float,
        height: Float,
        minFlingVelocity: Float,
        active: Set<SwipeDirection> = ALL,
    ): SwipeDirection? {
        if (width <= 0f || height <= 0f) return null
        val smallDrag = abs(dx) < width * DIRECTION_SLOP_FRACTION && abs(dy) < height * DIRECTION_SLOP_FRACTION
        val direction = (if (smallDrag) direction(velocityX, velocityY) else direction(dx, dy))?.takeIf { it in active } ?: return null
        val sign = if (direction == SwipeDirection.LEFT || direction == SwipeDirection.UP) -1f else 1f
        val (offset, velocity, limit) = if (direction.vertical) {
            Triple(dy, velocityY, height * VERTICAL_FRACTION)
        } else {
            Triple(dx, velocityX, width * HORIZONTAL_FRACTION)
        }
        val far = offset * sign >= limit
        val flung = velocity * sign >= minFlingVelocity && offset * sign >= 0f
        return direction.takeIf { far || flung }
    }
}
