package app.slidetodelete.data.protect

import app.slidetodelete.data.browse.BrowseQueryBuilder
import app.slidetodelete.data.db.CompressSql
import app.slidetodelete.data.db.MediaSql
import app.slidetodelete.data.db.MediaSqlQueries
import app.slidetodelete.data.db.SchemaDb
import app.slidetodelete.data.db.SwipeSql
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.smart.SmartQueries
import app.slidetodelete.data.suggestions.SuggestionQueries
import app.slidetodelete.data.swipe.DeckDefinition
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.DeckQueryBuilder
import app.slidetodelete.data.swipe.MediaFilter
import app.slidetodelete.data.swipe.SqlQuery
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The "not protected" fragment ([MediaSql.IS_PROTECTED]) in every query that proposes items, the places that must
 * still show protected items, the "Protect favourites" switch, and the staging guard. Real SQL on the exported v8 schema.
 *
 * Fixture: 1 plain photo, 2 favourite photo, 3 photo in protected album 9, 4 plain video, 5 favourite video.
 */
class ProtectionQueriesTest {

    private val db = SchemaDb(11)

    @After fun tearDown() = db.close()

    private fun library() {
        db.media(1, size = 3_000_000)
        db.media(2, size = 3_000_000, favorite = true)
        db.media(3, size = 3_000_000, bucketId = 9, bucketName = "Family", path = "DCIM/Family/")
        db.media(4, type = MediaType.VIDEO, size = 600_000_000)
        db.media(5, type = MediaType.VIDEO, size = 700_000_000, favorite = true)
        db.protectBucket(9)
    }

    private fun deck(filter: MediaFilter = MediaFilter(), order: DeckOrder = DeckOrder.NEWEST) = DeckDefinition(DeckId.All, filter, order)

    private fun queue(filter: MediaFilter = MediaFilter()) = db.longs(DeckQueryBuilder.queue(deck(filter), 0, 100)).sorted()

    // --- Decks ------------------------------------------------------------------------------------

    @Test fun decksNeverOfferProtectedItems() {
        library()
        assertEquals(listOf(1L, 4L), queue())
        assertEquals(listOf(4L), queue(MediaFilter(types = setOf(MediaType.VIDEO))))
        assertEquals(emptyList<Long>(), queue(MediaFilter(bucketIds = setOf(9))))
        val stats = db.query(DeckQueryBuilder.stats(deck())) {
            listOf(getLong(0), getLong(2), getLong(4)) // item_count, undecided_count, remaining_count
        }.single()
        assertEquals(listOf(5L, 2L, 2L), stats)
    }

    @Test fun favouritesComeBackWhenTheSwitchIsOff() {
        library()
        db.setProtectFavorites(false)
        assertEquals(listOf(1L, 2L, 4L, 5L), queue())
        db.setProtectFavorites(true)
        assertEquals(listOf(1L, 4L), queue())
    }

    @Test fun folderAndMonthDecksCountProtectedItemsButNeverAsUndecided() {
        library()
        val folders = db.query(SqlQuery(SwipeSql.FOLDER_DECKS, emptyList())) {
            Triple(getLong(0), getLong(2) to getLong(4), getLong(getColumnCount() - 1)) // bucket, (count, undecided), protected
        }.associateBy { it.first }
        assertEquals(4L to 2L, folders.getValue(1L).second) // 1, 2 (fav), 4, 5 (fav): 1 and 4 undecided
        assertEquals(0L, folders.getValue(1L).third)
        assertEquals(1L to 0L, folders.getValue(9L).second)
        assertEquals(1L, folders.getValue(9L).third)
        val months = db.query(SqlQuery(SwipeSql.MONTH_DECKS, emptyList())) { getLong(1) to getLong(3) }
        assertEquals(listOf(5L to 2L), months)
    }

    // --- Places that describe the phone still count protected items --------------------------------

    @Test fun browseListsProtectedItemsWithTheirFlag() {
        library()
        val rows = db.query(BrowseQueryBuilder.rows(MediaFilter(), DeckOrder.NEWEST)) {
            getLong(0) to getLong(getColumnCount() - 1)
        }.toMap()
        assertEquals(mapOf(1L to 0L, 2L to 1L, 3L to 1L, 4L to 0L, 5L to 1L), rows)
        assertEquals(listOf(5L), db.longs(BrowseQueryBuilder.summary(MediaFilter())))
    }

    @Test fun foldersOverviewAndTotalsStillCountProtectedItems() {
        library()
        val folders = db.query(SqlQuery(MediaSqlQueries.LARGEST_FOLDERS, listOf(10))) { getLong(0) to getLong(2) }.toMap()
        assertEquals(mapOf(1L to 4L, 9L to 1L), folders)
        assertEquals(listOf(5L), db.longs(MediaSqlQueries.VISUAL_COUNT))
    }

    // --- Smart cleanup, suggestions, compression -----------------------------------------------------

