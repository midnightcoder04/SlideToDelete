package app.slidetodelete.feature.swipe

import app.slidetodelete.data.browse.BrowseQuery
import app.slidetodelete.data.browse.FilterSpec
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.DeckStats
import app.slidetodelete.data.swipe.MediaKind
import app.slidetodelete.feature.browse.FilterDimension
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterDeckRowsTest {

    @Test fun everyFilterButTheOneDecksIgnoreHasARow() {
        assertFalse(FilterDimension.VISIBILITY in FilterDeckRows.dimensions)
        assertEquals(FilterDimension.entries.size - 1, FilterDeckRows.dimensions.size)
    }

    @Test fun noFilterIsTheDeckWithEverything() {
        assertEquals(DeckId.All, FilterDeckRows.existingDeck(BrowseQuery()))
        assertNull(FilterDeckRows.existingDeck(BrowseQuery(sort = DeckOrder.LARGEST)))
        assertNull(FilterDeckRows.existingDeck(BrowseQuery(filter = FilterSpec(kinds = setOf(MediaKind.VIDEO)))))
    }

    @Test fun startsOnlyWithSomethingLeftToSort() {
        assertFalse(FilterDeckUiState().canStart)
        assertFalse(FilterDeckUiState(stats = DeckStats(5, 50, 0, 0, 0)).canStart)
        assertTrue(FilterDeckUiState(stats = DeckStats(5, 50, 1, 10, 1)).canStart)
    }
}
