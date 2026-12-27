package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckListOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckRowsTest {
    private fun deck(id: DeckId, left: Int = 5) = DeckEntry(id, 10, 100, left)

    private val decks = DeckPickerUiState(
        builtIns = listOf(DeckId.All, DeckId.Screenshots, DeckId.Videos).map { deck(it) },
        folders = listOf(deck(DeckId.Folder(1)), deck(DeckId.Folder(2))),
        months = listOf(deck(DeckId.Month(2024, 5)), deck(DeckId.Month(2024, 4), left = 0), deck(DeckId.Month(2023, 1))),
    )

    private fun arranged(vararg pinned: DeckId, hide: Boolean = false) =
        DeckArranger.arrange(decks, "", DeckListOptions(hideFinished = hide, pinned = pinned.map { it.key }), { it.id.key })

    private fun rows(arranged: ArrangedDecks, searching: Boolean = false) =
        DeckRows.of(arranged, tileColumns = 2, monthColumns = 3, searching = searching, canStartRound = true)

    @Test fun orderAndJumpTargets() {
        val rows = rows(arranged())
        assertEquals(listOf(DeckListRow.Continue, DeckListRow.Round, DeckListRow.Header(DeckSection.QUICK)), rows.take(3))
        assertEquals(listOf(2, 1), rows.filterIsInstance<DeckListRow.Tiles>().map { it.decks.size })
        val jumps = DeckRows.jumps(rows)
        assertEquals(listOf(DeckSection.QUICK, DeckSection.FOLDERS, DeckSection.MONTHS), jumps.map { it.first })
        jumps.forEach { (section, index) -> assertEquals(DeckListRow.Header(section), rows[index]) }
        assertNull(DeckRows.sectionAt(jumps, 0))
        assertEquals(DeckSection.QUICK, DeckRows.sectionAt(jumps, 3))
        assertEquals(DeckSection.MONTHS, DeckRows.sectionAt(jumps, rows.lastIndex))
        assertEquals("every row has its own key", rows.size, rows.map { it.key }.toSet().size)
    }

    @Test fun pinnedDecksMoveToTheTopInTheOrderTheyWerePinned() {
        val out = arranged(DeckId.Folder(2), DeckId.Videos)
        assertEquals(listOf(DeckId.Folder(2), DeckId.Videos), out.pinned.map { it.id })
        val all = out.builtIns + out.folders + out.months.flatMap { it.months }
        assertTrue("listed once", all.none { it.id == DeckId.Folder(2) || it.id == DeckId.Videos })
        val rows = rows(out)
        assertEquals(DeckSection.PINNED, DeckRows.jumps(rows).first().first)
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
    }

    @Test fun pinsOfDecksThatAreGoneAreIgnored() {
        assertTrue(arranged(DeckId.Folder(99)).pinned.isEmpty())
    }

    @Test fun searchingListsOnlyDecks() {
        val rows = rows(arranged(), searching = true)
        assertTrue(DeckListRow.Continue !in rows && DeckListRow.Round !in rows)
    }

    @Test fun oneColumnWithVeryLargeText() {
        assertEquals(2, tileColumns(360f, 1f))
        assertEquals(1, tileColumns(360f, 2f))
        assertEquals(1, tileColumns(100f, 1f))
        assertEquals(5, tileColumns(2000f, 1f))
    }
}
