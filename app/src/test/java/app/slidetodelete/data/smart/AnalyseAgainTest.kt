package app.slidetodelete.data.smart

import app.slidetodelete.data.db.MediaEntity
import app.slidetodelete.data.db.RESET_ANALYSIS
import app.slidetodelete.data.db.SchemaDb
import app.slidetodelete.data.db.SmartRow
import app.slidetodelete.data.db.VisualState
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.swipe.SqlQuery
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the analysis counts as finished, and what "Check again" redoes. */
class AnalyseAgainTest {

    private val db = SchemaDb(12)

    @After fun tearDown() = db.close()

    private fun analysed(id: Long, updated: Long, visual: Int = VisualState.DONE, hashFailed: Int = 0) {
        db.media(id)
        db.exec(
            "INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, hash_failed, hash_source, visual_state, updated_at_millis) " +
                "VALUES ($id, 1, 1, $hashFailed, 1, $visual, $updated)",
        )
    }

    private fun reset(before: Long, everything: Boolean) =
        db.exec(RESET_ANALYSIS.replace(":before", "$before").replace(":everything", if (everything) "1" else "0"))

    private fun pending() = db.longs(SqlQuery("SELECT media_id FROM media_analysis WHERE visual_state = 0 ORDER BY media_id", emptyList()))

    @Test fun onlyUnreadableFilesAreTriedAgain() {
        analysed(1, updated = 10)
        analysed(2, updated = 10, visual = VisualState.FAILED)
        analysed(3, updated = 10, hashFailed = 1)
        analysed(4, updated = 99, visual = VisualState.FAILED) // just tried
        reset(before = 50, everything = false)
        assertEquals(listOf(2L, 3L), pending())
    }

    @Test fun everythingIsRedoneOnceEvenWhenTheRunIsInterrupted() {
        analysed(1, updated = 10)
        analysed(2, updated = 10)
        reset(before = 50, everything = true)
        assertEquals(listOf(1L, 2L), pending())
        // Photo 1 was analysed before the system stopped the run; the restart must not lose it.
        db.exec("UPDATE media_analysis SET visual_state = 1, updated_at_millis = 60 WHERE media_id = 1")
        reset(before = 50, everything = true)
        assertEquals(listOf(2L), pending())
    }

    private fun row(id: Long, partial: String? = null, full: String? = null, failed: Boolean = false, source: Int? = 1, visual: Int = VisualState.DONE, kept: Boolean = false) =
        SmartRow(
            MediaEntity(id, MediaType.IMAGE, "content://x/$id", "f$id.jpg", 100, 1_000L, 1, 0, 1, "b", "DCIM/", "image/jpeg", 100, 100, null),
            fullHash = full, hashSource = source, dhash = null, sharpness = null, luminance = null, visualState = visual,
            isPhoto = true, isScreenshot = false, isRecording = false, isKept = kept, isStaged = false, partialHash = partial, hashFailed = failed,
        )

    @Test fun duplicatesArePendingUntilEveryCandidateWasRead() {
        fun pending(vararg rows: SmartRow) = SmartAnalysis.compute(rows.toList()).duplicatesPending
        assertTrue(pending(row(1, source = null), row(2, source = null)))
        assertTrue(pending(row(1, partial = "p"), row(2, partial = "p")))
        assertFalse(pending(row(1, partial = "p"), row(2, partial = "q")))
        assertFalse(pending(row(1, partial = "p", full = "f"), row(2, partial = "p", full = "f")))
        // Unreadable or withheld files are not waited for.
        assertFalse(pending(row(1, failed = true, source = 0), row(2, source = 2)))
    }

    @Test fun snapshotCountsUnreadableAndSparedPhotos() {
        val snapshot = SmartAnalysis.compute(listOf(row(1, visual = VisualState.FAILED), row(2, kept = true), row(3)))
        assertEquals(1, snapshot.photosUnreadable)
        assertEquals(1, snapshot.photosSpared)
        assertEquals(3, snapshot.itemCount)
        assertEquals(0, SmartAnalysis.compute(emptyList()).itemCount)
    }
}
