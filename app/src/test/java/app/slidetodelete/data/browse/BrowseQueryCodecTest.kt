package app.slidetodelete.data.browse

import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class BrowseQueryCodecTest {

    private val full = BrowseQuery(
        filter = FilterSpec(
            kinds = setOf(MediaKind.VIDEO, MediaKind.SCREEN_RECORDING),
            minSizeBytes = 100_000_000,
            maxSizeBytes = 2_000_000_000,
            date = DateRule(preset = DatePreset.OLDER_THAN_1_YEAR, year = 2023, month = 4, fromDay = "2023-01-01", toDay = "2023-02-01"),
            bucketIds = setOf(-5, 42, 7),
            minDurationMillis = 60_000,
            maxDurationMillis = 600_000,
            resolution = ResolutionPreset.VIDEO_4K,
            nameQuery = "trip",
            hideKept = true,
            hideStaged = true,
        ),
        sort = DeckOrder.LONGEST,
    )

    @Test fun roundTripsEveryField() {
        assertEquals(full, BrowseQueryCodec.decode(BrowseQueryCodec.encode(full)))
        for (order in DeckOrder.entries) {
            val q = BrowseQuery(sort = order)
            assertEquals(q, BrowseQueryCodec.decode(BrowseQueryCodec.encode(q)))
        }
    }

    @Test fun defaultsAreOmitted() {
        assertEquals("{}", BrowseQueryCodec.encode(BrowseQuery()))
        assertEquals(BrowseQuery(), BrowseQueryCodec.decode("{}"))
    }

    @Test fun missingFieldsTakeDefaults() {
        assertEquals(BrowseQuery(filter = FilterSpec(minSizeBytes = 5)), BrowseQueryCodec.decode("""{"filter":{"minSizeBytes":5}}"""))
        assertEquals(BrowseQuery(sort = DeckOrder.NAME), BrowseQueryCodec.decode("""{"sort":"NAME"}"""))
        assertEquals(DateRule(year = 2020), BrowseQueryCodec.decode("""{"filter":{"date":{"year":2020}}}""")!!.filter.date)
    }

    @Test fun unknownFieldsAndValuesAreTolerated() {
        val json = """
            {"v":7,"newTopLevel":{"a":[1,2]},"sort":"BY_VIBES",
             "filter":{"kinds":["VIDEO","HOLOGRAM","PHOTO"],"mystery":true,"resolution":"8K_PLUS",
                       "date":{"preset":"NEXT_CENTURY","year":2024,"calendar":"lunar"},"bucketIds":[3]}}
        """.trimIndent()
        val q = BrowseQueryCodec.decode(json)!!
        assertEquals(7, q.version)
        assertEquals(DeckOrder.NEWEST, q.sort) // unknown sort falls back to the default
        assertEquals(setOf(MediaKind.VIDEO, MediaKind.PHOTO), q.filter.kinds) // unknown kind dropped
        assertNull(q.filter.resolution)
        assertEquals(DateRule(year = 2024), q.filter.date)
        assertEquals(setOf(3L), q.filter.bucketIds)
    }

    @Test fun nullsForNonNullableFieldsFallBackToDefaults() {
        val q = BrowseQueryCodec.decode("""{"filter":{"nameQuery":null,"bucketIds":null,"hideKept":null,"date":null},"sort":null}""")
        assertEquals(BrowseQuery(), q)
    }

    @Test fun malformedInputDecodesToNull() {
        listOf("", "not json", "[]", "42", """{"filter":{"bucketIds":"abc"}}""", """{"filter":[]}""", """{"v":"x"}""")
            .forEach { assertNull(it, BrowseQueryCodec.decode(it)) }
    }

    @Test fun encodingIsCanonical() {
        val a = BrowseQuery(filter = FilterSpec(bucketIds = linkedSetOf(9, 1, 5), kinds = linkedSetOf(MediaKind.ANIMATED, MediaKind.PHOTO), nameQuery = " x "))
        val b = BrowseQuery(filter = FilterSpec(bucketIds = linkedSetOf(5, 9, 1), kinds = linkedSetOf(MediaKind.PHOTO, MediaKind.ANIMATED), nameQuery = "x"))
        assertEquals(BrowseQueryCodec.encode(a), BrowseQueryCodec.encode(b))
        assertTrue(BrowseQueryCodec.encode(a).contains("[1,5,9]"))
    }

    @Test fun deckHashIdentifiesTheFilterAndSort() {
        val base = BrowseQuery(filter = FilterSpec(bucketIds = setOf(1, 2)), sort = DeckOrder.LARGEST)
        val hash = BrowseQueryCodec.deckHash(base)
        assertEquals(20, hash.length)
        assertTrue(hash.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(hash, BrowseQueryCodec.deckHash(base.copy(filter = base.filter.copy(bucketIds = linkedSetOf(2, 1)))))
        // A deck always hides kept and staged items, so those toggles do not make a different deck.
        assertEquals(hash, BrowseQueryCodec.deckHash(base.copy(filter = base.filter.copy(hideKept = true, hideStaged = true))))
        assertNotEquals(hash, BrowseQueryCodec.deckHash(base.copy(sort = DeckOrder.NEWEST)))
        assertNotEquals(hash, BrowseQueryCodec.deckHash(base.copy(filter = base.filter.copy(bucketIds = setOf(1)))))
    }

    @Test fun customDeckKeysParse() {
        for (name in listOf("saved:0b4f0a8e-1d7f-4c0e-9a55-2b3c9d8e7f60", "filter:0123456789abcdef0123")) {
            val id = DeckId.Custom(name)
            assertEquals("custom:$name", id.key)
            assertEquals(id, DeckId.parse(id.key))
        }
    }

    @Test fun deckDefinitionUsesTheSortAndResolvedFilter() {
        val now = Instant.parse("2025-06-15T12:00:00Z")
        val id = DeckId.Custom("filter:x")
        val def = full.toDeckDefinition(id, now, ZoneOffset.UTC)
        assertEquals(id, def.id)
        assertEquals(DeckOrder.LONGEST, def.order)
        assertEquals(full.filter.toMediaFilter(now, ZoneOffset.UTC), def.filter)
        assertEquals(now.atZone(ZoneOffset.UTC).minusYears(1).toInstant().toEpochMilli(), def.filter.dateToMillis)
        assertNull(def.filter.dateFromMillis)
    }
}
