package app.slidetodelete.data.move

import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.MoveItemEntity
import app.slidetodelete.data.db.MoveKind
import app.slidetodelete.data.db.MoveResult
import app.slidetodelete.data.db.MoveState
import app.slidetodelete.data.delete.DeletionPlanner
import app.slidetodelete.data.delete.DeletionTarget
import app.slidetodelete.data.stats.FreedSource
import app.slidetodelete.data.stats.RestoreCompensation
import app.slidetodelete.data.stats.RestoredCredit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoveRulesTest {

    // --- Path mapping ------------------------------------------------------------------------------

    @Test fun relativeFolderIsRecreatedUnderTheTopFolder() {
        assertEquals(listOf("SlideToDelete", "DCIM", "Camera"), MovePaths.segments("DCIM/Camera/"))
        assertEquals(listOf("SlideToDelete"), MovePaths.segments(""))
        assertEquals(listOf("SlideToDelete"), MovePaths.segments(null))
    }

    @Test fun pathsCannotClimbOutOrUseCharactersFatRejects() {
        assertEquals(listOf("SlideToDelete", "a", "b"), MovePaths.segments("../a/./b/../"))
        assertEquals(listOf("SlideToDelete", "x_y_z"), MovePaths.segments("x:y?z"))
        assertEquals("a_b.pdf", MovePaths.safeName("a|b.pdf"))
        assertEquals("file", MovePaths.safeName("  "))
    }

    @Test fun relativeFoldersFromDocumentIdsAndPaths() {
        assertEquals("Download/a/", MovePaths.relativeFolderOfDocId("1A2B-3C4D:Download/a/b.pdf"))
        assertEquals("", MovePaths.relativeFolderOfDocId("primary:b.pdf"))
        assertEquals("Download/", MovePaths.relativeFolderOfPath("/storage/emulated/0/Download/a.pdf", "/storage/emulated/0"))
        assertEquals("", MovePaths.relativeFolderOfPath("/elsewhere/a.pdf", "/storage/emulated/0"))
    }

    @Test fun clashNamesAndTempNames() {
        assertEquals("a.pdf", MoveNaming.candidate("a.pdf", 0))
        assertEquals("a (2).pdf", MoveNaming.candidate("a.pdf", 2))
        assertEquals("README (1)", MoveNaming.candidate("README", 1))
        assertEquals(MoveNaming.tempName(5), MoveNaming.tempName(5))
        assertTrue(MoveNaming.tempName(5).startsWith("."))
    }

    // --- Destinations and volumes -------------------------------------------------------------------

    private val mounted = setOf("primary", "1a2b-3c4d")
    private val storage = VolumeRules.EXTERNAL_STORAGE_AUTHORITY

    @Test fun sdCardFolderIsAccepted() {
        assertEquals(DestinationVerdict.OK, VolumeRules.checkDestination(storage, "1A2B-3C4D:Backup", mounted))
        assertEquals(DestinationVerdict.OK, VolumeRules.checkDestination(storage, "1A2B-3C4D:", mounted))
    }

    @Test fun phoneStorageIsRefused() {
        assertEquals(DestinationVerdict.PHONE_STORAGE, VolumeRules.checkDestination(storage, "primary:Download", mounted))
    }

    @Test fun cloudAndOtherProvidersAreRefused() {
        assertEquals(DestinationVerdict.NOT_LOCAL_STORAGE, VolumeRules.checkDestination("com.google.android.apps.docs.storage", "acc=1;doc=x", mounted))
        assertEquals(DestinationVerdict.NOT_LOCAL_STORAGE, VolumeRules.checkDestination("com.android.providers.downloads.documents", "msf:12", mounted))
        assertEquals(DestinationVerdict.NOT_LOCAL_STORAGE, VolumeRules.checkDestination(storage, null, mounted))
    }

    @Test fun unmountedVolumeIsRefused() {
        assertEquals(DestinationVerdict.NOT_MOUNTED, VolumeRules.checkDestination(storage, "9999-0000:Backup", mounted))
    }

    @Test fun sameVolumeComparesMediaStoreAndDocumentNames() {
        assertTrue(VolumeRules.sameVolume("1a2b-3c4d", "1A2B-3C4D"))
        assertTrue(VolumeRules.sameVolume("external_primary", "primary"))
        assertFalse(VolumeRules.sameVolume("external_primary", "1a2b-3c4d"))
        // Unknown sources are moved (the destination is never the phone's own storage).
        assertFalse(VolumeRules.sameVolume(null, "1a2b-3c4d"))
        assertNull(VolumeRules.normalize(" "))
    }

    // --- Queue -------------------------------------------------------------------------------------

    private fun item(state: MoveState = MoveState.COPYING, kind: MoveKind = MoveKind.MEDIA, size: Long = 100) = MoveItemEntity(
        id = 1, kind = kind, mediaId = if (kind == MoveKind.MEDIA) 1 else null, backend = if (kind == MoveKind.FILE) FileBackend.LOCAL else null,
        sourceLocation = "x", displayName = "x", relativePath = "", sizeBytes = size, modifiedMillis = 0, sourceKey = "browse",
        state = state, tempUri = "temp", createdAtMillis = 0, updatedAtMillis = 0,
    )

    @Test fun verifiedCopyWaitsForThePhoneCopyRemoval() {
        val (after, step) = MoveQueue.afterCopy(item(), CopyOutcome.Verified("h", "x", "abc", MoveResult.COPIED), 5)
        assertEquals(MoveState.AWAITING_REMOVAL, after.state)
        assertEquals("h", after.destinationUri)
        assertNull(after.tempUri)
        assertEquals(MoveStep.CONTINUE, step)
    }

    @Test fun lostDestinationKeepsTheItemQueuedWithItsTempForCleanup() {
        val (after, step) = MoveQueue.afterCopy(item(), CopyOutcome.DestinationLost, 5)
        assertEquals(MoveState.QUEUED, after.state)
        assertEquals("temp", after.tempUri)
        assertEquals(MoveStep.PAUSE_DESTINATION, step)
    }

    @Test fun noSpaceKeepsTheItemQueuedAndPauses() {
        val (after, step) = MoveQueue.afterCopy(item(), CopyOutcome.NoSpace, 5)
        assertEquals(MoveState.QUEUED, after.state)
        assertEquals(MoveStep.PAUSE_NO_SPACE, step)
    }

    @Test fun failureNeverTouchesThePhoneCopy() {
        val (after, _) = MoveQueue.afterCopy(item(), CopyOutcome.Failed(MoveResult.HASH_MISMATCH), 5)
        assertEquals(MoveState.FAILED, after.state)
        assertEquals(MoveResult.HASH_MISMATCH, after.result)
    }

    @Test fun crashRecoveryAndInterruptions() {
        assertEquals(MoveState.QUEUED, MoveQueue.recoverAfterCrash(item(), 1).state)
        assertEquals("temp", MoveQueue.recoverAfterCrash(item(), 1).tempUri)
        assertEquals(MoveState.CANCELLED, MoveQueue.interrupt(item(), MoveQueueMode.CANCELLING, 1).state)
        assertEquals(MoveState.QUEUED, MoveQueue.interrupt(item(), MoveQueueMode.PAUSED, 1).state)
    }

    @Test fun onlyItemsWhosePhoneCopyIsGoneCountAsMoved() {
        val items = listOf(
            item(MoveState.DONE, size = 10),
            item(MoveState.AWAITING_REMOVAL, size = 100),
            item(MoveState.COPIED_KEPT, size = 1000),
            item(MoveState.FAILED, size = 10000),
        )
        assertEquals(10L, MoveQueue.movedBytes(items))
        assertEquals(1, MoveQueue.awaitingMedia(items).size)
        assertEquals(MoveState.COPIED_KEPT, MoveQueue.phoneCopyKept(item(MoveState.AWAITING_REMOVAL), MoveResult.PROTECTED, 1).state)
    }

    @Test fun retryLeavesSameVolumeAndFinishedAlone() {
        assertEquals(MoveState.QUEUED, MoveQueue.retry(item(MoveState.FAILED), 1).state)
        assertEquals(MoveState.DONE, MoveQueue.retry(item(MoveState.DONE), 1).state)
        assertEquals(MoveState.FAILED, MoveQueue.sameVolume(item(MoveState.DRAFT), 1).state)
    }

    // --- Protection and stats -----------------------------------------------------------------------

    @Test fun protectedItemsAreSkippedLikeADelete() {
        val (ok, skipped) = MoveQueue.draftable(listOf(1L, 2L, 3L, 2L), setOf(2L))
        assertEquals(listOf(1L, 3L), ok)
        assertEquals(1, skipped)
    }

    @Test fun movedCreditCountsOnlyRemovedPhoneCopiesAtFullSize() {
        val batch = listOf(DeletionTarget(1, "u1", 100), DeletionTarget(2, "u2", 200), DeletionTarget(3, "u3", -5))
        assertEquals(100L to 1, DeletionPlanner.movedCredit(batch, listOf(1)))
        assertEquals(300L to 3, DeletionPlanner.movedCredit(batch, listOf(1, 2, 3)))
        assertEquals(0L to 0, DeletionPlanner.movedCredit(batch, emptyList()))
    }

    @Test fun restoringAMovedPhoneCopyTakesItBackFromMoved() {
        val events = RestoreCompensation.events(
            listOf(RestoredCredit(FreedSource.MOVED, 100, 1, 5)),
            mapOf(FreedSource.MOVED to 300L, FreedSource.FILES to 50L),
            mapOf(FreedSource.MOVED to 3L, FreedSource.FILES to 1L),
        )
        assertEquals(1, events.size)
        assertEquals(FreedSource.MOVED, events[0].source)
        assertEquals(100L, events[0].bytes)
    }

    @Test fun movedIsNeverAttributedFromAStagedRow() {
        listOf(null, "browse", "map", "audio", "smart:duplicates", "review", "all").forEach {
            assertTrue(FreedSource.fromDeckKey(it) != FreedSource.MOVED)
        }
        assertEquals("MOVED", FreedSource.MOVED.name)
    }
}