    @Test fun smartRowsFlagProtectedItems() {
        library()
        val flags = db.query(SmartQueries.rows()) { getLong(0) to getLong(getColumnCount() - 1) }.toMap()
        assertEquals(mapOf(1L to 0L, 2L to 1L, 3L to 1L, 4L to 0L, 5L to 1L), flags)
    }

    @Test fun suggestionsLeaveProtectedItemsOut() {
        library()
        db.media(6, path = "Pictures/Screenshots/", takenMillis = 10, favorite = true)
        db.media(7, path = "Pictures/Screenshots/", takenMillis = 10)
        db.media(8, path = "WhatsApp/Media/WhatsApp Images/", favorite = true, bucketId = 20)
        db.media(10, path = "WhatsApp/Media/WhatsApp Images/", bucketId = 20)
        assertEquals(listOf(1L), db.longs(SuggestionQueries.oldScreenshots(1_000)))
        assertEquals(listOf(1L), db.longs(SuggestionQueries.largeVideos(500_000_000)))
        val chat = db.query(SuggestionQueries.folderTotals()) { (if (isNull(0)) "" else getText(0)) to getLong(1) }.toMap()
        assertEquals(1L, chat.getValue("WhatsApp/Media/WhatsApp Images/"))
    }

    @Test fun protectedDuplicatesCountAsKeptInTheQuickWin() {
        library()
        db.media(11, size = 3_000_000)
        listOf(2L, 11L).forEach { id ->
            db.exec(
                "INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, full_hash, hash_failed, hash_source, " +
                    "visual_state, updated_at_millis) VALUES ($id, 3000000, 0, 'H', 0, 1, 1, 1)",
            )
        }
        val rows = db.query(SuggestionQueries.duplicateRows()) { getLong(2) }.sorted()
        assertEquals(listOf(0L, 1L), rows) // 11 plain, 2 favourite (counts as kept)
    }

    @Test fun compressionNeverOffersProtectedItems() {
        library()
        assertEquals(listOf(4L, 1L), db.longs(SqlQuery(CompressSql.CANDIDATES, listOf(1_000_000L, 50))))
        (1L..5L).forEach { db.exec("INSERT INTO smart_set_member (set_key, media_id) VALUES ('compress:selection', $it)") }
        assertEquals(listOf(4L, 1L), db.longs(SqlQuery(CompressSql.SET_MEMBERS, listOf("compress:selection"))))
    }

    // --- Staging guard -------------------------------------------------------------------------------

    @Test fun theDatabaseRefusesToStageProtectedItems() {
        library()
        db.installStagingGuard()
        (1L..5L).forEach { db.stage(it) }
        assertEquals(listOf(1L, 4L), db.longs("SELECT media_id FROM staged_deletion ORDER BY media_id"))
        // Every insert form is covered, including the REPLACE that Room's @Upsert and restaging use.
        db.exec("INSERT OR REPLACE INTO staged_deletion (media_id, staged_at_millis, deck_key) VALUES (2, 1, 'x')")
        db.exec("INSERT OR IGNORE INTO staged_deletion (media_id, staged_at_millis, deck_key) VALUES (3, 1, 'x')")
        assertEquals(listOf(1L, 4L), db.longs("SELECT media_id FROM staged_deletion ORDER BY media_id"))
        // Items that are not indexed are not protected; the guard leaves them to the existing rules.
        db.stage(99)
        assertEquals(listOf(1L, 4L, 99L), db.longs("SELECT media_id FROM staged_deletion ORDER BY media_id"))
    }

    @Test fun guardFollowsTheFavouritesSwitch() {
        library()
        db.installStagingGuard()
        db.setProtectFavorites(false)
        db.stage(2)
        db.stage(3) // still in a protected album
        assertEquals(listOf(2L), db.longs("SELECT media_id FROM staged_deletion"))
    }

    @Test fun itemsThatBecomeProtectedAreUnstaged() {
        library()
        db.media(12, bucketId = 30)
        db.media(13)
        db.installStagingGuard()
        listOf(1L, 12L, 13L).forEach { db.stage(it) }
        db.protectBucket(30)
        db.exec("UPDATE media_item SET is_favorite = 1 WHERE id = 13") // starred in the gallery since; picked up by re-index
        db.exec(MediaSql.UNSTAGE_PROTECTED)
        assertEquals(listOf(1L), db.longs("SELECT media_id FROM staged_deletion"))
    }

    @Test fun protectedIdsQueryMatchesTheFragment() {
        library()
        assertEquals(listOf(2L, 3L, 5L), db.longs("SELECT m.id FROM media_item m WHERE ${MediaSql.IS_PROTECTED} ORDER BY m.id"))
        assertEquals(listOf(1L, 4L), db.longs("SELECT m.id FROM media_item m WHERE ${MediaSql.NOT_PROTECTED} ORDER BY m.id"))
    }
}
