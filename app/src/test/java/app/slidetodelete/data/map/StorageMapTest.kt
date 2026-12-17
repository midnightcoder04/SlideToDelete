package app.slidetodelete.data.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random

class SquarifyTest {

    private val eps = 1e-6

    private fun assertTiles(values: List<Double>, bounds: Box, boxes: List<Box>) {
        assertEquals(values.size, boxes.size)
        val total = values.filter { it > 0 }.sum()
        // Areas proportional to the values.
        values.forEachIndexed { i, v ->
            val expected = if (v > 0) v / total * bounds.area else 0.0
            assertEquals("area of $i", expected, boxes[i].area, max(eps, expected * 1e-9))
        }
        // Inside the bounds.
        boxes.filter { it.area > 0 }.forEach { b ->
            assertTrue(b.x >= bounds.x - eps && b.y >= bounds.y - eps && b.right <= bounds.right + eps && b.bottom <= bounds.bottom + eps)
            assertTrue(b.width >= -eps && b.height >= -eps)
        }
        // No overlap between any two boxes.
        val real = boxes.filter { it.area > eps }
        for (i in real.indices) for (j in i + 1 until real.size) {
            val a = real[i]
            val b = real[j]
            val ox = minOf(a.right, b.right) - maxOf(a.x, b.x)
            val oy = minOf(a.bottom, b.bottom) - maxOf(a.y, b.y)
            assertTrue("boxes $i and $j overlap", ox <= eps || oy <= eps)
        }
        // Together they tile the bounds exactly.
        if (total > 0) assertEquals(bounds.area, real.sumOf { it.area }, bounds.area * 1e-9)
    }

    @Test fun classicExampleTilesAndIsReasonablySquare() {
        // The example from the paper: 6, 6, 4, 3, 2, 2, 1 in a 6 x 4 rectangle.
        val values = listOf(6.0, 6.0, 4.0, 3.0, 2.0, 2.0, 1.0)
        val bounds = Box(0.0, 0.0, 6.0, 4.0)
        val boxes = Squarify.layout(values, bounds)
        assertTiles(values, bounds, boxes)
        val worst = boxes.maxOf { max(it.width / it.height, it.height / it.width) }
        assertTrue("worst aspect $worst", worst < 3.0)
        // The two largest share the first column of the wide rectangle.
        assertEquals(0.0, boxes[0].x, eps)
        assertEquals(0.0, boxes[1].x, eps)
    }

    @Test fun keepsInputOrderEvenWhenUnsorted() {
        val values = listOf(1.0, 10.0, 5.0)
        val boxes = Squarify.layout(values, Box(0.0, 0.0, 100.0, 50.0))
        assertTiles(values, Box(0.0, 0.0, 100.0, 50.0), boxes)
        assertTrue(boxes[1].area > boxes[2].area && boxes[2].area > boxes[0].area)
    }

    @Test fun randomInputsAlwaysTileWithoutOverlap() {
        val random = Random(42)
        repeat(200) {
            val n = random.nextInt(1, 40)
            val values = List(n) { if (random.nextInt(10) == 0) 0.0 else random.nextDouble(0.001, 1_000.0) * if (random.nextBoolean()) 1.0 else 1_000.0 }
            val bounds = Box(random.nextDouble(0.0, 10.0), random.nextDouble(0.0, 10.0), random.nextDouble(1.0, 2_000.0), random.nextDouble(1.0, 2_000.0))
            assertTiles(values, bounds, Squarify.layout(values, bounds))
        }
    }

