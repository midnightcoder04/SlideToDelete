package app.slidetodelete.feature.home

import app.slidetodelete.data.media.MediaBreakdown
import app.slidetodelete.data.media.TypeSummary
import app.slidetodelete.data.storage.DeviceStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageSharesTest {

    private fun media(photos: Long, videos: Long) = MediaBreakdown(TypeSummary(1, photos), TypeSummary(1, videos))

    @Test fun splitsUsedSpaceIntoPhotosVideosAndOther() {
        val s = StorageShares.of(DeviceStorage(totalBytes = 100, freeBytes = 40), media(photos = 20, videos = 10))
        assertEquals(0.2f, s.photos, 1e-6f)
        assertEquals(0.1f, s.videos, 1e-6f)
        assertEquals(0.3f, s.other, 1e-6f)
        assertEquals(0.4f, s.free, 1e-6f)
        assertEquals(60, s.usedPercent)
    }

    @Test fun sharesNeverExceedTheWholeRing() {
        // The media index can briefly count more than the storage stats report as used.
        val s = StorageShares.of(DeviceStorage(totalBytes = 100, freeBytes = 90), media(photos = 30, videos = 30))
        assertEquals(0.1f, s.photos, 1e-6f)
        assertEquals(0f, s.videos, 1e-6f)
        assertEquals(0f, s.other, 1e-6f)
        assertTrue(s.photos + s.videos + s.other + s.free <= 1.000001f)
    }

    @Test fun audioGetsItsOwnShareOutOfOther() {
        val media = MediaBreakdown(TypeSummary(1, 20), TypeSummary(1, 10), TypeSummary(3, 5))
        val s = StorageShares.of(DeviceStorage(totalBytes = 100, freeBytes = 40), media)
        assertEquals(0.05f, s.audio, 1e-6f)
        assertEquals(0.25f, s.other, 1e-6f)
        assertEquals(30L, media.totalBytes) // the photo-and-video library figure leaves audio out
    }

    @Test fun unknownTotalIsEmpty() {
        assertEquals(StorageShares.Empty, StorageShares.of(DeviceStorage(totalBytes = 0, freeBytes = 0), media(5, 5)))
    }

    @Test fun percentIsRoundedAndClamped() {
        assertEquals(100, StorageShares.of(DeviceStorage(totalBytes = 1000, freeBytes = 1), media(0, 0)).usedPercent)
        assertEquals(0, StorageShares.of(DeviceStorage(totalBytes = 1000, freeBytes = 1000), media(0, 0)).usedPercent)
        assertEquals(33, StorageShares.of(DeviceStorage(totalBytes = 3, freeBytes = 2), media(0, 0)).usedPercent)
    }

    @Test fun largeLibrariesKeepPrecision() {
        val s = StorageShares.of(
            DeviceStorage(totalBytes = 256_000_000_000, freeBytes = 56_000_000_000),
            media(photos = 64_000_000_000, videos = 96_000_000_000),
        )
        assertEquals(0.25f, s.photos, 1e-6f)
        assertEquals(0.375f, s.videos, 1e-6f)
        assertEquals(0.15625f, s.other, 1e-6f)
        assertEquals(78, s.usedPercent)
    }
}
