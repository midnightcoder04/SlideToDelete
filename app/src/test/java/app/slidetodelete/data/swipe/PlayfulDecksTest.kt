package app.slidetodelete.data.swipe

import app.slidetodelete.data.db.RecapRow
import app.slidetodelete.data.db.SchemaDb
import app.slidetodelete.data.db.SwipeSql
import app.slidetodelete.data.media.MediaType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Quick rounds, "On this day", month covers and the finished-deck recap, as real SQL on the exported schema. */
class PlayfulDecksTest {
    private val db = SchemaDb(12)
    private val berlin = ZoneId.of("Europe/Berlin")

    @After fun tearDown() = db.close()

    private fun at(text: String, zone: ZoneId = berlin) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private fun onThisDay(today: String, zone: ZoneId = berlin) =
        db.longs(DeckQueryBuilder.queue(requireNotNull(DeckId.OnThisDay.definition(zone, LocalDate.parse(today))), 0, 100))

    // --- Keys ---

    @Test fun newKeysAreStableAndParse() {
        assertEquals("round", DeckId.Round.key)
        assertEquals("on_this_day", DeckId.OnThisDay.key)
        assertEquals(DeckId.Round, DeckId.parse("round"))
        assertEquals(DeckId.OnThisDay, DeckId.parse("on_this_day"))
    }

    // --- Rounds ---

    @Test fun aRoundTakesOnlyUndecidedPhotosAndVideos() {
        (1L..9L).forEach { db.media(it) }
        db.keep(1)
        db.stage(2)
        db.media(20, favorite = true)
        db.media(21, bucketId = 9)
        db.protectBucket(9)
        db.media(22, type = MediaType.AUDIO)
        // Fewer left than asked for: all of them, and nothing else.
        assertEquals((3L..9L).toList(), db.longs(DeckQueryBuilder.randomUndecidedIds(5, 10)).sorted())
    }

    @Test fun aRoundNeverExceedsItsSizeAndDependsOnTheSeed() {
        (1L..200L).forEach { db.media(it) }
        val first = db.longs(DeckQueryBuilder.randomUndecidedIds(1, 25))
        assertEquals(25, first.toSet().size)
        assertNotEquals(first.toSet(), db.longs(DeckQueryBuilder.randomUndecidedIds(2, 25)).toSet())
    }

    @Test fun theRoundDeckHoldsExactlyItsStoredItems() {
        (1L..5L).forEach { db.media(it) }
        listOf(2, 4).forEach { db.exec("INSERT INTO smart_set_member (set_key, media_id) VALUES ('${DeckId.Round.SET_KEY}', $it)") }
        val round = requireNotNull(DeckId.Round.definition(ZoneOffset.UTC))
        assertEquals(listOf(2L, 4L), db.longs(DeckQueryBuilder.queue(round, 3, 100)).sorted())
        db.keep(2)
        assertEquals(listOf(4L), db.longs(DeckQueryBuilder.queue(round, 3, 100)))
    }

    // --- The "Decide later" pile ---

    private val pile = requireNotNull(DeckId.Later.definition(ZoneOffset.UTC))

    private fun onPile() = db.longs(DeckQueryBuilder.queue(pile, 0, 100)).sorted()

    /** Bound by name in Room, by position here. */
    private fun run(sql: String) = db.exec(sql.replace(":setKey", "'${DeckId.Later.SET_KEY}'"))

    @Test fun skippedItemsOfEveryDeckLandOnThePileAndStayInOtherDecks() {
        (1L..6L).forEach { db.media(it) }
        db.media(7, type = MediaType.AUDIO)
        swipe(1, SwipeDecision.LATER, deck = "all")
        swipe(2, SwipeDecision.LATER, deck = "videos")
        swipe(2, SwipeDecision.LATER, deck = "all")
        swipe(7, SwipeDecision.LATER, deck = "audio")
        swipe(3, SwipeDecision.KEEP, deck = "all").also { db.keep(3) }
        swipe(4, SwipeDecision.LATER, deck = "all").also { db.stage(4) } // decided since
        repeat(2) { run(SwipeSql.ADD_SKIPPED_TO_SET) }
        assertEquals(listOf(1L, 2L, 7L), onPile())
        // Out of the deck they were skipped in, still in the others.
        val all = requireNotNull(DeckId.All.definition(ZoneOffset.UTC))
        val largest = requireNotNull(DeckId.Largest.definition(ZoneOffset.UTC))
        assertEquals(listOf(5L, 6L), db.longs(DeckQueryBuilder.queue(all, 0, 100)).sorted())
        assertEquals(listOf(1L, 2L, 5L, 6L), db.longs(DeckQueryBuilder.queue(largest, 0, 100)).sorted())
    }

    @Test fun decidedItemsLeaveThePileForGood() {
        (1L..4L).forEach { db.media(it) }
        (1L..4L).forEach { swipe(it, SwipeDecision.LATER, deck = "all") }
        run(SwipeSql.ADD_SKIPPED_TO_SET)
        db.keep(1)
        db.stage(2)
        assertEquals(listOf(3L, 4L), onPile())
        run(SwipeSql.DELETE_DECIDED_MEMBERS)
        run(SwipeSql.ADD_SKIPPED_TO_SET)
        assertEquals(listOf(3L, 4L), db.query(SqlQuery("SELECT media_id FROM smart_set_member ORDER BY media_id", emptyList())) { getLong(0) })
    }

    // --- On this day ---