    @Test fun degenerateInputs() {
        val bounds = Box(5.0, 7.0, 100.0, 100.0)
        assertTrue(Squarify.layout(emptyList(), bounds).isEmpty())
        // A single value fills everything.
        assertEquals(listOf(bounds), Squarify.layout(listOf(3.0), bounds))
        // Zero, negative, NaN and infinite values get empty boxes; the rest still tile.
        val mixed = listOf(0.0, -4.0, Double.NaN, Double.POSITIVE_INFINITY, 2.0, 2.0)
        val boxes = Squarify.layout(mixed, bounds)
        (0..3).forEach { assertEquals(0.0, boxes[it].area, 0.0) }
        assertEquals(bounds.area / 2, boxes[4].area, eps)
        assertEquals(bounds.area / 2, boxes[5].area, eps)
        // Nothing positive, or no space: all empty.
        assertTrue(Squarify.layout(listOf(0.0, 0.0), bounds).all { it.area == 0.0 })
        assertTrue(Squarify.layout(listOf(1.0, 2.0), Box(0.0, 0.0, 0.0, 10.0)).all { it.area == 0.0 })
        // Extreme ratios still tile.
        val skewed = listOf(1e12, 1.0, 1.0)
        assertTiles(skewed, bounds, Squarify.layout(skewed, bounds))
        // Equal values in a square give equal boxes.
        val equal = Squarify.layout(List(4) { 1.0 }, Box(0.0, 0.0, 10.0, 10.0))
        assertTrue(equal.all { abs(it.area - 25.0) < eps })
    }

    @Test fun hitTestingFindsTheRightBox() {
        val boxes = Squarify.layout(listOf(3.0, 1.0), Box(0.0, 0.0, 4.0, 1.0))
        assertTrue(boxes[0].contains(1.0, 0.5))
        assertTrue(boxes[1].contains(3.5, 0.5))
        assertTrue(!boxes[0].contains(3.5, 0.5))
    }
}

class StorageTreeTest {

    private fun file(path: String, size: Long, kind: FileKind = FileKind.OTHER, id: Long = path.hashCode().toLong()) =
        MapFile(path, size, kind, FileRef.Media(id))

    private val files = listOf(
        file("DCIM/Camera/a.jpg", 300, FileKind.IMAGE),
        file("DCIM/Camera/b.mp4", 1_000, FileKind.VIDEO),
        file("DCIM/Screenshots/s.png", 50, FileKind.IMAGE),
        file("Download/x.zip", 400, FileKind.ARCHIVE),
        file("Download/Telegram/y.pdf", 200, FileKind.DOCUMENT),
        file("root.txt", 5, FileKind.DOCUMENT),
        file("DCIM/empty.bin", 0),
    )

    @Test fun aggregatesBytesCountsAndKindsAtEveryLevel() {
        val root = StorageTree.build(files)
        assertEquals(1_955L, root.bytes)
        assertEquals(7, root.fileCount)
        assertEquals(5L, root.ownBytes)
        assertEquals(listOf("DCIM", "Download"), root.children.map { it.name }) // largest first
        val dcim = StorageTree.find(root, "DCIM")!!
        assertEquals(1_350L, dcim.bytes)
        assertEquals(0L, dcim.ownBytes)
        assertEquals(mapOf(FileKind.IMAGE to 350L, FileKind.VIDEO to 1_000L, FileKind.OTHER to 0L), dcim.byKind)
        assertEquals(FileKind.VIDEO, dcim.dominantKind)
        val camera = StorageTree.find(root, "DCIM/Camera")!!
        assertEquals("DCIM/Camera", camera.path)
        assertEquals(1_300L, camera.ownBytes)
        assertEquals(1_300L, camera.bytes)
        // A parent is exactly the sum of its children and its own files.
        fun check(node: StorageNode) {
            assertEquals(node.bytes, node.ownBytes + node.children.sumOf { it.bytes })
            node.children.forEach(::check)
        }
        check(root)
        assertNull(StorageTree.find(root, "DCIM/Nope"))
        assertEquals(root, StorageTree.find(root, ""))
    }

