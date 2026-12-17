package app.slidetodelete.data.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderPlannerTest {

    private val zone = ZoneId.of("Europe/Berlin")
    private val hour = 3_600_000L
    private val day = 24 * hour
    private val gb = 1_000_000_000L

    private fun at(dateTime: String) = LocalDateTime.parse(dateTime).atZone(zone).toInstant().toEpochMilli()

    private val weekly = ReminderSettings(weeklyEnabled = true, weeklyDay = DayOfWeek.SUNDAY.value, minuteOfDay = 10 * 60)

    @Test fun nothingWhenEverythingIsOff() {
        val d = ReminderPlanner.decide(ReminderSettings(), ReminderState(), at("2026-06-07T10:30"), zone, freeBytes = 1)
        assertNull(d.show)
    }

    @Test fun weeklyFiresOnceInsideItsWindow() {
        val sunday = at("2026-06-07T10:30") // 2026-06-07 is a Sunday
        val first = ReminderPlanner.decide(weekly, ReminderState(), sunday, zone, null)
        assertEquals(ReminderKind.WEEKLY_SWIPE, first.show)
        // The next hourly check, a day later, the same slot: not again.
        val again = ReminderPlanner.decide(weekly, first.state, sunday + day + hour, zone, null)
        assertNull(again.show)
        // Next Sunday it fires again.
        val nextWeek = ReminderPlanner.decide(weekly, again.state, at("2026-06-14T10:05"), zone, null)
        assertEquals(ReminderKind.WEEKLY_SWIPE, nextWeek.show)
    }

    @Test fun missedWeeklySlotIsSkippedNotShownLate() {
        // Phone was off all Sunday; Monday evening is outside the 12 h window.
        val d = ReminderPlanner.decide(weekly, ReminderState(), at("2026-06-08T20:00"), zone, null)
        assertNull(d.show)
        // Before the slot on Sunday morning: not yet.
        assertNull(ReminderPlanner.decide(weekly, ReminderState(), at("2026-06-07T09:59"), zone, null).show)
    }

    @Test fun enablingAfterTodaysSlotWaitsForTheNextOne() {
        val enabledAt = at("2026-06-07T11:00")
        val settings = ReminderSettingsChange.apply(ReminderSettings(), weekly, enabledAt)
        assertEquals(enabledAt, settings.weeklyEnabledAtMillis)
        assertNull(ReminderPlanner.decide(settings, ReminderState(), at("2026-06-07T12:00"), zone, null).show)
        assertEquals(ReminderKind.WEEKLY_SWIPE, ReminderPlanner.decide(settings, ReminderState(), at("2026-06-14T10:30"), zone, null).show)
    }

    @Test fun atMostOneReminderPerDay() {
        val both = weekly.copy(lowStorageEnabled = true, lowStorageThresholdBytes = 5 * gb)
        val sunday = at("2026-06-07T10:30")
        val low = ReminderPlanner.decide(both, ReminderState(), sunday, zone, freeBytes = 1 * gb)
        assertEquals(ReminderKind.LOW_STORAGE, low.show) // higher priority than weekly
        val sameDay = ReminderPlanner.decide(both, low.state, sunday + 2 * hour, zone, freeBytes = 1 * gb)
        assertNull(sameDay.show)
        assertEquals(low.state.lastShownAtMillis, sameDay.state.lastShownAtMillis)
    }

    @Test fun lowStorageFiresOncePerEpisodeAndReArmsWithMargin() {
        val s = ReminderSettings(lowStorageEnabled = true, lowStorageThresholdBytes = 5 * gb)
        var t = at("2026-06-01T09:00")
        val first = ReminderPlanner.decide(s, ReminderState(), t, zone, 4 * gb)
        assertEquals(ReminderKind.LOW_STORAGE, first.show)
        assertFalse(first.state.lowStorageArmed)
        // Still low two days later: no repeat.
        t += 2 * day
        val still = ReminderPlanner.decide(s, first.state, t, zone, 4 * gb)
        assertNull(still.show)
        // Just above the threshold is not enough to re-arm (no flapping around the line).
        t += day
        val hovering = ReminderPlanner.decide(s, still.state, t, zone, (5.2 * gb).toLong())
        assertFalse(hovering.state.lowStorageArmed)
        // Clearly recovered: re-armed, and the next drop fires again.
        t += day
        val recovered = ReminderPlanner.decide(s, hovering.state, t, zone, 8 * gb)
        assertTrue(recovered.state.lowStorageArmed)
        assertNull(recovered.show)
        t += day
        assertEquals(ReminderKind.LOW_STORAGE, ReminderPlanner.decide(s, recovered.state, t, zone, 3 * gb).show)
    }

    @Test fun lowStorageNeedsAFreeSpaceReading() {
        val s = ReminderSettings(lowStorageEnabled = true)
        assertNull(ReminderPlanner.decide(s, ReminderState(), at("2026-06-01T09:00"), zone, freeBytes = null).show)
    }

    @Test fun monthlyFiresOnTheFirstWithinThreeDays() {
        val s = ReminderSettings(monthlyEnabled = true, minuteOfDay = 9 * 60)
        val d = ReminderPlanner.decide(s, ReminderState(), at("2026-07-02T18:00"), zone, null)
        assertEquals(ReminderKind.MONTHLY_REVIEW, d.show)
        assertEquals(at("2026-07-01T09:00"), d.state.monthlySlotShownMillis)
        assertNull(ReminderPlanner.decide(s, ReminderState(), at("2026-07-05T09:00"), zone, null).show)
        assertNull(ReminderPlanner.decide(s, d.state, at("2026-07-03T09:00") + day, zone, null).show)
    }

    @Test fun repeatedDismissalsPauseThatKindForFourWeeks() {
        val now = at("2026-06-07T10:30")
        val once = ReminderPlanner.onDismissed(ReminderState(), ReminderKind.WEEKLY_SWIPE, now)
        assertEquals(1, once.dismissals[ReminderKind.WEEKLY_SWIPE])
        val twice = ReminderPlanner.onDismissed(once, ReminderKind.WEEKLY_SWIPE, now)
        assertEquals(now + ReminderPlanner.PAUSE_MILLIS, twice.pausedUntilMillis[ReminderKind.WEEKLY_SWIPE])
        // Paused: next Sunday's slot is skipped.
        assertNull(ReminderPlanner.decide(weekly, twice, at("2026-06-14T10:30"), zone, null).show)
        // After the pause it resumes.
        assertEquals(ReminderKind.WEEKLY_SWIPE, ReminderPlanner.decide(weekly, twice, at("2026-07-12T10:30"), zone, null).show)
    }

    @Test fun openingAReminderEndsTheDismissalStreak() {
        val once = ReminderPlanner.onDismissed(ReminderState(), ReminderKind.WEEKLY_SWIPE, 0)
        val opened = ReminderPlanner.onOpened(once, ReminderKind.WEEKLY_SWIPE)
        assertNull(opened.dismissals[ReminderKind.WEEKLY_SWIPE])
        // A single later dismissal does not pause.
        assertTrue(ReminderPlanner.onDismissed(opened, ReminderKind.WEEKLY_SWIPE, 0).pausedUntilMillis.isEmpty())
    }

    @Test fun turningAKindOnAgainLiftsItsPause() {
        val paused = ReminderState(pausedUntilMillis = mapOf(ReminderKind.WEEKLY_SWIPE to Long.MAX_VALUE))
        val turnedOn = ReminderSettingsChange.turnedOn(ReminderSettings(), weekly)
        assertEquals(listOf(ReminderKind.WEEKLY_SWIPE), turnedOn)
        val state = turnedOn.fold(paused, ReminderPlanner::onReenabled)
        assertTrue(state.pausedUntilMillis.isEmpty())
    }

    @Test fun weeklySlotHonoursDstChanges() {
        // Sunday 2026-03-29 is the spring-forward day in Berlin; a 10:00 slot is still 10:00 local.
        val slot = ReminderPlanner.weeklySlot(weekly, at("2026-03-29T12:00"), zone)
        assertEquals(at("2026-03-29T10:00"), slot)
        // A 02:30 slot on that day does not exist locally; it resolves to 03:30 and still fires once.
        val early = weekly.copy(minuteOfDay = 2 * 60 + 30)
        val s = ReminderPlanner.weeklySlot(early, at("2026-03-29T05:00"), zone)
        assertEquals(at("2026-03-29T03:30"), s)
    }

    @Test fun statesSurviveTheirJsonRoundTrip() {
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        val state = ReminderState(
            lastShownAtMillis = 5,
            lowStorageArmed = false,
            dismissals = mapOf(ReminderKind.MONTHLY_REVIEW to 1),
            pausedUntilMillis = mapOf(ReminderKind.WEEKLY_SWIPE to 9),
        )
        assertEquals(state, json.decodeFromString(ReminderState.serializer(), json.encodeToString(ReminderState.serializer(), state)))
        val settings = weekly.copy(lowStorageEnabled = true)
        assertEquals(settings, json.decodeFromString(ReminderSettings.serializer(), json.encodeToString(ReminderSettings.serializer(), settings)))
    }
}