    @Test fun earlierYearsOnlyOldestFirst() {
        db.media(1, takenMillis = at("2025-12-26T10:00:00"))
        db.media(2, takenMillis = at("2019-12-26T23:59:59"))
        db.media(3, takenMillis = at("2026-12-26T08:00:00")) // today
        db.media(4, takenMillis = at("2024-12-25T23:59:59"))
        db.media(5, takenMillis = at("2024-12-27T00:00:00"))
        db.media(6, takenMillis = at("2024-12-26T00:00:00"))
        assertEquals(listOf(2L, 6L, 1L), onThisDay("2026-12-26"))
    }

    @Test fun theDayIsTheLocalOne() {
        db.media(1, takenMillis = at("2024-07-01T23:30:00", ZoneOffset.UTC)) // 2 July in Berlin
        assertEquals(listOf(1L), onThisDay("2026-07-02"))
        assertEquals(emptyList<Long>(), onThisDay("2026-07-01"))
        assertEquals(listOf(1L), onThisDay("2026-07-01", ZoneOffset.UTC))
    }

    @Test fun leapDayJoinsTheDayBeforeInOtherYears() {
        db.media(1, takenMillis = at("2024-02-29T12:00:00"))
        db.media(2, takenMillis = at("2023-02-28T12:00:00"))
        db.media(3, takenMillis = at("2023-03-01T00:00:00"))
        assertEquals(listOf(2L, 1L), onThisDay("2026-02-28"))
        assertEquals(listOf(3L), onThisDay("2026-03-01"))
        assertEquals(listOf(2L), onThisDay("2028-02-28"))
        assertEquals(listOf(1L), onThisDay("2028-02-29"))
    }

    @Test fun onlyOnThisDayStartsOverTheNextDay() {
        fun over(key: String, from: String, to: String) = SwipeRepository.sessionOver(key, at(from), at(to), berlin)
        assertFalse(over("on_this_day", "2026-12-26T00:00:00", "2026-12-26T23:59:00"))
        assertTrue(over("on_this_day", "2026-12-26T23:59:00", "2026-12-27T00:01:00"))
        assertFalse(over("round", "2026-12-26T23:59:00", "2026-12-29T00:01:00"))
        assertFalse(over("month:2026-12", "2026-12-26T23:59:00", "2027-12-26T00:01:00"))
    }

    // --- Months ---

    @Test fun aMonthShowsItsNewestItemAndCountsWhatIsLeft() {
        db.media(1, takenMillis = at("2024-05-10T12:00:00", ZoneOffset.UTC), addedSeconds = 10)
        db.media(2, takenMillis = at("2024-05-12T12:00:00", ZoneOffset.UTC), addedSeconds = 30)
        db.media(3, takenMillis = at("2024-05-14T12:00:00", ZoneOffset.UTC), addedSeconds = 20)
        db.keep(2)
        db.stage(3)
        val row = db.query(SqlQuery(SwipeSql.MONTH_DECKS, emptyList())) {
            listOf(getText(0), getLong(1), getLong(3), getLong(4), getText(5))
        }.single()
        assertEquals(listOf("2024-05", 3L, 1L, 30L, "content://media/external/images/media/2"), row)
        // New photos reopen a finished month.
        db.keep(1)
        assertEquals(0L, db.query(SqlQuery(SwipeSql.MONTH_DECKS, emptyList())) { getLong(3) }.single())
        db.media(4, takenMillis = at("2024-05-20T12:00:00", ZoneOffset.UTC))
        assertEquals(1L, db.query(SqlQuery(SwipeSql.MONTH_DECKS, emptyList())) { getLong(3) }.single())
    }

    // --- Recap ---

    private fun swipe(id: Long, decision: SwipeDecision, deck: String = "round") =
        db.exec("INSERT INTO swipe_action (deck_key, media_id, decision, created_at_millis) VALUES ('$deck', $id, '${decision.name}', 1)")

    private fun recap(): SessionRecap = SessionRecap.of(
        db.query(SqlQuery(SwipeSql.RECAP.replace(":deckKey", "?"), listOf("round"))) {
            RecapRow(SwipeDecision.valueOf(getText(0)), getLong(1).toInt(), getLong(2))
        },
    )

    @Test fun recapCountsThisSessionOnly() {
        (1L..7L).forEach { db.media(it, size = 100 * it) }
        swipe(1, SwipeDecision.DELETE).also { db.stage(1) }
        swipe(2, SwipeDecision.DELETE).also { db.stage(2) }
        swipe(3, SwipeDecision.KEEP)
        swipe(4, SwipeDecision.FAVORITE)
        swipe(5, SwipeDecision.LATER)
        swipe(6, SwipeDecision.DELETE, deck = "all").also { db.stage(6) }
        swipe(99, SwipeDecision.KEEP) // no longer on the phone
        assertEquals(SessionRecap(kept = 2, listed = 2, listedBytes = 300), recap())
        assertEquals(4, recap().sorted)
    }

    @Test fun recapFollowsUndoAndReview() {
        (1L..2L).forEach { db.media(it) }
        swipe(1, SwipeDecision.DELETE).also { db.stage(1) }
        swipe(2, SwipeDecision.KEEP)
        db.exec("DELETE FROM swipe_action WHERE media_id = 2") // undo
        assertEquals(SessionRecap(listed = 1, listedBytes = 100), recap())
        db.exec("DELETE FROM staged_deletion") // taken off the list in Review
        assertEquals(SessionRecap(), recap())
        swipe(1, SwipeDecision.KEEP) // and swiped again: counts once
        assertEquals(SessionRecap(kept = 1), recap())
    }
}
