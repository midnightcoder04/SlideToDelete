package app.slidetodelete.data.smart

import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanupGroupsTest {
    private fun item(id: Long, kept: Boolean = false, protected: Boolean = false) = SmartItem(
        MediaItem(id, MediaType.IMAGE, "content://x/$id", "f$id.jpg", 100, 1L, 1, 1, 1, "b", "DCIM/", "image/jpeg", 10, 10, null),
        isKept = kept,
        isProtected = protected,
    )

    private fun group(key: String, vararg ids: Long, exact: Boolean = false) = CleanupGroup(key, ids.map { item(it) }, ids.first(), exact)

    // --- Marks ---

    @Test fun everythingButTheSuggestedOneIsMarkedAtFirst() {
        assertEquals(setOf(2L, 3L), group("a", 1, 2, 3).defaultMarks)
    }

    @Test fun keptAndProtectedPhotosAreNeverMarked() {
        val g = CleanupGroup("a", listOf(item(1), item(2, kept = true), item(3, protected = true), item(4)), 1, exact = false)
        assertEquals(setOf(4L), g.defaultMarks)
        assertNull(g.toggled(emptySet(), 2))
        assertNull(g.toggled(emptySet(), 3))
        assertEquals(setOf(1L, 4L), g.safeMarks(setOf(1, 2, 3, 4)))
    }

    @Test fun oneIdenticalCopyAlwaysStays() {
        val g = group("a", 1, 2, 3, exact = true)
        assertNull(g.toggled(setOf(2, 3), 1))
        assertEquals(setOf(2L, 3L), g.safeMarks(setOf(1, 2, 3)))
        // Unmarking another copy first makes room to mark the suggested one.
        val freed = g.toggled(setOf(2, 3), 2)!!
        assertEquals(setOf(3L, 1L), g.toggled(freed, 1))
        // Similar photos are different pictures: all of them may go.
        assertEquals(setOf(1L, 2L), group("b", 1, 2).toggled(setOf(2), 1))
    }

    // --- Going through the groups ---

    private val a = group("a", 1, 2)
    private val b = group("b", 3, 4)
    private val c = group("c", 5, 6)
    private fun deleted(group: CleanupGroup, vararg ids: Long) = GroupStep(group, GroupStep.Kind.DELETED, ids.toList())

    @Test fun stepsMoveOnAndCount() {
        var q = GroupQueue().updated(listOf(a, b, c))
        assertEquals(1 to 3, q.position to q.total)
        q = q.stepped(deleted(a, 2))
        assertEquals("b", q.current?.key)
        assertEquals(2 to 3, q.position to q.total)
    }

    @Test fun oldResultsDoNotBringADecidedGroupBack() {
        val q = GroupQueue().updated(listOf(a, b)).stepped(deleted(a, 2)).updated(listOf(a, b))
        assertEquals(listOf("b"), q.waiting.map { it.key })
    }

    @Test fun whatIsLeftOfADecidedGroupIsNotAskedAgain() {
        val big = group("7", 7, 8, 9, 10)
        val q = GroupQueue().updated(listOf(big, b)).stepped(deleted(big, 7, 8)).updated(listOf(group("9", 9, 10), b))
        assertEquals(listOf("b"), q.waiting.map { it.key })
    }

    @Test fun newResultsDoNotMoveTheGroupOnScreen() {
        val q = GroupQueue().updated(listOf(b)).updated(listOf(a, b, c))
        assertEquals(listOf("b", "a", "c"), q.waiting.map { it.key })
    }

    @Test fun aGroupThatChangedKeepsItsPlace() {
        val q = GroupQueue().updated(listOf(group("1", 1, 2, 3), c)).updated(listOf(c, group("2", 2, 3)))
        assertEquals(listOf("2", "c"), q.waiting.map { it.key })
    }

    @Test fun undoBringsTheGroupBackBeforeTheResultsDo() {
        val changed = GroupQueue().updated(listOf(a, b)).withMarks(a, setOf(1))
        var q = changed.stepped(deleted(a, 1)).undone()
        assertEquals("a", q.current?.key)
        assertEquals(setOf(1L), q.marksOf(a))
        // The results still miss it for a moment, then have it again.
        q = q.updated(listOf(b))
        assertEquals(listOf("a", "b"), q.waiting.map { it.key })
        q = q.updated(listOf(b, a))
        assertEquals(listOf("a", "b"), q.waiting.map { it.key })
        // From here on it is a group like any other: gone from the results is gone.
        assertEquals(listOf("b"), q.updated(listOf(b)).waiting.map { it.key })
    }

    @Test fun undoneGroupReplacesItsLeftovers() {
        val big = group("1", 1, 2, 3, 4)
        val q = GroupQueue().updated(listOf(big, b)).stepped(deleted(big, 1, 2)).undone().updated(listOf(group("3x", 3, 4), group("5", 5, 6)))
        assertEquals(listOf("1", "5"), q.waiting.map { it.key })
    }

    @Test fun skippedGroupsCanComeBack() {
        val q = GroupQueue().updated(listOf(a, b)).stepped(GroupStep(a, GroupStep.Kind.SKIPPED)).stepped(deleted(b, 4))
        assertNull(q.current)
        assertEquals(1, q.skipped)
        val again = q.withSkippedAgain()
        assertEquals("a", again.current?.key)
        assertEquals(2 to 2, again.position to again.total)
    }

    @Test fun fullyKeptGroupsAreLeftOut() {
        val kept = CleanupGroup("k", listOf(item(1, kept = true), item(2, kept = true)), 1, exact = false)
        assertTrue(GroupQueue().updated(listOf(kept)).waiting.isEmpty())
    }

    // --- Comparing ---

    private fun next(o: CompareRun.Outcome) = (o as CompareRun.Outcome.Next).run
    private fun losers(o: CompareRun.Outcome) = (o as CompareRun.Outcome.Done).losers

    @Test fun theWinnerStaysOnItsSideAndMeetsTheNext() {
        val start = CompareRun.of(CleanupGroup("g", listOf(1L, 2, 3, 4).map { item(it) }, 3, exact = false))!!
        assertEquals(3L to 1L, start.left.id to start.right.id)
        assertEquals(1 to 3, start.round to start.rounds)
        val second = next(start.choose(1))
        assertEquals(2L to 1L, second.left.id to second.right.id)
        val third = next(second.choose(1))
        assertEquals(4L to 1L, third.left.id to third.right.id)
        assertEquals(3 to 3, third.round to third.rounds)
        assertEquals(setOf(3L, 2L, 4L), losers(third.choose(1)))
    }

    @Test fun keepBothAndUndo() {
        val start = CompareRun.of(group("g", 1, 2, 3))!!
        assertFalse(start.canUndo)
        val second = next(start.keepBoth())
        assertEquals(1L to 3L, second.left.id to second.right.id)
        assertEquals(start, second.undone())
        assertEquals(setOf(3L), losers(second.choose(1)))
    }

    @Test fun aProtectedLoserStaysOffTheList() {
        val g = CleanupGroup("g", listOf(item(1), item(2, protected = true)), 1, exact = true)
        assertEquals(emptySet<Long>(), losers(CompareRun.of(g)!!.choose(1)))
    }
}
