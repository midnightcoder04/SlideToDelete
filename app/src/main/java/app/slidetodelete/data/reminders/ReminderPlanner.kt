package app.slidetodelete.data.reminders

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/** Persisted by name: never rename. */
enum class ReminderKind { LOW_STORAGE, WEEKLY_SWIPE, MONTHLY_REVIEW }

/** User choices. Every reminder is off by default. */
@Serializable
data class ReminderSettings(
    val lowStorageEnabled: Boolean = false,
    val lowStorageThresholdBytes: Long = DEFAULT_THRESHOLD_BYTES,
    val weeklyEnabled: Boolean = false,
    /** ISO day of week, 1 = Monday .. 7 = Sunday. */
    val weeklyDay: Int = DayOfWeek.SUNDAY.value,
    /** Local time of day for the weekly and monthly reminders, minutes after midnight. */
    val minuteOfDay: Int = 10 * 60,
    val monthlyEnabled: Boolean = false,
    /** When each scheduled reminder was (re)enabled; slots before this never fire. */
    val weeklyEnabledAtMillis: Long = 0L,
    val monthlyEnabledAtMillis: Long = 0L,
) {
    val anyEnabled: Boolean get() = lowStorageEnabled || weeklyEnabled || monthlyEnabled

    companion object {
        const val DEFAULT_THRESHOLD_BYTES = 5_000_000_000L
        val THRESHOLD_PRESETS: List<Long> = listOf(2_000_000_000L, 5_000_000_000L, 10_000_000_000L, 20_000_000_000L)
    }
}

/** Bookkeeping that keeps reminders rare. Persisted as JSON in preferences. */
@Serializable
data class ReminderState(
    /** Last time any reminder was shown. */
    val lastShownAtMillis: Long? = null,
    /** False after a low-storage reminder, until free space has recovered above the threshold (plus margin). */
    val lowStorageArmed: Boolean = true,
    /** The weekly / monthly slot (epoch millis) that was already shown. */
    val weeklySlotShownMillis: Long? = null,
    val monthlySlotShownMillis: Long? = null,
    /** Dismissals in a row per kind (swiped away without opening), reset by opening one. */
    val dismissals: Map<ReminderKind, Int> = emptyMap(),
    /** A kind dismissed [ReminderPlanner.DISMISSALS_TO_PAUSE] times in a row is quiet until this time. */
    val pausedUntilMillis: Map<ReminderKind, Long> = emptyMap(),
)

data class ReminderDecision(
    /** The reminder to post now, or null. */
    val show: ReminderKind?,
    val state: ReminderState,
)

/**
 * Decides, each time the periodic check runs, whether to post a reminder. Pure: the clock, the zone and the free
 * space are passed in.
 *
 * Rules that keep it from nagging:
 * - At most one reminder of any kind in [MIN_GAP_MILLIS] (a day).
 * - Low storage fires once per low episode: it re-arms only after free space is back above threshold + 10 %.
 * - Weekly fires only within [WEEKLY_WINDOW_MILLIS] after its slot (a missed slot is skipped, not shown late);
 *   monthly within [MONTHLY_WINDOW_MILLIS] after the 1st of the month.
 * - Dismissing the same kind [DISMISSALS_TO_PAUSE] times in a row pauses that kind for [PAUSE_MILLIS].
 * Priority when several are due: low storage, weekly, monthly.
 */
object ReminderPlanner {
    const val MIN_GAP_MILLIS = 24L * 60 * 60 * 1000
    const val WEEKLY_WINDOW_MILLIS = 12L * 60 * 60 * 1000
    const val MONTHLY_WINDOW_MILLIS = 3L * 24 * 60 * 60 * 1000
    const val DISMISSALS_TO_PAUSE = 2
    const val PAUSE_MILLIS = 28L * 24 * 60 * 60 * 1000

    /** Free space must exceed threshold by this factor before the low-storage reminder can fire again. */
    private const val REARM_FACTOR = 1.1

    fun decide(
        settings: ReminderSettings,
        state: ReminderState,
        nowMillis: Long,
        zone: ZoneId,
        freeBytes: Long?,
    ): ReminderDecision {
        var next = state
        // Re-arm the low-storage reminder once space has recovered, whether or not it is enabled right now.
        if (freeBytes != null && !next.lowStorageArmed && freeBytes >= settings.lowStorageThresholdBytes * REARM_FACTOR) {
            next = next.copy(lowStorageArmed = true)
        }
        val last = next.lastShownAtMillis
        if (last != null && nowMillis - last in 0 until MIN_GAP_MILLIS) return ReminderDecision(null, next)

        fun paused(kind: ReminderKind) = (next.pausedUntilMillis[kind] ?: Long.MIN_VALUE) > nowMillis

        if (settings.lowStorageEnabled && freeBytes != null && next.lowStorageArmed &&
            freeBytes < settings.lowStorageThresholdBytes && !paused(ReminderKind.LOW_STORAGE)
        ) {
            return ReminderDecision(ReminderKind.LOW_STORAGE, next.copy(lastShownAtMillis = nowMillis, lowStorageArmed = false))
        }
        if (settings.weeklyEnabled && !paused(ReminderKind.WEEKLY_SWIPE)) {
            val slot = weeklySlot(settings, nowMillis, zone)
            if (due(slot, nowMillis, WEEKLY_WINDOW_MILLIS, settings.weeklyEnabledAtMillis, next.weeklySlotShownMillis)) {
                return ReminderDecision(ReminderKind.WEEKLY_SWIPE, next.copy(lastShownAtMillis = nowMillis, weeklySlotShownMillis = slot))
            }
        }
        if (settings.monthlyEnabled && !paused(ReminderKind.MONTHLY_REVIEW)) {
            val slot = monthlySlot(settings, nowMillis, zone)
            if (due(slot, nowMillis, MONTHLY_WINDOW_MILLIS, settings.monthlyEnabledAtMillis, next.monthlySlotShownMillis)) {
                return ReminderDecision(ReminderKind.MONTHLY_REVIEW, next.copy(lastShownAtMillis = nowMillis, monthlySlotShownMillis = slot))
            }
        }
        return ReminderDecision(null, next)
    }