    @Test fun largestFilesAreTheBiggestInTheSubtreeInOrder() {
        val root = StorageTree.build(files, topFiles = 3)
        assertEquals(listOf("b.mp4", "x.zip", "a.jpg"), root.largestFiles.map { it.name })
        assertEquals(listOf("y.pdf", "x.zip").sorted(), StorageTree.find(root, "Download")!!.largestFiles.map { it.name }.sorted())
        // Empty files are never listed.
        assertTrue(root.largestFiles.none { it.sizeBytes == 0L })
    }

    @Test fun emptyInputGivesAnEmptyRoot() {
        val root = StorageTree.build(emptyList())
        assertEquals(0L, root.bytes)
        assertTrue(root.children.isEmpty())
    }

    @Test fun filesUnderMatchesWholeSegmentsOnly() {
        val extra = files + file("DCIMX/z.jpg", 1)
        assertEquals(4, StorageTree.filesUnder(extra, "DCIM").size) // not DCIMX
        assertEquals(extra.size, StorageTree.filesUnder(extra, "").size)
    }

    @Test fun mergeNeverCountsAFileTwice() {
        val media = listOf(file("DCIM/Camera/a.jpg", 300), file("Download/Telegram/pic.jpg", 70), file("Pictures/p.jpg", 20))
        val telegram = listOf(
            MapFile("Download/Telegram/pic.jpg", 70, FileKind.IMAGE, FileRef.Document("u1", "t", "p", 0, "image/jpeg")),
            MapFile("Download/Telegram/doc.pdf", 10, FileKind.DOCUMENT, FileRef.Document("u2", "t", "p", 0, null)),
        )
        val merged = StorageTree.merge(media, telegram, listOf("Download/Telegram"))
        assertEquals(400L, StorageTree.build(merged).bytes)
        assertEquals(1, merged.count { it.path == "Download/Telegram/pic.jpg" })

        // Whole-storage scan: media it found is replaced, media it did not see (another volume) is kept.
        val all = listOf(MapFile("DCIM/Camera/a.jpg", 300, FileKind.IMAGE, FileRef.Media(1)))
        val mergedAll = StorageTree.merge(media, all, listOf(""))
        assertEquals(setOf("DCIM/Camera/a.jpg", "Download/Telegram/pic.jpg", "Pictures/p.jpg"), mergedAll.map { it.path }.toSet())
        assertEquals(3, mergedAll.size)
    }

    @Test fun fileKindsFromNameAndMime() {
        assertEquals(FileKind.APK, FileKinds.of("app.apk", null))
        assertEquals(FileKind.IMAGE, FileKinds.of("x.HEIC", null))
        assertEquals(FileKind.VIDEO, FileKinds.of("noext", "video/mp4"))
        assertEquals(FileKind.AUDIO, FileKinds.of("a.opus", null))
        assertEquals(FileKind.ARCHIVE, FileKinds.of("b.tar.gz", null))
        assertEquals(FileKind.DOCUMENT, FileKinds.of("c.pdf", "application/pdf"))
        assertEquals(FileKind.OTHER, FileKinds.of("d.bin", null))
    }
}

class IncrementalScannerTest {

    /** An in-memory folder tree with modification times and a call log. */
    private class FakeTree : DirSource {
        val dirs = HashMap<String, CachedDir>()
        val listed = mutableListOf<String>()

        fun put(path: String, modified: Long, files: List<Pair<String, Long>>, subdirs: List<String>) {
            dirs[path] = CachedDir(modified, files.map { CachedFile(it.first, it.second, 0) }, subdirs.map { SubDir(it) })
        }

        override fun modified(path: String, id: String?): Long? = dirs[path]?.modifiedMillis
        override fun list(path: String, id: String?): CachedDir? = dirs[path]?.also { listed += path }
    }

    private fun tree() = FakeTree().apply {
        put("", 1, listOf("r.txt" to 5L), listOf("A", "B"))
        put("A", 1, listOf("a1" to 10L, "a2" to 20L), listOf("C"))
        put("A/C", 1, listOf("c1" to 100L), emptyList())
        put("B", 1, listOf("b1" to 7L), emptyList())
    }

