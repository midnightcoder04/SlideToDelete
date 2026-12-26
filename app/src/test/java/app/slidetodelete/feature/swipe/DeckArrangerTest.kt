package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckListOptions
import app.slidetodelete.data.swipe.DeckSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DeckArrangerTest {
    private fun folder(id: Long, name: String, bytes: Long, left: Int, added: Long) =
        DeckEntry(DeckId.Folder(id), 10, bytes, left, label = name, latestAddedSeconds = added)

    private fun month(year: Int, month: Int, bytes: Long, left: Int) = DeckEntry(DeckId.Month(year, month), 10, bytes, left)

    private val decks = DeckPickerUiState(
        builtIns = listOf(DeckEntry(DeckId.All, 40, 900, 9)),
        folders = listOf(folder(1, "Camera", 500, 0, 5), folder(2, "Café trip", 300, 7, 9), folder(3, "beach", 100, 2, 7)),
        months = listOf(month(2024, 5, 10, 3), month(2024, 2, 40, 0), month(2023, 12, 20, 6)),
    )

    private fun title(entry: DeckEntry) = when (val id = entry.id) {
        is DeckId.Month -> formatMonth(java.time.YearMonth.of(id.year, id.month), java.util.Locale.ENGLISH)
        is DeckId.Folder -> entry.label.orEmpty()
        else -> "All photos and videos"
    }

    private fun arrange(query: String = "", sort: DeckSort = DeckSort.DEFAULT, hide: Boolean = false) =
        DeckArranger.arrange(decks, query, DeckListOptions(sort, hide), ::title)

    private fun folders(sort: DeckSort) = arrange(sort = sort).folders.map { (it.id as DeckId.Folder).bucketId }
    private fun months(sort: DeckSort) = arrange(sort = sort).months.flatMap { it.months }.map { (it.id as DeckId.Month).key }

    @Test fun defaultKeepsTheOrderAndGroupsMonthsByYear() {
        val out = arrange()
        assertEquals(decks.folders, out.folders)
        assertEquals(listOf(2024, 2023), out.months.map { it.year })
        assertEquals(listOf(1 to 2, 0 to 1), out.months.map { it.done to it.total })
        assertEquals(1 to 3, out.monthsDone to out.monthsTotal)
    }

    @Test fun sorts() {
        assertEquals(listOf(2L, 3L, 1L), folders(DeckSort.DATE))
        assertEquals(listOf(3L, 2L, 1L), folders(DeckSort.NAME)) // Beach, Café, Camera
        assertEquals(listOf(1L, 2L, 3L), folders(DeckSort.SIZE))
        assertEquals(listOf(2L, 3L, 1L), folders(DeckSort.LEFT))
        assertEquals(listOf("month:2024-05", "month:2024-02", "month:2023-12"), months(DeckSort.DATE))
        assertEquals(listOf("month:2024-02", "month:2023-12", "month:2024-05"), months(DeckSort.SIZE))
        assertEquals(listOf("month:2023-12", "month:2024-05", "month:2024-02"), months(DeckSort.LEFT))
        assertEquals(listOf<Int?>(null), arrange(sort = DeckSort.SIZE).months.map { it.year })
    }

    @Test fun searchIgnoresCaseAccentsAndWordOrder() {
        assertEquals(listOf(2L), arrange("CAFE").folders.map { (it.id as DeckId.Folder).bucketId })
        assertEquals(listOf(DeckId.Month(2024, 5)), arrange("2024 may").months.single().months.map { it.id })
        assertTrue(arrange("2024 may").builtIns.isEmpty())
        assertTrue(arrange("nothing like it").isEmpty)
    }

    @Test fun hidingFinishedDecksKeepsTheCounts() {
        val out = arrange(hide = true)
        assertEquals(listOf(2L, 3L), out.folders.map { (it.id as DeckId.Folder).bucketId })
        assertEquals(listOf(1, 1), out.months.map { it.months.size })
        assertEquals(1 to 2, out.months.first().let { it.done to it.total })
        assertEquals(1 to 3, out.monthsDone to out.monthsTotal)
    }

    @Test fun surpriseIsAnyUnfinishedDeckButNotAFixedOne() {
        val picked = (0..200).mapNotNull { SurpriseDeck.pick(decks, Random(it))?.id }.toSet()
        assertEquals(setOf(DeckId.Folder(2), DeckId.Folder(3), DeckId.Month(2024, 5), DeckId.Month(2023, 12)), picked)
        assertNull(SurpriseDeck.pick(DeckPickerUiState(builtIns = decks.builtIns)))
    }

    @Test fun unknownSortFallsBackToTheDefault() {
        DeckSort.entries.forEach { assertEquals(it, DeckSort.fromKey(it.key)) }
        assertEquals(DeckSort.DEFAULT, DeckSort.fromKey("newer"))
        assertEquals(DeckSort.DEFAULT, DeckSort.fromKey(null))
    }

    @Test fun fewerColumnsAtLargeText() {
        assertEquals(3, monthColumns(328f, 1f))
        assertEquals(2, monthColumns(328f, 1.5f))
        assertEquals(2, monthColumns(328f, 2f))
        assertEquals(7, monthColumns(800f, 1f))
    }
}
