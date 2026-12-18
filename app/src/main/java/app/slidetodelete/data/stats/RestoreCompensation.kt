package app.slidetodelete.data.stats

/**
 * What was counted as freed for one item that the user then restored through this app: the source it was credited
 * to, the counted bytes and items, and when it was freed.
 */
data class RestoredCredit(val source: FreedSource, val bytes: Long, val items: Int, val freedAtMillis: Long)

/** A compensating `freed_event`: [bytes] and [items] (both >= 0) are taken back from [source], dated [atMillis]. */
data class Compensation(val source: FreedSource, val atMillis: Long, val bytes: Long, val items: Int)

/** The lifetime totals in preferences plus the goal baseline (null without a goal). */
data class FreedTotals(val lifetimeBytes: Long, val lifetimeItems: Long, val goalBaselineBytes: Long?)

/**
 * Takes restored items back out of the stats. Only items this app itself counted (and still has a record of) are
 * compensated, so restores of things the app never freed are never subtracted. Nothing ever goes negative.
 */
object RestoreCompensation {

    /**
     * One compensation per credit, dated at the original freeing so the weekly history loses the bytes in the week
     * that gained them. Each is capped so the net logged amount per source ([loggedBytes], [loggedItems]) stays >= 0.
     */
    fun events(
        credits: List<RestoredCredit>,
        loggedBytes: Map<FreedSource, Long>,
        loggedItems: Map<FreedSource, Long>,
    ): List<Compensation> {
        val bytesLeft = loggedBytes.mapValues { it.value.coerceAtLeast(0L) }.toMutableMap()
        val itemsLeft = loggedItems.mapValues { it.value.coerceAtLeast(0L) }.toMutableMap()
        return credits.mapNotNull { c ->
            val bytes = c.bytes.coerceAtLeast(0L).coerceAtMost(bytesLeft[c.source] ?: 0L)
            val items = c.items.toLong().coerceAtLeast(0L).coerceAtMost(itemsLeft[c.source] ?: 0L)
            if (bytes == 0L && items == 0L) return@mapNotNull null
            bytesLeft[c.source] = (bytesLeft[c.source] ?: 0L) - bytes
            itemsLeft[c.source] = (itemsLeft[c.source] ?: 0L) - items
            Compensation(c.source, c.freedAtMillis, bytes, items.toInt())
        }
    }

    /**
     * The totals after taking [credits] back. Bytes freed before the goal was set ([goalSetAtMillis]) were part of
     * its baseline, so the baseline drops by them instead of the progress; bytes freed after it come off the
     * progress. Every value is floored at zero.
     */
    fun totals(current: FreedTotals, goalSetAtMillis: Long?, credits: List<RestoredCredit>): FreedTotals {
        val bytes = credits.sumOf { it.bytes.coerceAtLeast(0L) }
        val items = credits.sumOf { it.items.toLong().coerceAtLeast(0L) }
        val baseline = current.goalBaselineBytes?.let { base ->
            val beforeGoal = if (goalSetAtMillis == null) 0L else credits.filter { it.freedAtMillis < goalSetAtMillis }.sumOf { it.bytes.coerceAtLeast(0L) }
            (base - beforeGoal).coerceAtLeast(0L)
        }
        return FreedTotals(
            lifetimeBytes = (current.lifetimeBytes - bytes).coerceAtLeast(0L),
            lifetimeItems = (current.lifetimeItems - items).coerceAtLeast(0L),
            goalBaselineBytes = baseline,
        )
    }
}
