package app.slidetodelete.data.stats

/**
 * A "free N GB" goal. Progress counts only bytes freed after the goal was set: [baselineBytes] is the lifetime
 * freed total (bytes) at that moment, so space freed earlier never counts toward a new goal.
 */
data class Goal(
    val targetBytes: Long,
    val setAtMillis: Long,
    val baselineBytes: Long,
    /** True once the completion celebration was shown; it plays once per goal. */
    val celebrated: Boolean = false,
)

data class GoalProgress(
    val goal: Goal,
    /** Bytes freed since the goal was set, never negative. */
    val freedBytes: Long,
) {
    val complete: Boolean get() = goal.targetBytes > 0 && freedBytes >= goal.targetBytes

    /** 0..1. */
    val fraction: Float get() =
        if (goal.targetBytes <= 0) 0f else (freedBytes.toDouble() / goal.targetBytes).coerceIn(0.0, 1.0).toFloat()

    val remainingBytes: Long get() = (goal.targetBytes - freedBytes).coerceAtLeast(0L)
}

object GoalMath {
    private const val GB = 1_000_000_000L

    /** Preset targets offered in the goal dialog, in bytes (decimal GB, like the sizes shown everywhere). */
    val PRESETS: List<Long> = listOf(1 * GB, 2 * GB, 5 * GB, 10 * GB)

    /** Largest custom target accepted (1 TB): anything bigger is a typo. */
    const val MAX_TARGET_BYTES = 1_000 * GB

    /** A new goal starting now: everything freed so far ([lifetimeBytes]) is the baseline. */
    fun newGoal(targetBytes: Long, lifetimeBytes: Long, nowMillis: Long): Goal {
        require(targetBytes > 0) { "goal must be positive" }
        return Goal(targetBytes = targetBytes.coerceAtMost(MAX_TARGET_BYTES), setAtMillis = nowMillis, baselineBytes = lifetimeBytes.coerceAtLeast(0L))
    }

    /**
     * Progress of [goal] given the current lifetime total. A lifetime total below the baseline (app data was reset
     * without clearing the goal) counts as zero, not negative.
     */
    fun progress(goal: Goal, lifetimeBytes: Long): GoalProgress =
        GoalProgress(goal, (lifetimeBytes - goal.baselineBytes).coerceAtLeast(0L))

    /** Parses a custom target typed in GB (decimal separator '.' or ','); null when not a positive number in range. */
    fun parseGigabytes(text: String): Long? {
        val value = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
        if (value.isNaN() || value <= 0.0) return null
        val bytes = value * GB
        if (bytes < 1 || bytes > MAX_TARGET_BYTES) return null
        return bytes.toLong()
    }
}
