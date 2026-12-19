package app.slidetodelete.data.smart

import app.slidetodelete.data.db.MediaEntity
import app.slidetodelete.data.db.MotionState
import app.slidetodelete.data.db.SmartRow
import app.slidetodelete.data.db.VisualState
import app.slidetodelete.data.media.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/** The "Motion photos" card: convertible motion photos, largest clip first, never protected ones. */
class SmartMotionTest {

    private var nextId = 1L

    private fun row(
        name: String? = null,
        motion: Int? = MotionState.CONVERTIBLE,
        clip: Long? = 2_000_000,
        protected: Boolean = false,
        staged: Boolean = false,
        kept: Boolean = false,
    ): SmartRow {
        val id = nextId++
        return SmartRow(
            MediaEntity(id, MediaType.IMAGE, "content://x/$id", name ?: "PXL_$id.MP.jpg", 5_000_000, 1_000, 1, 0, 1, "Camera", "DCIM/Camera/", "image/jpeg", 4000, 3000, null),
            fullHash = null, hashSource = null, dhash = null, sharpness = null, luminance = null, visualState = VisualState.DONE,
            isPhoto = true, isScreenshot = false, isRecording = false, isKept = kept, isStaged = staged, isProtected = protected,
            motionState = motion, motionVideoBytes = clip,
        )
    }

    @Test fun listsConvertibleMotionPhotosByClipSize() {
        val rows = listOf(
            row(clip = 1_000_000),
            row(clip = 3_000_000),
            row(motion = MotionState.NONE, clip = null),
            row(motion = MotionState.UNSUPPORTED, clip = 4_000_000),
            row(motion = null, clip = null), // not analysed yet
            row(clip = 2_000_000, protected = true),
            row(clip = 2_000_000, staged = true),
            row(clip = 2_500_000, kept = true), // "kept" is about deleting; making a still is still offered
        )
        val snapshot = SmartAnalysis.compute(rows)
        assertEquals(listOf(2L, 8L, 1L), snapshot.motionPhotos.map { it.item.id })
        assertEquals(1, snapshot.motionUnsupported)
        val summary = SmartAnalysis.summary(SmartCard.MOTION_PHOTOS, snapshot, Instant.EPOCH, ZoneOffset.UTC)!!
        // What the card promises is the clips' size, not the photos'.
        assertEquals(CardSummary(3, 6_500_000), summary)
    }

    @Test fun aMotionPhotoWhoseStillIsInTheLibraryIsNotOfferedAgain() {
        val rows = listOf(row(name = "PXL_1.MP.jpg"), row(name = "PXL_1.MP_still.jpg", motion = MotionState.NONE, clip = null), row(name = "PXL_3.MP.jpg"))
        assertEquals(listOf(3L), SmartAnalysis.compute(rows).motionPhotos.map { it.item.id })
    }
}

/** Which photos the analyzer checks for an embedded clip. */
class MotionAnalysisPlanTest {
    private fun row(state: Int) = app.slidetodelete.data.db.MediaAnalysisEntity(1, 10, 0, updatedAtMillis = 0, motionState = state)

    @Test fun jpegAndHeicPhotosAreCheckedOncePerChangeStamp() {
        val planner = app.slidetodelete.data.analysis.AnalysisCachePlanner
        assertEquals(true, planner.needsMotion("image/jpeg", null))
        assertEquals(true, planner.needsMotion("IMAGE/HEIC", row(MotionState.PENDING)))
        assertEquals(false, planner.needsMotion("image/jpeg", row(MotionState.NONE)))
        assertEquals(false, planner.needsMotion("image/jpeg", row(MotionState.FAILED)))
        assertEquals(false, planner.needsMotion("image/png", null))
        assertEquals(false, planner.needsMotion(null, null))
    }
}

/** The smart rows query exposes the motion-photo check only while the file is unchanged. */
class MotionRowsQueryTest {
    @Test fun motionColumnsFollowTheChangeStamp() {
        app.slidetodelete.data.db.SchemaDb(12).use { db ->
            db.media(1, size = 5_000_000, modifiedSeconds = 7)
            db.media(2, size = 5_000_000, modifiedSeconds = 7)
            db.exec("INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, hash_failed, hash_source, visual_state, updated_at_millis, motion_state, motion_video_bytes) VALUES (1, 5000000, 7, 0, 0, 1, 0, 2, 1500000)")
            // Analysed before the file changed: its clip size is not trusted any more.
            db.exec("INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, hash_failed, hash_source, visual_state, updated_at_millis, motion_state, motion_video_bytes) VALUES (2, 4000000, 7, 0, 0, 1, 0, 2, 1500000)")
            val q = SmartQueries.rows()
            val sql = "SELECT id, motion_state, motion_video_bytes FROM (${q.sql}) ORDER BY id"
            val rows = db.query(app.slidetodelete.data.swipe.SqlQuery(sql, q.args)) {
                Triple(getLong(0), if (isNull(1)) null else getLong(1), if (isNull(2)) null else getLong(2))
            }
            assertEquals(listOf(Triple(1L, 2L, 1_500_000L), Triple(2L, null, null)), rows)
        }
    }
}