    private fun total(result: ScanResult) = StorageTree.build(IncrementalScanner.files(result) { _, f -> FileRef.Local(f.name, 0) }).bytes

    @Test fun firstScanListsEverything() {
        val fs = tree()
        val result = IncrementalScanner.scan("", null, fs, emptyMap())
        assertEquals(4, result.listed)
        assertEquals(0, result.reused)
        assertEquals(142L, total(result))
        assertEquals(setOf("r.txt", "A/a1", "A/a2", "A/C/c1", "B/b1"), IncrementalScanner.files(result) { _, _ -> FileRef.Media(0) }.map { it.path }.toSet())
    }

    @Test fun unchangedFoldersAreReusedAndOnlyChangedOnesListedAgain() {
        val fs = tree()
        val first = IncrementalScanner.scan("", null, fs, emptyMap())
        fs.listed.clear()
        // A file is added in A/C: only that folder's mtime changes.
        fs.put("A/C", 2, listOf("c1" to 100L, "c2" to 1_000L), emptyList())
        val second = IncrementalScanner.scan("", null, fs, first.dirs)
        assertEquals(listOf("A/C"), fs.listed)
        assertEquals(1, second.listed)
        assertEquals(3, second.reused)
        assertEquals(1_142L, total(second))
    }

    @Test fun removedAndAddedFoldersAreFollowed() {
        val fs = tree()
        val first = IncrementalScanner.scan("", null, fs, emptyMap())
        // B removed and D added at the root: the root is listed again, D is new, A's subtree is reused.
        fs.dirs.remove("B")
        fs.put("", 2, listOf("r.txt" to 5L), listOf("A", "D"))
        fs.put("D", 1, listOf("d1" to 1L), emptyList())
        fs.listed.clear()
        val second = IncrementalScanner.scan("", null, fs, first.dirs)
        assertEquals(setOf("", "D"), fs.listed.toSet())
        assertTrue("B" !in second.dirs)
        assertEquals(136L, total(second))
    }

    @Test fun unknownModificationTimesAndAnEmptyCacheForceAListing() {
        val fs = tree()
        val first = IncrementalScanner.scan("", null, fs, emptyMap())
        fs.listed.clear()
        IncrementalScanner.scan("", null, fs, emptyMap()) // full rescan
        assertEquals(4, fs.listed.size)
        val noTimes = object : DirSource {
            override fun modified(path: String, id: String?): Long? = null
            override fun list(path: String, id: String?): CachedDir? = fs.dirs[path]
        }
        assertEquals(4, IncrementalScanner.scan("", null, noTimes, first.dirs).listed)
    }

    @Test fun unreadableFoldersAreSkippedAndCancellationStops() {
        val fs = tree()
        fs.dirs.remove("A") // listed by the root, but unreadable now
        val result = IncrementalScanner.scan("", null, fs, emptyMap())
        assertTrue("A" !in result.dirs && "A/C" !in result.dirs)
        assertEquals(12L, total(result))
        val cancelled = IncrementalScanner.scan("", null, tree(), emptyMap(), isCancelled = { true })
        assertTrue(cancelled.dirs.isEmpty())
    }

    @Test fun scanRootsCanSitDeeperInTheMap() {
        val fs = FakeTree().apply {
            put("Download/Telegram", 1, listOf("t.pdf" to 3L), listOf("Sub"))
            put("Download/Telegram/Sub", 1, listOf("s.zip" to 4L), emptyList())
        }
        val result = IncrementalScanner.scan("Download/Telegram", "root-id", fs, emptyMap())
        val paths = IncrementalScanner.files(result) { _, _ -> FileRef.Media(0) }.map { it.path }.toSet()
        assertEquals(setOf("Download/Telegram/t.pdf", "Download/Telegram/Sub/s.zip"), paths)
    }
}
