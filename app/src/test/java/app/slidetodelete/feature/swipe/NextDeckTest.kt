package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.DeckId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextDeckTest {
    private fun deck(id: DeckId, left: Int) = DeckEntry(id, itemCount = 10, totalBytes = 100L, undecidedCount = left)

    private val march = DeckId.Month(2026, 3)
    private val february = DeckId.Month(2026, 2)
    private val january = DeckId.Month(2026, 1)

    @Test fun aMonthIsFollowedByTheNextOlderOneWithSomethingLeft() {
        val decks = DeckPickerUiState(
            builtIns = listOf(deck(DeckId.All, 9)),
            months = listOf(deck(march, 3), deck(february, 0), deck(january, 6)),
        )
        assertEquals(january, NextDeck.pick(march, decks)?.id)
        // Nothing older: start over from the newest.
        assertEquals(march, NextDeck.pick(january, decks)?.id)
    }

    @Test fun aFolderIsFollowedByTheNextFolder() {
        val decks = DeckPickerUiState(folders = listOf(deck(DeckId.Folder(1), 1), deck(DeckId.Folder(2), 0), deck(DeckId.Folder(3), 4)))
        assertEquals(DeckId.Folder(3), NextDeck.pick(DeckId.Folder(2), decks)?.id)
    }

    @Test fun otherwiseTheFirstOtherDeckWithSomethingLeft() {
        val decks = DeckPickerUiState(
            builtIns = listOf(deck(DeckId.All, 5), deck(DeckId.Screenshots, 0), deck(DeckId.Videos, 2)),
            months = listOf(deck(march, 0)),
        )
        assertEquals(DeckId.All, NextDeck.pick(DeckId.Videos, decks)?.id)
        assertEquals(DeckId.Videos, NextDeck.pick(DeckId.All, decks)?.id)
        assertEquals(DeckId.All, NextDeck.pick(march, decks)?.id)
        assertEquals(DeckId.All, NextDeck.pick(DeckId.Audio, decks)?.id)
    }

    @Test fun nothingLeftGivesNothing() {
        assertNull(NextDeck.pick(DeckId.All, DeckPickerUiState(builtIns = listOf(deck(DeckId.All, 5), deck(DeckId.Videos, 0)))))
    }
}
