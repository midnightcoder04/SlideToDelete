package app.slidetodelete.data.compress

import app.slidetodelete.data.db.CompressSql
import app.slidetodelete.data.db.SchemaDb
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.swipe.SqlQuery
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/** Candidate selection, caps and the original-handling decision of auto-shrink. */
class AutoShrinkPlannerTest {

    private val now = Instant.parse("2026-12-01T03:00:00Z")
    private val cutoff = AutoShrinkAge.YEAR_1.cutoffMillis(now, ZoneOffset.UTC)
    private val old = Instant.parse("2024-06-01T10:00:00Z").toEpochMilli()
    private val recent = Instant.parse("2026-10-01T10:00:00Z").toEpochMilli()
    private val on = AutoShrinkSettings(enabled = true, kinds = AutoShrinkKinds.BOTH, olderThan = AutoShrinkAge.YEAR_1)
    private val plenty = 100_000_000_000L

    private fun photo(id: Long, size: Long = 6_000_000, taken: Long = old, name: String = "IMG_$id.jpg") =
        MediaItem(id, MediaType.IMAGE, "content://m/$id", name, size, taken, 0, 0, 1, "Camera", "DCIM/Camera/", "image/jpeg", 4000, 3000, null)

    private fun video(id: Long, size: Long = 400_000_000, taken: Long = old) =
        MediaItem(id, MediaType.VIDEO, "content://m/$id", "VID_$id.mp4", size, taken, 0, 0, 1, "Camera", "DCIM/Camera/", "video/mp4", 1920, 1080, 120_000)

    private fun select(pool: List<MediaItem>, settings: AutoShrinkSettings = on, busy: Set<Long> = emptySet(), copied: Set<String> = emptySet(), free: Long = plenty, protectedIds: Set<Long> = emptySet()) =
        AutoShrinkPlanner.select(pool, settings, cutoff, hevc = true, busy = busy, copied = copied, freeBytes = free, protectedIds = protectedIds).map { it.item.id }

    @Test fun ageCutoffFollowsTheSetting() {
        assertEquals(Instant.parse("2025-12-01T03:00:00Z").toEpochMilli(), cutoff)
        assertEquals(Instant.parse("2026-06-01T03:00:00Z").toEpochMilli(), AutoShrinkAge.MONTHS_6.cutoffMillis(now, ZoneOffset.UTC))
        assertEquals(Instant.parse("2024-12-01T03:00:00Z").toEpochMilli(), AutoShrinkAge.YEARS_2.cutoffMillis(now, ZoneOffset.UTC))
    }

    @Test fun onlyOldItemsOfTheChosenKinds() {
        val pool = listOf(photo(1), photo(2, taken = recent), video(3), video(4, taken = recent))
        assertEquals(setOf(1L, 3L), select(pool).toSet())
        assertEquals(listOf(1L), select(pool, on.copy(kinds = AutoShrinkKinds.PHOTOS)))
        assertEquals(listOf(3L), select(pool, on.copy(kinds = AutoShrinkKinds.VIDEOS)))
    }

    @Test fun nothingWhenSwitchedOff() {
        assertTrue(select(listOf(photo(1), video(2)), on.copy(enabled = false)).isEmpty())
    }

    @Test fun protectedBusyAndAlreadyCompressedItemsAreNeverQueued() {
        val pool = listOf(photo(1), photo(2), photo(3), photo(4, name = "IMG_4_compressed.jpg"))
        val copied = setOf(OutputNaming.originalKey("DCIM/Camera/", "IMG_3.jpg"))
        assertEquals(listOf(1L), select(pool, busy = setOf(2L), copied = copied, protectedIds = emptySet()).filter { it != 4L })
        assertEquals(emptyList<Long>(), select(listOf(photo(1)), protectedIds = setOf(1L)))
        // A compressed copy itself is not compressed again.
        assertTrue(4L !in select(pool))
    }

