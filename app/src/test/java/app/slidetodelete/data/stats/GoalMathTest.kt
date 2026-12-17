package app.slidetodelete.data.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalMathTest {
    private val gb = 1_000_000_000L

    @Test fun goalSetMidHistoryCountsOnlyLaterSpace() {
        // 7 GB were freed before the goal existed; none of it counts.
        val goal = GoalMath.newGoal(targetBytes = 5 * gb, lifetimeBytes = 7 * gb, nowMillis = 100)
        assertEquals(7 * gb, goal.baselineBytes)
        val atStart = GoalMath.progress(goal, lifetimeBytes = 7 * gb)
        assertEquals(0L, atStart.freedBytes)
        assertEquals(0f, atStart.fraction)
        assertFalse(atStart.complete)

        val later = GoalMath.progress(goal, lifetimeBytes = 9 * gb)
        assertEquals(2 * gb, later.freedBytes)
        assertEquals(0.4f, later.fraction, 1e-6f)
        assertEquals(3 * gb, later.remainingBytes)
    }

    @Test fun completesExactlyAtTargetAndClampsBeyond() {
        val goal = GoalMath.newGoal(2 * gb, lifetimeBytes = 0, nowMillis = 0)
        assertFalse(GoalMath.progress(goal, 2 * gb - 1).complete)
        val done = GoalMath.progress(goal, 2 * gb)
        assertTrue(done.complete)
        assertEquals(1f, done.fraction)
        val over = GoalMath.progress(goal, 3 * gb)
        assertTrue(over.complete)
        assertEquals(1f, over.fraction)
        assertEquals(0L, over.remainingBytes)
    }

    @Test fun newGoalAfterCompletionStartsFromCurrentTotal() {
        val first = GoalMath.newGoal(1 * gb, lifetimeBytes = 0, nowMillis = 0)
        assertTrue(GoalMath.progress(first, 1 * gb).complete)
        val second = GoalMath.newGoal(1 * gb, lifetimeBytes = 1 * gb, nowMillis = 10)
        assertEquals(0L, GoalMath.progress(second, 1 * gb).freedBytes)
        assertFalse(second.celebrated)
    }

    @Test fun totalsResetBelowBaselineNeverGoNegative() {
        val goal = GoalMath.newGoal(1 * gb, lifetimeBytes = 5 * gb, nowMillis = 0)
        // Lifetime total cleared (reset app data) while a goal survived somehow: progress is zero, not negative.
        val p = GoalMath.progress(goal, lifetimeBytes = 0)
        assertEquals(0L, p.freedBytes)
        assertEquals(0f, p.fraction)
    }

    @Test fun parsesCustomGigabytes() {
        assertEquals(3 * gb, GoalMath.parseGigabytes("3"))
        assertEquals(2_500_000_000L, GoalMath.parseGigabytes("2.5"))
        assertEquals(2_500_000_000L, GoalMath.parseGigabytes(" 2,5 "))
        assertNull(GoalMath.parseGigabytes("0"))
        assertNull(GoalMath.parseGigabytes("-1"))
        assertNull(GoalMath.parseGigabytes("abc"))
        assertNull(GoalMath.parseGigabytes("5000"))
        assertNull(GoalMath.parseGigabytes("NaN"))
    }
}
