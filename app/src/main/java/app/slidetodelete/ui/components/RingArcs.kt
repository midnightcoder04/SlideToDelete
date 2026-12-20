package app.slidetodelete.ui.components

/**
 * One arc of a segmented ring, in degrees clockwise from 12 o'clock. [index] is the position of the share in the
 * caller's list.
 */
data class RingArc(val index: Int, val start: Float, val sweep: Float) {
    val end: Float get() = start + sweep
}

/** The used shares that are drawn (zero shares are left out) and the free part that follows them, if any. */
data class RingLayout(val segments: List<RingArc>, val free: RingArc?)

/**
 * Lays out a segmented ring. [fractions] are the used shares of the whole (each 0..1; a total above 1 is scaled
 * down to 1); the rest is free space, laid out after the last share.
 *
 * - Zero shares draw nothing and take no gap.
 * - Every boundary between two drawn pieces (shares and the free part) gets a gap of [gapDegrees], taken half from
 *   each side, so the shares plus their gaps fill exactly the used part of the ring.
 * - A non-zero share is never drawn smaller than [minDegrees]; what it needs is taken from the larger shares in
 *   proportion to their size. Only when the whole used part is too small to hold every share at the minimum does
 *   the used part grow into the free space.
 * - A single piece (one share filling the disk, or nothing used) is a full circle with no gap.
 */
fun ringArcs(fractions: List<Float>, gapDegrees: Float, minDegrees: Float): RingLayout {
    val clamped = fractions.map { if (it.isNaN()) 0f else it.coerceIn(0f, 1f) }
    val total = clamped.sum()
    val shares = if (total > 1f) clamped.map { it / total } else clamped
    val used = shares.sum().coerceAtMost(1f)
    val drawn = shares.indices.filter { shares[it] > 0f }
    if (drawn.isEmpty()) return RingLayout(emptyList(), RingArc(-1, 0f, FULL))

    val freeDegrees = FULL * (1f - used)
    val hasFree = freeDegrees > EPSILON
    val pieces = drawn.size + if (hasFree) 1 else 0
    if (pieces == 1) return RingLayout(listOf(RingArc(drawn.single(), 0f, FULL)), null)

    val gap = gapDegrees.coerceAtLeast(0f)
    val min = minDegrees.coerceAtLeast(0f)
    val budget = (if (hasFree) FULL * used else FULL) - drawn.size * gap
    val wanted = drawn.map { (FULL * shares[it] - gap).coerceAtLeast(0f) }
    val sweeps = allocate(wanted, budget, min, canGrow = hasFree)

    val segments = ArrayList<RingArc>(drawn.size)
    var start = gap / 2f
    drawn.forEachIndexed { i, index ->
        segments += RingArc(index, start, sweeps[i])
        start += sweeps[i] + gap
    }
    val free = if (hasFree) {
        val freeSweep = FULL - gap / 2f - start
        if (freeSweep > EPSILON) RingArc(-1, start, freeSweep) else null
    } else {
        null
    }
    return RingLayout(segments, free)
}

/**
 * Splits [budget] over [wanted] keeping every entry at least [min]: entries below the minimum are raised to it and
 * the rest are scaled in proportion to what they wanted. If the budget cannot hold every entry at the minimum,
 * each gets the minimum when [canGrow] (there is free space to take from), else an even share.
 */
private fun allocate(wanted: List<Float>, budget: Float, min: Float, canGrow: Boolean): List<Float> {
    val n = wanted.size
    if (budget <= n * min) {
        val even = (budget / n).coerceAtLeast(0f)
        return List(n) { if (canGrow) min else even }
    }
    val fixed = BooleanArray(n)
    val out = FloatArray(n)
    while (true) {
        val rest = budget - fixed.count { it } * min
        val restWanted = wanted.indices.filter { !fixed[it] }.sumOf { wanted[it].toDouble() }.toFloat()
        var changed = false
        for (i in wanted.indices) {
            if (fixed[i]) {
                out[i] = min
                continue
            }
            val value = if (restWanted > 0f) wanted[i] * rest / restWanted else rest / fixed.count { !it }
            if (value < min) {
                fixed[i] = true
                changed = true
            }
            out[i] = value
        }
        if (!changed) break
    }
    for (i in out.indices) if (fixed[i]) out[i] = min
    return out.toList()
}

/** The angle, in degrees, that an arc of [length] px spans on a circle of [radius] px. */
fun arcDegrees(length: Float, radius: Float): Float = Math.toDegrees((length / radius).toDouble()).toFloat()

private const val FULL = 360f
private const val EPSILON = 0.01f