    @Test fun capsLimitOneRun() {
        val many = (1L..200L).map { photo(it) }
        assertEquals(AutoShrinkPlanner.MAX_ITEMS_PER_RUN, select(many).size)
        // Eight 400 MB videos would exceed the byte cap: only what fits is queued, largest savings first.
        val videos = (1L..8L).map { video(it) }
        val picked = select(videos)
        assertEquals((AutoShrinkPlanner.MAX_BYTES_PER_RUN / 400_000_000L).toInt(), picked.size)
        assertTrue(picked.size * 400_000_000L <= AutoShrinkPlanner.MAX_BYTES_PER_RUN)
    }

    @Test fun freeSpaceReserveApplies() {
        assertTrue(select(listOf(video(1)), free = CompressionPolicy.FREE_SPACE_RESERVE_BYTES).isEmpty())
        assertEquals(listOf(1L), select(listOf(video(1))))
    }

    @Test fun fixedPresets() {
        val settings = AutoShrinkPlanner.compression(OriginalHandling.TRASH)
        assertEquals(PhotoPreset.LOOKS_IDENTICAL, settings.photoPreset)
        assertEquals(VideoPreset.DEFAULT, settings.videoPreset)
        assertEquals(PhotoMaxDimension.ORIGINAL, settings.photoMaxDimension)
    }

    @Test fun originalsAreNeverTrashedInTheBackground() {
        assertEquals(AutoOriginalAction.KEEP, AutoShrinkPlanner.originalAction(OriginalHandling.KEEP_BOTH, canManageMedia = true))
        assertEquals(AutoOriginalAction.KEEP, AutoShrinkPlanner.originalAction(OriginalHandling.KEEP_BOTH, canManageMedia = false))
        assertEquals(AutoOriginalAction.TRASH_ON_OPEN, AutoShrinkPlanner.originalAction(OriginalHandling.TRASH, canManageMedia = true))
        assertEquals(AutoOriginalAction.REVIEW, AutoShrinkPlanner.originalAction(OriginalHandling.TRASH, canManageMedia = false))
    }

    @Test fun scheduledDailyWhileChargingAndIdleOnlyWhenOn() {
        assertNull(AutoShrinkPlanner.schedule(AutoShrinkSettings()))
        val schedule = AutoShrinkPlanner.schedule(on)!!
        assertEquals(24L, schedule.intervalHours)
        assertTrue(schedule.requiresCharging)
        assertTrue(schedule.requiresDeviceIdle)
        assertTrue(schedule.requiresBatteryNotLow)
        assertTrue(schedule.requiresStorageNotLow)
    }

    @Test fun offByDefault() {
        assertEquals(false, AutoShrinkSettings().enabled)
        assertEquals(AutoShrinkKinds.PHOTOS, AutoShrinkKinds.fromKey(null))
        assertEquals(AutoShrinkAge.YEAR_1, AutoShrinkAge.fromKey("nonsense"))
    }
}

/** The auto-shrink candidate SQL and the queue order on the real v9 schema. */
class AutoShrinkQueriesTest {

    private val db = SchemaDb(12)

    @After fun tearDown() = db.close()

    private val cutoff = 1_000_000_000L

    private fun candidates(photos: Boolean = true, videos: Boolean = true): List<Long> =
        db.longs(
            SqlQuery(
                CompressSql.AUTO_CANDIDATES.replace(":videos", if (videos) "1" else "0").replace(":photos", if (photos) "1" else "0")
                    .replace(":minPhotoBytes", "?").replace(":cutoffMillis", "?").replace(":limit", "?"),
                listOf(PhotoMath.MIN_PHOTO_BYTES, cutoff, 100),
            ),
        )

