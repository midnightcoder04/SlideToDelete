package app.slidetodelete.data.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreCompensationTest {

    private fun credit(source: FreedSource, bytes: Long, items: Int = 1, at: Long = 100) = RestoredCredit(source, bytes, items, at)

    @Test fun aRestoredFileTakesItsBytesBackFromItsSource() {
        // The device case: a 300 kB file committed from Review, then restored from the app trash.
        val events = RestoreCompensation.events(
            listOf(credit(FreedSource.FILES, 300_000, at = 42)),
            loggedBytes = mapOf(FreedSource.FILES to 300_000L, FreedSource.SWIPE to 5_000_000L),
            loggedItems = mapOf(FreedSource.FILES to 1L, FreedSource.SWIPE to 3L),
        )
        assertEquals(listOf(Compensation(FreedSource.FILES, 42, 300_000, 1)), events)
        val totals = RestoreCompensation.totals(FreedTotals(5_300_000, 4, goalBaselineBytes = null), null, listOf(credit(FreedSource.FILES, 300_000)))
        assertEquals(FreedTotals(5_000_000, 3, null), totals)
    }

    @Test fun mediaIsAttributedToTheScreenThatFreedIt() {
        val events = RestoreCompensation.events(
            listOf(credit(FreedSource.BROWSER, 10), credit(FreedSource.SMART_CLEANUP, 20), credit(FreedSource.COMPRESSION, 5, items = 0)),
            mapOf(FreedSource.BROWSER to 100L, FreedSource.SMART_CLEANUP to 100L, FreedSource.COMPRESSION to 100L),
            mapOf(FreedSource.BROWSER to 5L, FreedSource.SMART_CLEANUP to 5L, FreedSource.COMPRESSION to 0L),
        )
        assertEquals(
            listOf(
                Compensation(FreedSource.BROWSER, 100, 10, 1),
                Compensation(FreedSource.SMART_CLEANUP, 100, 20, 1),
                Compensation(FreedSource.COMPRESSION, 100, 5, 0),
            ),
            events,
        )
    }

    @Test fun perSourceLogNeverGoesNegative() {
        // Only 150 bytes and 1 item were logged for swiping (e.g. older activity predates the log).
        val events = RestoreCompensation.events(
            listOf(credit(FreedSource.SWIPE, 100), credit(FreedSource.SWIPE, 100), credit(FreedSource.SWIPE, 100)),
            mapOf(FreedSource.SWIPE to 150L),
            mapOf(FreedSource.SWIPE to 1L),
        )
        assertEquals(150L, events.sumOf { it.bytes })
        assertEquals(1, events.sumOf { it.items })
        assertTrue(events.all { it.bytes >= 0 && it.items >= 0 })
        // Nothing logged for the source at all: no event.
        assertEquals(emptyList<Compensation>(), RestoreCompensation.events(listOf(credit(FreedSource.FILES, 10)), emptyMap(), emptyMap()))
    }

    @Test fun lifetimeTotalsFloorAtZero() {
        val totals = RestoreCompensation.totals(FreedTotals(100, 1, null), null, listOf(credit(FreedSource.SWIPE, 500, items = 3)))
        assertEquals(FreedTotals(0, 0, null), totals)
    }

    @Test fun goalProgressDropsOnlyForBytesFreedSinceTheGoal() {
        val goal = GoalMath.newGoal(targetBytes = 1_000, lifetimeBytes = 2_000, nowMillis = 1_000)
        // Freed 600 since the goal: lifetime 2_600, progress 600.
        val before = FreedTotals(2_600, 10, goal.baselineBytes)
        assertEquals(600L, GoalMath.progress(goal, before.lifetimeBytes).freedBytes)

        // Restoring 200 freed after the goal was set lowers the progress by 200.
        val afterNew = RestoreCompensation.totals(before, goal.setAtMillis, listOf(credit(FreedSource.SWIPE, 200, at = 1_500)))
        assertEquals(400L, GoalMath.progress(goal.copy(baselineBytes = afterNew.goalBaselineBytes!!), afterNew.lifetimeBytes).freedBytes)

        // Restoring 300 freed before the goal was set leaves the progress alone (it was part of the baseline).
        val afterOld = RestoreCompensation.totals(before, goal.setAtMillis, listOf(credit(FreedSource.SWIPE, 300, at = 500)))
        assertEquals(1_700L, afterOld.goalBaselineBytes)
        assertEquals(600L, GoalMath.progress(goal.copy(baselineBytes = afterOld.goalBaselineBytes!!), afterOld.lifetimeBytes).freedBytes)

        // Restoring more than the progress never makes it negative.
        val afterBig = RestoreCompensation.totals(before, goal.setAtMillis, listOf(credit(FreedSource.SWIPE, 5_000, at = 1_500)))
        assertEquals(0L, GoalMath.progress(goal.copy(baselineBytes = afterBig.goalBaselineBytes!!), afterBig.lifetimeBytes).freedBytes)
    }

    @Test fun weeklyHistoryLosesRestoredBytesInTheWeekTheyWereFreedAndNeverGoesNegative() {
        val zone = java.time.ZoneOffset.UTC
        val day = 86_400_000L
        val now = 20 * day
        val events = listOf(FreedAt(now - 1 * day, 300), FreedAt(now - 1 * day, -300), FreedAt(now - 8 * day, 100), FreedAt(now - 8 * day, -400))
        val weeks = WeeklyHistory.buckets(events, now, zone, java.time.DayOfWeek.MONDAY, 3)
        assertTrue(weeks.toString(), weeks.all { it.bytes == 0L })
    }
}
