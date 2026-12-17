package app.slidetodelete.data.files

import app.slidetodelete.data.db.FileBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class RedownloadMatcherTest {

    @Test fun copyNamePatterns() {
        assertEquals("report.pdf", RedownloadMatcher.originalName("report (1).pdf"))
        assertEquals("report.pdf", RedownloadMatcher.originalName("report(12).pdf"))
        assertEquals("report.pdf", RedownloadMatcher.originalName("report-1.pdf"))
        assertEquals("report.pdf", RedownloadMatcher.originalName("report copy.pdf"))
        assertEquals("report.pdf", RedownloadMatcher.originalName("report copy 3.pdf"))
        assertEquals("report.pdf", RedownloadMatcher.originalName("report - Copy.pdf"))
        assertEquals("report.pdf", RedownloadMatcher.originalName("report - Copy (2).pdf"))
        assertEquals("archive", RedownloadMatcher.originalName("archive (1)"))
    }

    @Test fun ordinaryNamesAreNotCopies() {
        assertNull(RedownloadMatcher.originalName("report.pdf"))
        assertNull(RedownloadMatcher.originalName("IMG-20240101-WA0001.jpg"))
        assertNull(RedownloadMatcher.originalName("invoice-2024.pdf"))
        assertNull(RedownloadMatcher.originalName("(1).pdf"))
    }

    private fun entry(name: String, size: Long, parent: String = "/d") =
        FileEntry("$parent/$name", FileBackend.LOCAL, null, parent, name, size, 0, null, parent)

    @Test fun candidatesNeedTheOriginalInTheSameFolderWithTheSameSize() {
        val files = listOf(
            entry("a.pdf", 100), entry("a (1).pdf", 100), // match
            entry("b.pdf", 100), entry("b (1).pdf", 101), // size differs
            entry("c (1).pdf", 100), // no original
            entry("d.pdf", 100, parent = "/x"), entry("d (1).pdf", 100, parent = "/y"), // different folders
            entry("E.PDF", 50), entry("e (2).pdf", 50), // case-insensitive name match
            entry("z.bin", 0), entry("z (1).bin", 0), // empty files never match
        )
        val pairs = RedownloadMatcher.candidates(files).map { (copy, original) -> copy.name to original.name }
        assertEquals(listOf("a (1).pdf" to "a.pdf", "e (2).pdf" to "E.PDF"), pairs)
    }

    @Test fun restoreNamingNeverReusesATakenName() {
        val taken = mutableSetOf("a.txt")
        assertEquals("b.txt", RestoreNaming.available("b.txt") { it in taken })
        assertEquals("a (restored).txt", RestoreNaming.available("a.txt") { it in taken })
        taken += "a (restored).txt"
        assertEquals("a (restored 2).txt", RestoreNaming.available("a.txt") { it in taken })
        assertEquals("noext (restored)", RestoreNaming.available("noext") { it == "noext" })
    }

    @Test fun downloadClassification() {
        assertTrue(DownloadClassifier.isApk("App.APK"))
        assertTrue(DownloadClassifier.isApk("bundle.xapk"))
        assertFalse(DownloadClassifier.isApk("apk.txt"))
        assertTrue(DownloadClassifier.isLarge(entry("big.zip", DownloadClassifier.LARGE_BYTES)))
        assertFalse(DownloadClassifier.isLarge(entry("small.zip", 10)))
        assertFalse(DownloadClassifier.isLarge(entry("big.apk", DownloadClassifier.LARGE_BYTES)))
        assertTrue(DownloadClassifier.isPhotoOrVideo("x.JPG", null))
        assertTrue(DownloadClassifier.isPhotoOrVideo("x.bin", "video/mp4"))
        assertFalse(DownloadClassifier.isPhotoOrVideo("x.pdf", "application/pdf"))
        assertTrue(DownloadClassifier.isOld(entry("o.pdf", 1).copy(modifiedMillis = 10), cutoffMillis = 100))
        assertFalse(DownloadClassifier.isOld(entry("o.pdf", 1).copy(modifiedMillis = 0), cutoffMillis = 100))
    }
}

class LocalFileWalkerTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test fun walkListsRegularFilesSkipsDirsAndNeverFollowsLinks() {
        val root = tmp.newFolder("root")
        File(root, "a.txt").writeText("a")
        File(root, "sub").mkdir()
        File(root, "sub/b.txt").writeText("b")
        File(root, ".hidden").mkdir()
        File(root, ".hidden/c.txt").writeText("c")
        val outside = tmp.newFolder("outside")
        File(outside, "secret.txt").writeText("s")
        Files.createSymbolicLink(File(root, "link").toPath(), outside.toPath())
        Files.createSymbolicLink(File(root, "filelink.txt").toPath(), File(outside, "secret.txt").toPath())

        val found = ArrayList<String>()
        LocalFileWalker.walk(root, skipDir = { it.fileName.toString().startsWith(".") }, maxFiles = 100) { p, _ ->
            found += root.toPath().relativize(p).toString()
        }
        assertEquals(listOf("a.txt", "sub/b.txt"), found.sorted())
    }

    @Test fun emptyFoldersAreTopMostAndIgnoreContentAndLinks() {
        val root = tmp.newFolder("vol")
        File(root, "Download").mkdir() // protected standard folder, empty
        File(root, "empty1").mkdir()
        File(root, "nest/inner/deeper").mkdirs() // whole chain empty: reported once as "nest"
        File(root, "full/sub").mkdirs()
        File(root, "full/file.txt").writeText("x")
        File(root, "full/emptychild").mkdir()
        File(root, "nomedia").mkdir()
        File(root, "nomedia/.nomedia").writeText("") // a file: not empty
        val outside = tmp.newFolder("elsewhere")
        File(root, "linkholder").mkdir()
        Files.createSymbolicLink(File(root, "linkholder/l").toPath(), outside.toPath())

        val found = LocalFileWalker.emptyFolders(
            root,
            skipDir = { false },
            isProtected = { it.parent == root.toPath() && it.fileName.toString() == "Download" },
        ).map { root.toPath().relativize(it.toPath()).toString() }
        assertEquals(listOf("empty1", "full/emptychild", "full/sub", "nest"), found)
    }
}