    private fun job(id: Long, mediaId: Long, state: String = "QUEUED", automatic: Boolean = false) = db.exec(
        "INSERT INTO compress_job (id, media_id, media_type, uri, display_name, original_size_bytes, original_modified_seconds, preset, " +
            "max_dimension, state, estimated_bytes, original_state, attempts, created_at_millis, updated_at_millis, kind, automatic) VALUES " +
            "($id, $mediaId, 'IMAGE', 'content://m/$mediaId', 'IMG_$mediaId.jpg', 8000000, 0, 'identical', 'original', '$state', 6000000, " +
            "'UNTOUCHED', 0, 0, 0, 'COMPRESS', ${if (automatic) 1 else 0})",
    )

    @Test fun ageKindsSizeStagingProtectionJobsAndAttemptsAreAllApplied() {
        db.media(1, size = 8_000_000, takenMillis = 10) // old photo: candidate
        db.media(2, size = 8_000_000, takenMillis = 2_000_000_000L) // too recent
        db.media(3, size = 500_000, takenMillis = 10) // too small
        db.media(4, type = MediaType.VIDEO, size = 90_000_000, takenMillis = 10) // old video: candidate
        db.media(5, size = 8_000_000, takenMillis = 10, favorite = true) // protected favourite
        db.media(6, size = 8_000_000, takenMillis = 10, bucketId = 77) // protected album
        db.protectBucket(77)
        db.media(7, size = 8_000_000, takenMillis = 10) // staged
        db.stage(7)
        db.media(8, size = 8_000_000, takenMillis = 10) // has a job record (any state)
        job(1, mediaId = 8, state = "SKIPPED")
        db.media(9, size = 8_000_000, takenMillis = 10, modifiedSeconds = 50) // tried before with this stamp
        db.exec("INSERT INTO auto_shrink_attempt (media_id, size_bytes, date_modified_seconds, attempted_at_millis) VALUES (9, 8000000, 50, 1)")
        db.media(10, size = 9_000_000, takenMillis = 10, modifiedSeconds = 60) // tried before, but changed since
        db.exec("INSERT INTO auto_shrink_attempt (media_id, size_bytes, date_modified_seconds, attempted_at_millis) VALUES (10, 8000000, 50, 1)")
        db.media(11, type = MediaType.AUDIO, size = 8_000_000, takenMillis = 10) // audio is never shrunk
        db.media(12, size = 8_000_000, takenMillis = 10, mime = "image/heic") // not JPEG/PNG

        assertEquals(listOf(4L, 10L, 1L), candidates())
        assertEquals(listOf(10L, 1L), candidates(videos = false))
        assertEquals(listOf(4L), candidates(photos = false))
    }

    @Test fun theUsersItemsRunFirstAndAutomaticOnesOnlyWhenAllowed() {
        job(1, mediaId = 1, automatic = true)
        job(2, mediaId = 2, automatic = false)
        job(3, mediaId = 3, automatic = true)
        fun next(includeAutomatic: Boolean) = db.longs(SqlQuery(CompressSql.NEXT_QUEUED.replace(":includeAutomatic", "?"), listOf(if (includeAutomatic) 1 else 0)))
        assertEquals(listOf(2L), next(includeAutomatic = false))
        assertEquals(listOf(2L), next(includeAutomatic = true))
        db.exec("UPDATE compress_job SET state = 'DONE' WHERE id = 2")
        assertEquals(emptyList<Long>(), next(includeAutomatic = false)) // on battery: auto items wait
        assertEquals(listOf(1L), next(includeAutomatic = true))
    }

    @Test fun clearingKeepsTrimsThatWaitForAnAnswer() {
        job(1, mediaId = 1, state = "DONE")
        db.exec("UPDATE compress_job SET original_state = 'AWAITING_DECISION', kind = 'TRIM' WHERE id = 1")
        job(2, mediaId = 2, state = "DONE")
        db.exec("UPDATE compress_job SET original_state = 'KEPT' WHERE id = 2")
        db.exec(CompressSql.CLEAR_FINISHED)
        assertEquals(listOf(1L), db.longs("SELECT id FROM compress_job"))
    }
}
