package app.slidetodelete.data.dupfiles

import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.FileHashEntity
import app.slidetodelete.data.files.FileEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateFilesTest {

    private fun file(path: String, size: Long = 200_000, modified: Long = 1_000): DupMember {
        val folder = path.substringBeforeLast('/')
        val name = path.substringAfterLast('/')
        val entry = FileEntry("/storage/emulated/0/$path", FileBackend.LOCAL, null, "/storage/emulated/0/$folder", name, size, modified, null, folder)
        return DupMember(entry.location, name, folder, size, modified, file = entry)
    }

    private fun media(id: Long, path: String, size: Long = 200_000) =
        DupMember(DuplicateFileRules.mediaKey(id), path.substringAfterLast('/'), path.substringBeforeLast('/'), size, 500, mediaId = id, mediaUri = "content://media/$id")

    /** Hashes by name prefix: members whose names start alike have identical content. */
    private fun group(members: List<DupMember>, content: (DupMember) -> String = { it.name.substringBefore('.').substringBefore(' ') }): List<DuplicateFileGroup> {
        val entries = DuplicateFileRules.entries(members, { "p" + it.sizeBytes + content(it) }, { "f" + it.sizeBytes + content(it) }, { false })
        return DuplicateFileRules.groups(members, entries) { "f" + it.sizeBytes + content(it) }
    }

    @Test fun groupsBySizeThenContent() {
        val groups = group(listOf(file("Documents/a.pdf"), file("Download/a (1).pdf"), file("Documents/b.pdf"), file("Documents/a2.pdf", size = 300_000)))
        assertEquals(1, groups.size)
        assertEquals(setOf("a.pdf", "a (1).pdf"), groups[0].members.map { it.name }.toSet())
        assertEquals(200_000L, groups[0].reclaimable())
    }

    @Test fun twoStageHashingOnlyReadsSizeCollisions() {
        val members = listOf(file("x/a.pdf"), file("y/a.pdf"), file("z/c.pdf", size = 999_999))
        val none = DuplicateFileRules.entries(members, { null }, { null }, { false })
        assertEquals(listOf(0L, 1L), DuplicateFileRules.needingPartial(none))
        val partial = DuplicateFileRules.entries(members, { "p" }, { null }, { false })
        assertEquals(listOf(0L, 1L), DuplicateFileRules.needingFull(partial))
    }

    @Test fun keeperPrefersOutsideDownloadsThenOriginalNamesThenOldest() {
        val inDownloads = file("Download/report.pdf", modified = 1)
        val copyName = file("Documents/report (1).pdf", modified = 2)
        val newer = file("Documents/report.pdf", modified = 50)
        val older = file("Work/report.pdf", modified = 10)
        assertEquals(older.key, DuplicateFileRules.keeper(listOf(inDownloads, copyName, newer, older)))
        assertEquals(copyName.key, DuplicateFileRules.keeper(listOf(inDownloads, copyName)))
        // Unknown dates sort last.
        val unknown = file("A/report.pdf", modified = 0)
        assertEquals(newer.key, DuplicateFileRules.keeper(listOf(unknown, newer)))
    }

    @Test fun userChosenKeeperChangesWhatIsSelectable() {
        val g = group(listOf(file("Documents/a.pdf"), file("Download/a.pdf")))[0]
        val other = g.members.first { it.key != g.defaultKeeper }
        assertEquals(listOf(other.key), g.extras().map { it.key })
        assertEquals(listOf(g.defaultKeeper), g.extras(other.key).map { it.key })
    }

    @Test fun cacheIsOnlyValidForTheSameSizeAndDate() {
        val row = FileHashEntity("/a", 100, 5, "p", "f", updatedAtMillis = 0)
        assertTrue(DuplicateFileRules.cacheValid(row, 100, 5))
        assertFalse(DuplicateFileRules.cacheValid(row, 101, 5))
        assertFalse(DuplicateFileRules.cacheValid(row, 100, 6))
        assertFalse(DuplicateFileRules.cacheValid(null, 100, 5))
    }

    @Test fun exclusions() {
        assertTrue(DuplicateFileRules.isExcluded("Download/.SlideToDeleteTrash/x"))
        assertTrue(DuplicateFileRules.isExcluded("Android/data/com.app/files"))
        assertTrue(DuplicateFileRules.isExcluded("android/OBB/game"))
        assertTrue(DuplicateFileRules.isExcluded(".thumbnails"))
        assertFalse(DuplicateFileRules.isExcluded("Android/media/com.whatsapp"))
        assertFalse(DuplicateFileRules.isExcluded("Documents/Work"))
        assertFalse(DuplicateFileRules.eligibleSize(DuplicateFileRules.MIN_BYTES - 1))
        assertTrue(DuplicateFileRules.eligibleSize(DuplicateFileRules.MIN_BYTES))
    }

    @Test fun libraryCopyIsKeptAndNeverSelectable() {
        val g = group(listOf(media(9, "DCIM/Camera/a.jpg"), file("Documents/a backup.jpg")))
        assertEquals(1, g.size)
        assertTrue(g[0].hasLibraryCopy)
        assertEquals(DuplicateFileRules.mediaKey(9), g[0].defaultKeeper)
        // Every file copy is an extra: the library copy stays.
        assertEquals(listOf("/storage/emulated/0/Documents/a backup.jpg"), g[0].extras().map { it.key })
    }

    @Test fun groupsOfOnlyLibraryMediaBelongToTheMediaDuplicatesCard() {
        assertTrue(group(listOf(media(1, "DCIM/a.jpg"), media(2, "Pictures/a.jpg"))).isEmpty())
    }

    @Test fun indexedMediaIsRecognisedByFolderAndNameIgnoringCase() {
        assertEquals(DuplicateFileRules.libraryKey("DCIM/Camera/", "IMG_1.JPG"), DuplicateFileRules.libraryKey("dcim/camera", "img_1.jpg"))
        assertTrue(DuplicateFileRules.libraryKey("DCIM/", "a.jpg") != DuplicateFileRules.libraryKey("Download/", "a.jpg"))
    }

    @Test fun hintCountsExtrasLikeTheScreen() {
        val rows = listOf(
            Triple("/a", 10L, "h1"), Triple("/b", 10L, "h1"), Triple("/c", 10L, "h1"), // three files: two extras
            Triple("media:1", 20L, "h2"), Triple("/d", 20L, "h2"), // library copy stays: one extra
            Triple("media:2", 30L, "h3"), Triple("media:3", 30L, "h3"), // media only: not this card's
            Triple("/e", 40L, "h4"), // single
        )
        assertEquals(3 to 40L, DuplicateFileRules.hintBytes(rows))
    }
}
