package app.slidetodelete.data.audio

import app.slidetodelete.data.browse.BrowseQueryBuilder
import app.slidetodelete.data.db.CompressSql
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
import app.slidetodelete.data.swipe.MediaKind
import app.slidetodelete.data.swipe.SqlQuery
import app.slidetodelete.data.swipe.definition
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/**
 * Since schema v8 audio rows share `media_item`. Every query that meant "photos and videos" must return exactly what
 * it returned before audio arrived: the same library is queried, audio rows are added (in the same folders, months,
 * chat folders and size ranges, with durations, hashes, kept/staged decisions), and every result is compared.
 */
class AudioExclusionTest {

    private val db = SchemaDb(12)

    @After fun tearDown() = db.close()

    private fun library() {
        db.media(1, size = 3_000_000, takenMillis = 1_000)
        db.media(2, size = 9_000_000, takenMillis = 2_000)
        db.media(3, type = MediaType.VIDEO, size = 800_000_000, durationMillis = 120_000, takenMillis = 3_000)
        db.media(4, type = MediaType.VIDEO, size = 20_000_000, durationMillis = 5_000, takenMillis = 4_000)
        db.media(5, path = "Pictures/Screenshots/", bucketId = 2, bucketName = "Screenshots", takenMillis = 5)
        db.media(6, path = "WhatsApp/Media/WhatsApp Images/", bucketId = 3, bucketName = "WhatsApp Images", takenMillis = 6_000)
        db.media(7, type = MediaType.VIDEO, path = "Movies/", name = "Screen_recording_1.mp4", bucketId = 4, durationMillis = 9_000)
        db.media(8, size = 9_000_000, name = "IMG_8_compressed.jpg", takenMillis = 8_000)
        db.keep(2)
        db.stage(4)
        hash(1, 3_000_000, "P")
        hash(8, 9_000_000, "Q")
        hash(2, 9_000_000, "Q")
        db.exec("INSERT INTO smart_set_member (set_key, media_id) VALUES ('compress:selection', 1)")
        db.exec("INSERT INTO smart_set_member (set_key, media_id) VALUES ('compress:selection', 3)")
    }

    /** Audio that collides with the library everywhere it could: folders, months, chat paths, sizes, names, hashes. */
    private fun addAudio() {
        db.media(101, type = MediaType.AUDIO, size = 900_000_000, durationMillis = 600_000, takenMillis = null, addedSeconds = 1, name = "song.mp3")
        db.media(102, type = MediaType.AUDIO, size = 3_000_000, durationMillis = 3_000, bucketId = 1, bucketName = "Camera", path = "DCIM/Camera/")
        db.media(103, type = MediaType.AUDIO, path = "WhatsApp/Media/WhatsApp Voice Notes/", bucketId = 3, audioKind = "CHAT")
        db.media(104, type = MediaType.AUDIO, path = "Pictures/Screenshots/", bucketId = 2, bucketName = "Screenshots", takenMillis = 5)
        db.media(105, type = MediaType.AUDIO, size = 9_000_000, name = "IMG_105_compressed.mp3", bucketId = 50, mime = "image/jpeg")
        db.media(106, type = MediaType.AUDIO, name = "Screen_recording_x.m4a", path = "Movies/", bucketId = 4, durationMillis = 9_000)
        db.keep(103)
        db.stage(106)
        hash(102, 3_000_000, "P") // same bytes as photo 1 (as far as the hash goes): must not form a photo duplicate group
        hash(105, 9_000_000, "Q")
        db.exec("INSERT INTO smart_set_member (set_key, media_id) VALUES ('compress:selection', 101)")
    }

    private fun hash(id: Long, size: Long, value: String) = db.exec(
        "INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, full_hash, hash_failed, hash_source, visual_state, " +
            "updated_at_millis) VALUES ($id, $size, 0, '$value', 0, 1, 1, 1)",
    )

