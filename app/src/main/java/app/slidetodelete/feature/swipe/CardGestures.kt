package app.slidetodelete.feature.swipe

/**
 * Tells a two-finger tap (undo in full screen) from a pinch (zoom): exactly two fingers, down and up again quickly, neither
 * having moved further than the touch slop.
 */
object TwoFingerTap {
    const val MAX_MILLIS = 350L

    fun isTap(maxFingers: Int, durationMillis: Long, movedPx: Float, touchSlopPx: Float): Boolean =
        maxFingers == 2 && durationMillis <= MAX_MILLIS && movedPx <= touchSlopPx
}
