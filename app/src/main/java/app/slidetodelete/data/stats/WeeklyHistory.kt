package app.slidetodelete.data.stats

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** One week of the history chart: [start] is the first local day of the week. */
data class WeekBucket(val start: LocalDate, val bytes: Long)

/** A freed amount at an instant; the input of [WeeklyHistory]. */
data class FreedAt(val atMillis: Long, val bytes: Long)

/**
 * Buckets freed bytes into calendar weeks of the device's time zone. Weeks are local dates, not 7 x 24 h spans,
 * so DST changes (23 h or 25 h days) and time-zone changes never shift an event into the wrong week.
 */
object WeeklyHistory {

    /** First local day of the week containing [date]. */
    fun weekStart(date: LocalDate, firstDayOfWeek: DayOfWeek): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))

    /**
     * The last [weeks] weeks ending with the current one (oldest first, zero-filled). Events outside that span are
     * ignored; events in the future (clock moved back) are ignored too. Negative events (restores) reduce their week.
     */
    fun buckets(
        events: List<FreedAt>,
        nowMillis: Long,
        zone: ZoneId,
        firstDayOfWeek: DayOfWeek,
        weeks: Int,
    ): List<WeekBucket> {
        require(weeks > 0)
        val currentWeek = weekStart(Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate(), firstDayOfWeek)
        val starts = (weeks - 1 downTo 0).map { currentWeek.minusWeeks(it.toLong()) }
        val totals = HashMap<LocalDate, Long>()
        for (e in events) {
            // Negative events take back restored items (dated when they were freed); a week never shows below zero.
            if (e.atMillis > nowMillis || e.bytes == 0L) continue
            val start = weekStart(Instant.ofEpochMilli(e.atMillis).atZone(zone).toLocalDate(), firstDayOfWeek)
            totals[start] = (totals[start] ?: 0L) + e.bytes
        }
        return starts.map { WeekBucket(it, (totals[it] ?: 0L).coerceAtLeast(0L)) }
    }

    /** Epoch millis of the start of the oldest week [buckets] would return; a lower bound for the query. */
    fun windowStartMillis(nowMillis: Long, zone: ZoneId, firstDayOfWeek: DayOfWeek, weeks: Int): Long {
        val currentWeek = weekStart(Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate(), firstDayOfWeek)
        // A day of margin: the zone may change before the query result is bucketed.
        return currentWeek.minusWeeks((weeks - 1).toLong()).minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }
}

/** Lifetime freed space split by source; [unattributedBytes] is what was freed before per-source tracking existed. */
data class SourceBreakdown(
    val bySource: Map<FreedSource, Long>,
    val unattributedBytes: Long,
) {
    companion object {
        /**
         * [lifetimeBytes] is the preferences total (which predates the event log); [logged] the per-source sums of the
         * event log. Whatever the log does not explain is shown as "before tracking", never invented per source.
         */
        fun of(lifetimeBytes: Long, logged: Map<FreedSource, Long>): SourceBreakdown {
            val clean = logged.filterValues { it > 0 }
            val loggedTotal = clean.values.sum()
            return SourceBreakdown(clean, (lifetimeBytes - loggedTotal).coerceAtLeast(0L))
        }
    }
}
