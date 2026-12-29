package app.slidetodelete.data.browse

import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckBrowseQueryTest {
    @Test fun browseShowsTheSameItemsInTheSameOrder() {
        assertEquals(BrowseQuery(), DeckId.All.browseQuery())
        assertEquals(DeckOrder.LARGEST, DeckId.Largest.browseQuery()?.sort)
        assertEquals(DeckId.Later.SET_KEY, DeckId.Later.browseQuery()?.filter?.smartSet)
        assertEquals(setOf(7L), DeckId.Folder(7).browseQuery()?.filter?.bucketIds)
        assertEquals(DateRule(year = 2024, month = 6), DeckId.Month(2024, 6).browseQuery()?.filter?.date)
    }

    @Test fun decksBrowseCannotShowAreNotOffered() {
        listOf(DeckId.Random, DeckId.Round, DeckId.OnThisDay, DeckId.Audio).forEach {
            assertNull(it.browseQuery())
            assertFalse(it.browsable)
        }
        assertTrue(DeckId.Screenshots.browsable)
    }
}
