package app.slidetodelete.data.audio

import app.slidetodelete.data.media.AudioKind
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioAnalysisTest {

    private fun entry(
        id: Long,
        kind: AudioKind = AudioKind.MUSIC,
        size: Long = 100,
        hash: String? = null,
        protected: Boolean = false,
        kept: Boolean = false,
        added: Long = 1_000,
        bucket: Long? = 1,
        title: String? = null,
        duration: Long? = 60_000,
    ) = AudioEntry(
        MediaItem(
            id = id, type = MediaType.AUDIO, uri = "content://media/external/audio/media/$id", displayName = "f$id.mp3",
            sizeBytes = size, dateTakenMillis = null, dateAddedSeconds = added, dateModifiedSeconds = added, bucketId = bucket,
            bucketName = bucket?.let { "B$it" }, relativePath = "Music/", mimeType = "audio/mpeg", width = null, height = null,
            durationMillis = duration, audioKind = kind, title = title,
        ),
        isKept = kept,
        isProtected = protected,
        fullHash = hash,
    )

    @Test fun categoriesCountEveryKind() {
        val s = AudioAnalysis.snapshot(
            listOf(entry(1, size = 10), entry(2, AudioKind.RECORDING, size = 20), entry(3, AudioKind.RECORDING, size = 30)),
            duplicateScanRan = false,
        )
        val byCategory = s.categories.associateBy { it.category }
        assertEquals(1, byCategory.getValue(AudioCategory.MUSIC).count)
        assertEquals(50L, byCategory.getValue(AudioCategory.RECORDINGS).bytes)
        assertEquals(0, byCategory.getValue(AudioCategory.DUPLICATES).count)
        assertEquals(60L, s.totalBytes)
    }

    @Test fun duplicatesKeepAProtectedCopyAndNeverOfferProtectedOrKeptOnes() {
        val entries = listOf(
            entry(1, hash = "A", added = 10), // oldest
            entry(2, hash = "A", added = 50, protected = true), // keeper: the protected copy
            entry(3, hash = "A", added = 60),
            entry(4, hash = "B", added = 1),
            entry(5, hash = "B", added = 2, kept = true), // nothing removable: group dropped
            entry(6, hash = "C", protected = true),
            entry(7, hash = "C", protected = true), // all protected: dropped
            entry(8, hash = "D", size = 5),
            entry(9, hash = "D", size = 6), // same hash, different size: not duplicates
        )
        val groups = AudioAnalysis.duplicates(entries)
        assertEquals(listOf("A"), groups.map { it.hash })
        assertEquals(2L, groups.single().keeperId)
        assertEquals(listOf(1L, 3L), groups.single().removable.map { it.id })
        val s = AudioAnalysis.snapshot(entries, duplicateScanRan = true)
        assertEquals(2, s.categories.single { it.category == AudioCategory.DUPLICATES }.count)
        assertEquals(listOf(1L, 2L, 3L), AudioAnalysis.list(s, AudioCategory.DUPLICATES, null, AudioSort.SIZE).map { it.id })
    }

    @Test fun withoutAProtectedCopyTheOldestStays() {
        val group = AudioAnalysis.duplicates(listOf(entry(5, hash = "A", added = 9), entry(4, hash = "A", added = 9), entry(6, hash = "A", added = 1))).single()
        assertEquals(6L, group.keeperId)
    }

    @Test fun listFiltersByCategoryAndFolderAndSorts() {
        val s = AudioAnalysis.snapshot(
            listOf(
                entry(1, size = 10, title = "beta", duration = 5, added = 3, bucket = 1),
                entry(2, size = 30, title = "Alpha", duration = null, added = 1, bucket = 2),
                entry(3, AudioKind.CHAT, size = 20, title = "gamma", duration = 9, added = 2, bucket = 1),
            ),
            duplicateScanRan = false,
        )
        assertEquals(listOf(2L, 3L, 1L), AudioAnalysis.list(s, null, null, AudioSort.SIZE).map { it.id })
        assertEquals(listOf(1L, 3L, 2L), AudioAnalysis.list(s, null, null, AudioSort.DATE).map { it.id })
        assertEquals(listOf(3L, 1L, 2L), AudioAnalysis.list(s, null, null, AudioSort.DURATION).map { it.id })
        assertEquals(listOf(2L, 1L, 3L), AudioAnalysis.list(s, null, null, AudioSort.NAME).map { it.id })
        assertEquals(listOf(3L), AudioAnalysis.list(s, AudioCategory.CHAT, null, AudioSort.SIZE).map { it.id })
        assertEquals(listOf(3L, 1L), AudioAnalysis.list(s, null, 1, AudioSort.SIZE).map { it.id })
        assertEquals(listOf(1L, 2L), s.folders.map { it.bucketId })
    }

    @Test fun scanFlagComesFromHashes() {
        assertFalse(AudioAnalysis.snapshot(listOf(entry(1)), duplicateScanRan = false).duplicateScanRan)
        assertTrue(AudioAnalysis.snapshot(listOf(entry(1, hash = "x")), duplicateScanRan = true).duplicateScanRan)
    }
}