    /** The user swiped a reminder away. */
    fun onDismissed(state: ReminderState, kind: ReminderKind, nowMillis: Long): ReminderState {
        val count = (state.dismissals[kind] ?: 0) + 1
        return if (count >= DISMISSALS_TO_PAUSE) {
            state.copy(dismissals = state.dismissals - kind, pausedUntilMillis = state.pausedUntilMillis + (kind to nowMillis + PAUSE_MILLIS))
        } else {
            state.copy(dismissals = state.dismissals + (kind to count))
        }
    }

    /** The user tapped a reminder: it was wanted, so the dismissal streak ends. */
    fun onOpened(state: ReminderState, kind: ReminderKind): ReminderState =
        state.copy(dismissals = state.dismissals - kind)

    /** Turning a kind on again (or changing it) lifts its pause. */
    fun onReenabled(state: ReminderState, kind: ReminderKind): ReminderState =
        state.copy(dismissals = state.dismissals - kind, pausedUntilMillis = state.pausedUntilMillis - kind)

    /** The latest weekly slot at or before [nowMillis]: the chosen weekday at the chosen local time. */
    fun weeklySlot(settings: ReminderSettings, nowMillis: Long, zone: ZoneId): Long {
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val day = DayOfWeek.of(settings.weeklyDay.coerceIn(1, 7))
        val date = now.toLocalDate().with(TemporalAdjusters.previousOrSame(day))
        val candidate = at(date, settings.minuteOfDay, zone)
        return (if (candidate.isAfter(now)) at(date.minusWeeks(1), settings.minuteOfDay, zone) else candidate).toInstant().toEpochMilli()
    }

    /** The latest monthly slot at or before [nowMillis]: the 1st of the month at the chosen local time. */
    fun monthlySlot(settings: ReminderSettings, nowMillis: Long, zone: ZoneId): Long {
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val first = now.toLocalDate().withDayOfMonth(1)
        val candidate = at(first, settings.minuteOfDay, zone)
        return (if (candidate.isAfter(now)) at(first.minusMonths(1), settings.minuteOfDay, zone) else candidate).toInstant().toEpochMilli()
    }

    private fun due(slot: Long, now: Long, window: Long, enabledAt: Long, shownSlot: Long?): Boolean =
        now - slot in 0..window && slot >= enabledAt && (shownSlot == null || slot > shownSlot)

    /** Local date + time in [zone]; a time skipped by a DST jump resolves to the later offset (ZonedDateTime rules). */
    private fun at(date: LocalDate, minuteOfDay: Int, zone: ZoneId): ZonedDateTime {
        val m = minuteOfDay.coerceIn(0, 24 * 60 - 1)
        return ZonedDateTime.of(date, LocalTime.of(m / 60, m % 60), zone)
    }
}

/** Bookkeeping when the user edits reminder settings. Pure. */
object ReminderSettingsChange {
    /**
     * Stamps [ReminderSettings.weeklyEnabledAtMillis] / [ReminderSettings.monthlyEnabledAtMillis] when a scheduled
     * reminder is turned on or its timing changes, so a slot that already passed never fires right away.
     */
    fun apply(old: ReminderSettings, new: ReminderSettings, nowMillis: Long): ReminderSettings {
        val weeklyRestart = new.weeklyEnabled && (!old.weeklyEnabled || new.weeklyDay != old.weeklyDay || new.minuteOfDay != old.minuteOfDay)
        val monthlyRestart = new.monthlyEnabled && (!old.monthlyEnabled || new.minuteOfDay != old.minuteOfDay)
        return new.copy(
            weeklyEnabledAtMillis = if (weeklyRestart) nowMillis else new.weeklyEnabledAtMillis,
            monthlyEnabledAtMillis = if (monthlyRestart) nowMillis else new.monthlyEnabledAtMillis,
        )
    }

    /** Kinds switched from off to on; their dismissal pause is lifted. */
    fun turnedOn(old: ReminderSettings, new: ReminderSettings): List<ReminderKind> = buildList {
        if (new.lowStorageEnabled && !old.lowStorageEnabled) add(ReminderKind.LOW_STORAGE)
        if (new.weeklyEnabled && !old.weeklyEnabled) add(ReminderKind.WEEKLY_SWIPE)
        if (new.monthlyEnabled && !old.monthlyEnabled) add(ReminderKind.MONTHLY_REVIEW)
    }
}
