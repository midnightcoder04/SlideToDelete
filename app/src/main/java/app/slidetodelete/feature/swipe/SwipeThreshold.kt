package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.SwipeDecision
import kotlin.math.abs

/** Which way a drag is heading, and how close (0..1) it is to committing. */
data class SwipeIndicator(val decision: SwipeDecision?, val progress: Float) {
    companion object {
        val None = SwipeIndicator(null, 0f)
    }
}

/**
 * Pure swipe geometry: left = DELETE, right = KEEP, up = LATER, down = nothing. Offsets and velocities are
 * in pixels (per second for velocities) with y growing downwards, as Compose reports them.
 */
object SwipeThreshold {
    /** Fraction of the card width a horizontal drag must travel to commit on release. */
    const val HORIZONTAL_FRACTION = 0.35f

    /** Fraction of the card height an upward drag must travel to commit on release. */
    const val VERTICAL_FRACTION = 0.25f

    /** Below this the drag direction is taken from the release velocity instead of the offset. */
    private const val DIRECTION_SLOP_FRACTION = 0.05f

    /** Direction the drag is heading by its dominant axis, or null for no movement or downwards. */
    fun direction(dx: Float, dy: Float): SwipeDecision? = when {
        dx == 0f && dy == 0f -> null
        abs(dx) >= abs(dy) -> if (dx < 0) SwipeDecision.DELETE else SwipeDecision.KEEP
        dy < 0 -> SwipeDecision.LATER
        else -> null
    }

    /** Label shown while dragging; [SwipeIndicator.progress] reaches 1 at the commit distance. */
    fun indicator(dx: Float, dy: Float, width: Float, height: Float): SwipeIndicator {
        if (width <= 0f || height <= 0f) return SwipeIndicator.None
        val decision = direction(dx, dy) ?: return SwipeIndicator.None
        val travelled = if (decision == SwipeDecision.LATER) -dy / (height * VERTICAL_FRACTION) else abs(dx) / (width * HORIZONTAL_FRACTION)
        return SwipeIndicator(decision, travelled.coerceIn(0f, 1f))
    }

    /**
     * Decision on release, or null to spring back. Commits when the drag passed the distance threshold, or
     * when it was flung faster than [minFlingVelocity] in the same direction it was dragged (so flicking
     * back towards the centre cancels).
     */
    fun decide(
        dx: Float,
        dy: Float,
        velocityX: Float,
        velocityY: Float,
        width: Float,
        height: Float,
        minFlingVelocity: Float,
    ): SwipeDecision? {
        if (width <= 0f || height <= 0f) return null
        val smallDrag = abs(dx) < width * DIRECTION_SLOP_FRACTION && abs(dy) < height * DIRECTION_SLOP_FRACTION
        val decision = (if (smallDrag) direction(velocityX, velocityY) else direction(dx, dy)) ?: return null
        return when (decision) {
            SwipeDecision.DELETE, SwipeDecision.KEEP -> {
                val sign = if (decision == SwipeDecision.DELETE) -1f else 1f
                val far = dx * sign >= width * HORIZONTAL_FRACTION
                val flung = velocityX * sign >= minFlingVelocity && dx * sign >= 0f
                decision.takeIf { far || flung }
            }
            SwipeDecision.LATER -> {
                val far = -dy >= height * VERTICAL_FRACTION
                val flung = -velocityY >= minFlingVelocity && dy <= 0f
                decision.takeIf { far || flung }
            }
        }
    }
}
