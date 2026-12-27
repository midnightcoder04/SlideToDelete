package app.slidetodelete.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyLayoutScrollScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyLayoutScrollScope
import androidx.compose.foundation.lazy.layout.LazyLayoutScrollScope
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/** Scrolls to the item at [index] in one movement, however far away it is. */
suspend fun LazyListState.glideTo(index: Int) = glide(
    index,
    viewport = { layoutInfo.run { viewportEndOffset - afterContentPadding } },
    lastItemEnd = { layoutInfo.run { visibleItemsInfo.lastOrNull()?.takeIf { it.index == totalItemsCount - 1 }?.let { it.offset + it.size } } },
    scope = { LazyLayoutScrollScope(this, it) },
)

/** Scrolls to the item at [index] in one movement, however far away it is. */
suspend fun LazyGridState.glideTo(index: Int) = glide(
    index,
    viewport = { layoutInfo.run { viewportEndOffset - afterContentPadding } },
    lastItemEnd = { layoutInfo.run { visibleItemsInfo.lastOrNull()?.takeIf { it.index == totalItemsCount - 1 }?.let { it.offset.y + it.size.height } } },
    scope = { LazyLayoutScrollScope(this, it) },
)

/**
 * One eased movement. Rows differ in height and are only measured when they come into view, so each frame covers its share
 * of what is left by then instead of following a distance fixed at the start. From far away the middle of the way is left
 * out while the list moves fastest, where it can't be seen.
 */
private suspend fun ScrollableState.glide(
    index: Int,
    viewport: () -> Int,
    lastItemEnd: () -> Int?,
    scope: (ScrollScope) -> LazyLayoutScrollScope,
) = scroll {
    with(scope(this)) {
        if (itemCount == 0) return@scroll
        val target = index.coerceIn(0, itemCount - 1)

        fun left(): Float {
            val distance = calculateDistanceTo(target).toFloat()
            if (distance <= 0) return distance
            // A target near the end can't reach the top: the list stops at its last item.
            val last = itemCount - 1
            val end = lastItemEnd() ?: (2 * calculateDistanceTo(last) - calculateDistanceTo(maxOf(last - 1, 0)))
            return minOf(distance, (end - viewport()).toFloat()).coerceAtLeast(0f)
        }

        val start = left()
        val longest = viewport() * GlideMath.SCREENS
        var skipping = abs(start) > longest
        var done = 0f
        animate(0f, 1f, animationSpec = tween(GlideMath.millis(start, longest), easing = FastOutSlowInEasing)) { value, _ ->
            if (skipping) {
                scrollBy(sign(start) * longest * (value - done))
                if (value >= 0.5f) {
                    skipping = false
                    val perItem = left() / (target - firstVisibleItemIndex).let { if (it == 0) 1 else it }
                    val items = GlideMath.itemsLeft(longest * (1f - value), abs(perItem))
                    val from = target - sign(start).toInt() * items
                    // Never back to where it came from.
                    if (abs(target - from) < abs(target - firstVisibleItemIndex)) snapToItem(from.coerceIn(0, itemCount - 1))
                }
            } else {
                scrollBy(left() * GlideMath.share(done, value))
            }
            done = value
        }
        snapToItem(target)
    }
}

internal object GlideMath {
    /** The furthest a glide visibly moves, in screens. */
    const val SCREENS = 2.5f

    private const val SHORT_MILLIS = 300
    private const val LONG_MILLIS = 600

    fun millis(distance: Float, longest: Float): Int =
        if (longest <= 0f) SHORT_MILLIS else SHORT_MILLIS + ((LONG_MILLIS - SHORT_MILLIS) * (abs(distance) / longest).coerceAtMost(1f)).roundToInt()

    /** The part of the remaining way to cover when the movement goes from [done] to [now] (0 to 1). */
    fun share(done: Float, now: Float): Float = if (done >= 1f) 1f else ((now - done) / (1f - done)).coerceIn(0f, 1f)

    /** How many items of [perItem] pixels fill [distance]. */
    fun itemsLeft(distance: Float, perItem: Float): Int = if (perItem < 1f) 0 else (distance / perItem).roundToInt()
}