    /** Every photo-and-video query, rendered as comparable text. */
    private fun everything(): Map<String, Any> {
        fun rows(q: SqlQuery): List<List<String?>> = db.query(q) { (0 until getColumnCount()).map { if (isNull(it)) null else getText(it) } }
        val out = LinkedHashMap<String, Any>()
        val decks = DeckId.builtIns + listOf(DeckId.Folder(1), DeckId.Folder(2), DeckId.Folder(3), DeckId.Month(1970, 1))
        for (id in decks) {
            val def = id.definition(ZoneOffset.UTC)!!
            out["queue $id"] = db.longs(DeckQueryBuilder.queue(def, 42, 100))
            out["stats $id"] = rows(DeckQueryBuilder.stats(def))
            out["kept $id"] = db.longs(DeckQueryBuilder.keptIds(def))
        }
        val filters = listOf(
            MediaFilter(),
            MediaFilter(kinds = MediaKind.entries.toSet()),
            MediaFilter(kinds = setOf(MediaKind.VIDEO)),
            MediaFilter(minDurationMillis = 1),
            MediaFilter(minSizeBytes = 1_000_000),
            MediaFilter(nameContains = "compressed"),
            MediaFilter(bucketIds = setOf(1, 2, 3, 4)),
            MediaFilter(screenshotsOnly = true),
        )
        for (f in filters) {
            for (order in DeckOrder.entries) out["browse $f $order"] = db.longs(BrowseQueryBuilder.rows(f, order))
            out["summary $f"] = rows(BrowseQueryBuilder.summary(f))
            out["ids $f"] = db.longs(BrowseQueryBuilder.matchingIds(f))
        }
        out["folder decks"] = rows(SqlQuery(SwipeSql.FOLDER_DECKS, emptyList()))
        out["month decks"] = rows(SqlQuery(SwipeSql.MONTH_DECKS, emptyList()))
        out["count"] = db.longs(MediaSqlQueries.VISUAL_COUNT)
        out["largest folders"] = rows(SqlQuery(MediaSqlQueries.LARGEST_FOLDERS, listOf(50)))
        out["type totals"] = rows(SqlQuery(MediaSqlQueries.TYPE_TOTALS, emptyList())).filter { it[0] != "AUDIO" }
        out["smart rows"] = rows(SmartQueries.rows()).sortedBy { it[0]!!.toLong() }
        out["photo targets"] = rows(SmartQueries.analysisTargets()).filter { it[6] == "1" }
        out["dup rows"] = rows(SuggestionQueries.duplicateRows()).map { it.toString() }.sorted()
        out["old shots"] = rows(SuggestionQueries.oldScreenshots(1_000_000))
        out["large videos"] = rows(SuggestionQueries.largeVideos(500_000_000))
        out["folder totals"] = rows(SuggestionQueries.folderTotals()).map { it.toString() }.sorted()
        out["compress"] = db.longs(SqlQuery(CompressSql.CANDIDATES, listOf(1_000_000L, 500)))
        out["compress set"] = db.longs(SqlQuery(CompressSql.SET_MEMBERS, listOf("compress:selection")))
        out["copies"] = rows(SqlQuery(CompressSql.COMPRESSED_COPIES, emptyList()))
        return out
    }

    @Test fun photoAndVideoQueriesAreUnchangedByAudioRows() {
        library()
        val before = everything()
        addAudio()
        val after = everything()
        for (key in before.keys) assertEquals(key, before[key], after[key])
        // The fixture really exercises the queries.
        assertEquals(listOf(7L, 8L, 6L, 3L, 1L, 5L), before["queue All"])
        assertTrue((before["compress"] as List<*>).isNotEmpty())
    }

    @Test fun audioIsCountedOnItsOwnAndOnlyWhereAsked() {
        library()
        addAudio()
        val totals = db.query(SqlQuery(MediaSqlQueries.TYPE_TOTALS, emptyList())) { getText(0) to getLong(1) }.toMap()
        assertEquals(6L, totals["AUDIO"])
        val audioDeck = DeckId.Audio.definition(ZoneOffset.UTC)!!
        // Largest first; 103 is kept and 106 staged.
        assertEquals(listOf(101L, 105L, 102L, 104L), db.longs(DeckQueryBuilder.queue(audioDeck, 0, 100)))
        // The analyzer hashes audio (duplicates) but never decodes it as a photo.
        val targets = db.query(SmartQueries.analysisTargets()) { getLong(0) to getLong(6) }.toMap()
        assertEquals(setOf(101L, 102L, 103L, 104L, 105L, 106L), targets.filterKeys { it > 100 }.keys)
        assertTrue(targets.filterKeys { it > 100 }.values.all { it == 0L })
        assertEquals(listOf(101L, 102L, 103L, 104L, 105L, 106L), db.query(AudioQueries.rows()) { getLong(0) }.sorted())
    }
}
