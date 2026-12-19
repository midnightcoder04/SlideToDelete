package app.slidetodelete.data.browse

import app.slidetodelete.data.db.SchemaDb
import app.slidetodelete.data.swipe.DeckOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class SelectionTest {

    // --- pure semantics ---------------------------------------------------------------------------

    @Test fun explicitSelectionTogglesAndCounts() {
        var s = Selection.None
        assertFalse(s.active)
        s = s.toggle(1, 10).toggle(2, 20).toggle(3, 30).toggle(2, 20)
        assertTrue(s.active)
        assertTrue(s.isSelected(1) && s.isSelected(3) && !s.isSelected(2))
        assertEquals(2, s.count(matchingCount = 1_000))
        assertEquals(40L, s.bytes(matchingBytes = 99_999))
        assertEquals(Selection.None, s.toggle(1, 10).toggle(3, 30))
    }

    @Test fun selectAllIsRelativeToTheFilter() {
        val s = Selection.All.with(mapOf(5L to 50L, 6L to 60L), selected = false)
        assertTrue(s.active)
        assertFalse(s.isSelected(5))
        assertTrue(s.isSelected(12345)) // anything else the filter matches
        assertEquals(98, s.count(matchingCount = 100))
        assertEquals(890L, s.bytes(matchingBytes = 1_000))
        // Reselecting an excluded item shrinks the exclusions.
        assertEquals(Selection.AllExcept(mapOf(6L to 60L)), s.with(mapOf(5L to 50L), selected = true))
        // Never negative, even if the summary lags behind.
        assertEquals(0, s.count(matchingCount = 1))
        assertEquals(0L, s.bytes(matchingBytes = 10))
    }

    @Test fun invertFlipsBetweenTheTwoForms() {
        val only = Selection.Only(mapOf(1L to 10L, 2L to 20L))
        val inverted = only.invert()
        assertEquals(Selection.AllExcept(mapOf(1L to 10L, 2L to 20L)), inverted)
        assertEquals(only, inverted.invert())
        assertEquals(Selection.All, Selection.None.invert())
        assertEquals(Selection.None, Selection.All.invert())
        // Inverting a full selection of N gives N - k selected.
        assertEquals(8, inverted.count(matchingCount = 10))
    }

    @Test fun dragRangeAppliesToTheStartSnapshot() {
        // Drag-to-select recomputes from the selection at drag start, so shrinking the range un-selects again.
        val start = Selection.Only(mapOf(9L to 90L))
        val wide = start.with(mapOf(1L to 1L, 2L to 2L, 3L to 3L), selected = true)
        val narrow = start.with(mapOf(1L to 1L), selected = true)
        assertEquals(setOf(1L, 2L, 3L, 9L), (wide as Selection.Only).items.keys)
        assertEquals(setOf(1L, 9L), (narrow as Selection.Only).items.keys)
        // Dragging from a selected item deselects the range.
        val all = Selection.All
        assertEquals(Selection.AllExcept(mapOf(1L to 1L, 2L to 2L)), all.with(mapOf(1L to 1L, 2L to 2L), selected = false))
    }

    // --- resolved against the database ------------------------------------------------------------

    private val db = SchemaDb(12)
    private val now = Instant.parse("2025-06-15T12:00:00Z")

    @After fun tearDown() = db.close()

    private fun setUpLibrary(): FilterSpec {
        db.media(1, size = 100, bucketId = 1)
        db.media(2, size = 200, bucketId = 2)
        db.media(3, size = 300, bucketId = 2)
        db.media(4, size = 400, bucketId = 2)
        db.media(5, size = 500, bucketId = 2)
        db.media(6, size = 600, bucketId = 3)
        return FilterSpec(bucketIds = setOf(2))
    }

    private fun matchingIds(spec: FilterSpec, order: DeckOrder = DeckOrder.LARGEST) =
        db.longs(BrowseQueryBuilder.matchingIds(spec.toMediaFilter(now, ZoneOffset.UTC), order))

    private fun summary(spec: FilterSpec) =
        db.query(BrowseQueryBuilder.summary(spec.toMediaFilter(now, ZoneOffset.UTC))) { getLong(0).toInt() to getLong(1) }.single()

    private fun sizeOf(ids: List<Long>) = ids.sumOf { it * 100 }

    @Test fun selectAllResolvesToEverythingTheFilterMatches() {
        val spec = setUpLibrary()
        val ids = Selection.All.resolve(matchingIds(spec))
        assertEquals(listOf(5L, 4L, 3L, 2L), ids) // display order, folder 2 only
        val (count, bytes) = summary(spec)
        assertEquals(ids.size, Selection.All.count(count))
        assertEquals(sizeOf(ids), Selection.All.bytes(bytes))
    }

    @Test fun selectAllMinusExclusionsAndInvert() {
        val spec = setUpLibrary()
        val (count, bytes) = summary(spec)
        val s = Selection.All.toggle(3, 300).toggle(5, 500)
        val ids = s.resolve(matchingIds(spec))
        assertEquals(listOf(4L, 2L), ids)
        assertEquals(ids.size, s.count(count))
        assertEquals(sizeOf(ids), s.bytes(bytes))

        val inverted = s.invert()
        val invertedIds = inverted.resolve(matchingIds(spec))
        assertEquals(setOf(3L, 5L), invertedIds.toSet())
        assertEquals(invertedIds.size, inverted.count(count))
        assertEquals(sizeOf(invertedIds), inverted.bytes(bytes))
        // Together they cover the filter exactly once.
        assertEquals(matchingIds(spec).toSet(), (ids + invertedIds).toSet())
        assertEquals(count, ids.size + invertedIds.size)
    }

    @Test fun invertOfAnExplicitSelectionUsesTheFilterNotTheLibrary() {
        val spec = setUpLibrary()
        val s = Selection.Only(mapOf(2L to 200L)).invert()
        assertEquals(listOf(5L, 4L, 3L), s.resolve(matchingIds(spec)))
    }

    @Test fun selectAllFollowsTheLiveFilterResult() {
        val spec = setUpLibrary()
        val s = Selection.All.toggle(4, 400)
        db.media(7, size = 700, bucketId = 2) // indexed after the selection was made
        assertEquals(listOf(7L, 5L, 3L, 2L), s.resolve(matchingIds(spec)))
    }
}
