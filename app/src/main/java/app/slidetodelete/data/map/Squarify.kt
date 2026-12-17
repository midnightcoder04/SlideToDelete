package app.slidetodelete.data.map

import kotlin.math.max
import kotlin.math.min

/** An axis-aligned rectangle. */
data class Box(val x: Double, val y: Double, val width: Double, val height: Double) {
    val right: Double get() = x + width
    val bottom: Double get() = y + height
    val area: Double get() = width * height

    fun contains(px: Double, py: Double): Boolean = px >= x && px < right && py >= y && py < bottom
}

/**
 * Squarified treemap layout (Bruls, Huizing, van Wijk 2000): rectangles whose areas are proportional to the values,
 * tiling the bounds without overlap and with aspect ratios kept close to 1. Pure.
 *
 * Returns one box per input value, in input order. Values that are zero, negative or not finite get an empty box at
 * the bounds' origin; with no positive value, or empty bounds, every box is empty.
 */
object Squarify {

    fun layout(values: List<Double>, bounds: Box): List<Box> {
        val empty = Box(bounds.x, bounds.y, 0.0, 0.0)
        val result = MutableList(values.size) { empty }
        val positive = values.indices.filter { values[it] > 0 && values[it].isFinite() }
        val total = positive.sumOf { values[it] }
        if (positive.isEmpty() || bounds.width <= 0 || bounds.height <= 0 || total <= 0) return result

        val scale = bounds.area / total
        // Largest first, as the algorithm requires; stable on ties.
        val order = positive.sortedWith(compareByDescending<Int> { values[it] }.thenBy { it })
        val areas = order.map { values[it] * scale }

        var free = bounds
        var start = 0
        while (start < order.size) {
            val side = min(free.width, free.height)
            var end = start + 1
            var rowArea = areas[start]
            var current = worst(areas, start, end, rowArea, side)
            while (end < order.size) {
                val nextArea = rowArea + areas[end]
                val next = worst(areas, start, end + 1, nextArea, side)
                if (next > current) break
                current = next
                rowArea = nextArea
                end++
            }
            free = placeRow(order, areas, start, end, rowArea, free, isLast = end == order.size, out = result)
            start = end
        }
        return result
    }

    /** Worst aspect ratio of the row areas[from until to] laid along a side of length [side]. */
    private fun worst(areas: List<Double>, from: Int, to: Int, sum: Double, side: Double): Double {
        var maxArea = 0.0
        var minArea = Double.MAX_VALUE
        for (i in from until to) {
            maxArea = max(maxArea, areas[i])
            minArea = min(minArea, areas[i])
        }
        val s2 = sum * sum
        val w2 = side * side
        return max(w2 * maxArea / s2, s2 / (w2 * minArea))
    }

    /**
     * Lays one row along the shorter side of [free] and returns the space left. The row's last box and, for the
     * final row, the row's thickness snap to the exact edges so floating-point error leaves no gaps.
     */
    private fun placeRow(order: List<Int>, areas: List<Double>, from: Int, to: Int, rowArea: Double, free: Box, isLast: Boolean, out: MutableList<Box>): Box {
        if (free.width >= free.height) {
            // Column on the left, items stacked top to bottom.
            val thickness = if (isLast) free.width else min(free.width, rowArea / free.height)
            var y = free.y
            for (i in from until to) {
                val h = if (i == to - 1) free.bottom - y else areas[i] / thickness
                out[order[i]] = Box(free.x, y, thickness, h)
                y += h
            }
            return Box(free.x + thickness, free.y, free.width - thickness, free.height)
        } else {
            // Row on top, items left to right.
            val thickness = if (isLast) free.height else min(free.height, rowArea / free.width)
            var x = free.x
            for (i in from until to) {
                val w = if (i == to - 1) free.right - x else areas[i] / thickness
                out[order[i]] = Box(x, free.y, w, thickness)
                x += w
            }
            return Box(free.x, free.y + thickness, free.width, free.height - thickness)
        }
    }
}
