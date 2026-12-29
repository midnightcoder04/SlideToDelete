package app.slidetodelete.data.swipe

import app.slidetodelete.data.media.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class DeckIdTest {

    @Test fun keysRoundTrip() {
        val decks = DeckId.builtIns + listOf(DeckId.Later, DeckId.Round, DeckId.OnThisDay, DeckId.Folder(-123456789L), DeckId.Folder(42), DeckId.Month(2024, 5), DeckId.Custom("saved-7"))
        for (deck in decks) assertEquals(deck, DeckId.parse(deck.key))
    }

    @Test fun keysAreStable() {
        // Persisted in the database; changing any of these orphans users' decisions.
        assertEquals("all", DeckId.All.key)
        assertEquals("screenshots", DeckId.Screenshots.key)
        assertEquals("videos", DeckId.Videos.key)
        assertEquals("largest", DeckId.Largest.key)
        assertEquals("random", DeckId.Random.key)
        assertEquals("audio", DeckId.Audio.key)
        assertEquals("later", DeckId.Later.key)
        assertEquals("swipe:later", DeckId.Later.SET_KEY)
        assertEquals(DeckId.Audio, DeckId.parse("audio"))
        assertEquals("folder:42", DeckId.Folder(42).key)
        assertEquals("month:2024-05", DeckId.Month(2024, 5).key)
        assertEquals("custom:x", DeckId.Custom("x").key)
    }

    @Test fun malformedKeysParseToNull() {
        listOf("", "ALL", "folder:", "folder:abc", "month:2024-13", "month:2024-5", "month:24-05", "custom:", "other:1")
            .forEach { assertNull(it, DeckId.parse(it)) }
    }

    @Test fun monthDefinitionCoversLocalMonth() {
        val zone = ZoneId.of("Europe/Berlin")
        val def = DeckId.Month(2024, 3).definition(zone)!!
        assertEquals(DeckOrder.OLDEST, def.order)
        assertEquals(ZonedDateTime.of(2024, 3, 1, 0, 0, 0, 0, zone).toInstant().toEpochMilli(), def.filter.dateFromMillis)
        assertEquals(ZonedDateTime.of(2024, 4, 1, 0, 0, 0, 0, zone).toInstant().toEpochMilli(), def.filter.dateToMillis)
    }

    @Test fun decemberRollsIntoNextYear() {
        val zone = ZoneId.of("UTC")
        val def = DeckId.Month(2023, 12).definition(zone)!!
        assertEquals(ZonedDateTime.of(2024, 1, 1, 0, 0, 0, 0, zone).toInstant().toEpochMilli(), def.filter.dateToMillis)
    }

    @Test fun builtInDefinitions() {
        val zone = ZoneId.of("UTC")
        assertEquals(MediaFilter(), DeckId.All.definition(zone)!!.filter)
        assertEquals(DeckOrder.LARGEST, DeckId.Largest.definition(zone)!!.order)
        assertEquals(DeckOrder.RANDOM, DeckId.Random.definition(zone)!!.order)
        assertEquals(setOf(MediaType.VIDEO), DeckId.Videos.definition(zone)!!.filter.types)
        assertTrue(DeckId.Screenshots.definition(zone)!!.filter.screenshotsOnly)
        assertEquals(setOf(7L), DeckId.Folder(7).definition(zone)!!.filter.bucketIds)
        assertNull(DeckId.Custom("x").definition(zone))
    }
}
