package app.slidetodelete.data.quickwin

import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.prefs.CleanupTotals
import app.slidetodelete.data.smart.DuplicateGroup
import app.slidetodelete.data.smart.SmartItem
import app.slidetodelete.data.smart.SmartSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickWinRulesTest {

    private val mb = 1_000_000L

    private fun item(id: Long, size: Long, type: MediaType = MediaType.VIDEO, kept: Boolean = false, protected: Boolean = false) = SmartItem(
        MediaItem(
            id = id, type = type, uri = "content://media/$id", displayName = "f$id", sizeBytes = size, dateTakenMillis = null,
            dateAddedSeconds = 1, dateModifiedSeconds = 1, bucketId = null, bucketName = null, relativePath = "DCIM/Camera/",
            mimeType = null, width = null, height = null, durationMillis = 1_000,
        ),
        isKept = kept,
        isProtected = protected,
    )

    private fun group(hash: String, keeper: Long, vararg members: SmartItem) = DuplicateGroup(hash, members.toList(), keeper)

    private fun snapshot(duplicates: List<DuplicateGroup> = emptyList(), videos: List<SmartItem> = emptyList()) = SmartSnapshot(
        photoCount = 0, photosAnalyzed = 0, duplicates = duplicates, similar = emptyList(), bySharpness = emptyList(),
        byLuminance = emptyList(), screenshots = emptyList(), recordings = emptyList(), chat = emptyList(),
        largeVideos = videos, longVideos = emptyList(),
    )

    private fun offer(
        candidates: QuickWinCandidates?,
        status: QuickWinStatus = QuickWinStatus.PENDING,
        freed: Long = 0L,
        access: Boolean = true,
        progress: QuickWinProgress = QuickWinProgress(),
    ) = QuickWinRules.offer(status, freed, access, candidates, progress)

    private fun candidates(totalMb: Long) = QuickWinRules.candidates(snapshot(videos = listOf(item(1, totalMb * mb))))

    // --- When the offer is shown, skipped or gone for good --------------------------------------------------

    @Test fun shownToANewUserWithEnoughToFree() {
        assertEquals(QuickWinOffer.Show(300 * mb, 1, stillLooking = false), offer(candidates(300)))
    }

    @Test fun skippedSilentlyUnderTheThreshold() {
        assertEquals(QuickWinOffer.Hidden, offer(candidates(99)))
        assertTrue(offer(candidates(100)) is QuickWinOffer.Show)
    }

    @Test fun hiddenUntilTheSnapshotExists() {
        assertEquals(QuickWinOffer.Hidden, offer(null))
    }

    @Test fun neverShownAgainOnceDismissedOrCompleted() {
        assertEquals(QuickWinOffer.Hidden, offer(candidates(5_000), status = QuickWinStatus.DISMISSED))
        assertEquals(QuickWinOffer.Hidden, offer(candidates(5_000), status = QuickWinStatus.COMPLETED))
    }

    @Test fun goneOnceAnythingWasFreedAnyWay() {
        assertEquals(QuickWinOffer.Hidden, offer(candidates(5_000), freed = 1L))
        assertFalse(QuickWinRules.eligible(QuickWinStatus.PENDING, 1L, true))
    }

    @Test fun needsMediaAccess() {
        assertEquals(QuickWinOffer.Hidden, offer(candidates(5_000), access = false))
    }

    @Test fun showsWhatIsReadySoFarWhileStillLooking() {
        val o = offer(candidates(150), progress = QuickWinProgress(indexing = false, analysing = true, photosAnalysed = 10, photoCount = 100))
        assertEquals(QuickWinOffer.Show(150 * mb, 1, stillLooking = true), o)
        assertTrue(QuickWinProgress(indexing = true).stillLooking)
        assertFalse(QuickWinProgress(photosAnalysed = 10, photoCount = 100).stillLooking) // waiting for the charger
    }

    // --- Lists and totals ----------------------------------------------------------------------------------

    @Test fun totalsCountEveryExtraCopyButNeverTheKeeperOrSparedCopies() {
        val dup = group("h", keeper = 10, item(10, 40 * mb, MediaType.IMAGE), item(11, 40 * mb, MediaType.IMAGE), item(12, 40 * mb, MediaType.IMAGE, kept = true))
        val c = QuickWinRules.candidates(snapshot(duplicates = listOf(dup), videos = listOf(item(1, 200 * mb))))
        assertEquals(setOf(11L), c.duplicateExtraIds)
        assertEquals(240 * mb, c.potentialBytes)
        assertEquals(2, c.potentialCount)
    }

    @Test fun aVideoInADuplicateGroupIsOnlyOfferedThroughTheGroup() {
        // Selecting the keeper from the video list would remove every copy; the group owns it.
        val keeper = item(10, 300 * mb)
        val copy = item(11, 300 * mb)
        val c = QuickWinRules.candidates(snapshot(duplicates = listOf(group("h", 10, keeper, copy)), videos = listOf(keeper, copy, item(1, 100 * mb))))
        assertEquals(listOf(1L), c.videos.map { it.id })
        assertEquals(400 * mb, c.potentialBytes) // the copy once, never twice
        assertFalse(10L in c.sizes)
    }

    @Test fun videosAreTheLargestFewAndNeverProtectedOrKept() {
        val many = (1L..30L).map { item(it, it * 60 * mb) } + item(99, 10_000 * mb, protected = true) + item(98, 10_000 * mb, kept = true)
        val c = QuickWinRules.candidates(snapshot(videos = many))
        assertEquals(QuickWinRules.MAX_VIDEOS, c.videos.size)
        assertEquals(30L, c.videos.first().id)
        assertTrue(c.videos.none { it.id == 99L || it.id == 98L })
    }

    @Test fun defaultSelectionIsTheExtraCopiesOnlyNoVideos() {
        val dup = group("h", 10, item(10, 5 * mb, MediaType.IMAGE), item(11, 5 * mb, MediaType.IMAGE), item(12, 5 * mb, MediaType.IMAGE))
        val c = QuickWinRules.candidates(snapshot(duplicates = listOf(dup), videos = listOf(item(1, 500 * mb))))
        val sel = QuickWinRules.defaultSelection(c)
        assertEquals(setOf(11L, 12L), sel)
        assertEquals(10 * mb, QuickWinRules.selectedBytes(c, sel))
    }

    @Test fun selectionDropsWhatIsNoLongerOffered() {
        val c = QuickWinRules.candidates(snapshot(videos = listOf(item(1, 100 * mb), item(2, 200 * mb))))
        val effective = QuickWinRules.effectiveSelection(c, setOf(1L, 2L, 77L))
        assertEquals(setOf(1L, 2L), effective)
        assertEquals(300 * mb, QuickWinRules.selectedBytes(c, effective))
    }

    @Test fun onlyNewGroupsArePreselected() {
        val a = group("a", 1, item(1, mb, MediaType.IMAGE), item(2, mb, MediaType.IMAGE))
        val b = group("b", 3, item(3, mb, MediaType.IMAGE), item(4, mb, MediaType.IMAGE))
        val c = QuickWinRules.candidates(snapshot(duplicates = listOf(a, b)))
        val (groups, ids) = QuickWinRules.preselectNew(c, seenGroups = setOf("a"))
        assertEquals(setOf("b"), groups)
        assertEquals(setOf(4L), ids)
    }

    // --- Result --------------------------------------------------------------------------------------------

    @Test fun resultIsWhatWasFreedSinceGoingToReview() {
        val base = CleanupTotals(bytesFreed = 0, itemsRemoved = 0)
        assertEquals(FreedResult(1_500 * mb, 12), QuickWinRules.result(base, CleanupTotals(1_500 * mb, 12)))
        val later = CleanupTotals(bytesFreed = 2 * mb, itemsRemoved = 1)
        assertEquals(FreedResult(3 * mb, 2), QuickWinRules.result(later, CleanupTotals(5 * mb, 3)))
    }

    @Test fun noResultUntilSomethingWasFreed() {
        assertNull(QuickWinRules.result(null, CleanupTotals(5 * mb, 3)))
        assertNull(QuickWinRules.result(CleanupTotals(5 * mb, 3), CleanupTotals(5 * mb, 3)))
        assertNull(QuickWinRules.result(CleanupTotals(5 * mb, 3), CleanupTotals(4 * mb, 2))) // a restore, not a win
    }
}
