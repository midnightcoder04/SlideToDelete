package app.slidetodelete.data.delete

import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.FileTrashEntity
import app.slidetodelete.data.db.TrashRecordState
import app.slidetodelete.data.files.APP_TRASH_DIR_NAME
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path

class InMemoryTrashStore : TrashRecordStore {
    val rows = linkedMapOf<Long, FileTrashEntity>()
    private var next = 1L
    override suspend fun insert(record: FileTrashEntity): Long {
        val id = next++
        rows[id] = record.copy(id = id)
        return id
    }
    override suspend fun update(record: FileTrashEntity) {
        check(record.id in rows) { "update of unknown ${record.id}" }
        rows[record.id] = record
    }
    override suspend fun delete(id: Long) {
        rows.remove(id)
    }
    override suspend fun get(id: Long) = rows[id]
    override suspend fun all() = rows.values.toList()
}

/** File ops that fail at a chosen step, to check that a failure never loses both copies. */
class FailingOps(
    private val atomic: Boolean = true,
    private val atomicIoError: Boolean = false,
    private val failCopy: Boolean = false,
    private val corruptCopy: Boolean = false,
    private val failDelete: Boolean = false,
    /** Delete throws, but the file is gone anyway (removed concurrently). */
    private val vanishOnDelete: Boolean = false,
    private val failLink: Boolean = false,
) : LocalFileOps {
    override fun atomicMove(source: Path, target: Path) {
        if (atomicIoError) throw IOException("EIO")
        if (!atomic) throw AtomicMoveNotSupportedException(source.toString(), target.toString(), "cross-device")
        LocalFileOps.Default.atomicMove(source, target)
    }

    override fun link(target: Path, source: Path) {
        if (failLink) throw IOException("hard links not supported")
        super.link(target, source)
    }

    override fun copy(source: Path, target: Path) {
        if (failCopy) {
            Files.write(target, byteArrayOf(1, 2)) // a partial file is left behind
            throw IOException("disk full")
        }
        LocalFileOps.Default.copy(source, target)
        if (corruptCopy) Files.write(target, Files.readAllBytes(target).also { it[0] = (it[0] + 1).toByte() })
    }

    override fun delete(path: Path) {
        if (vanishOnDelete) {
            Files.deleteIfExists(path)
            throw IOException("reported failure after deleting")
        }
        if (failDelete) throw IOException("read-only")
        LocalFileOps.Default.delete(path)
    }
}

class LocalFileTrashTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var volume: File
    private lateinit var appData: File
    private lateinit var store: InMemoryTrashStore
    private var now = 1_000_000L

    @Before fun setUp() {
        volume = tmp.newFolder("volume")
        appData = File(volume, "Android/data/app.slidetodelete").apply { mkdirs() }
        store = InMemoryTrashStore()
    }

    private fun trash(ops: LocalFileOps = LocalFileOps.Default) = LocalFileTrash(
        store = store,
        allowedRoots = { listOf(volume) },
        protectedRoots = { listOf(appData) },
        trashDirFor = { File(volume, APP_TRASH_DIR_NAME) },
        clock = { now },
        ops = ops,
    )

    private fun file(path: String, content: String = "content of $path"): File =
        File(volume, path).apply { parentFile.mkdirs(); writeText(content) }

    private fun trashDir() = File(volume, APP_TRASH_DIR_NAME)

    private fun trashedFiles() = trashDir().listFiles().orEmpty().filter { it.name != ".nomedia" }

    @Test fun moveRecordsOriginalAndKeepsContent() = runTest {
        val f = file("Download/report.pdf", "hello")
        val outcome = trash().moveToTrash(f, expectedSize = 5)
        val record = (outcome as TrashOutcome.Done).record
        assertFalse(f.exists())
        assertEquals(TrashRecordState.TRASHED, record.state)
        assertEquals(FileBackend.LOCAL, record.backend)
        assertEquals(f.parentFile.absolutePath, record.originalParent)
        assertEquals("report.pdf", record.originalName)
        assertEquals(5L, record.sizeBytes)
        assertEquals(now, record.trashedAtMillis)
        assertEquals("hello", File(record.trashedLocation).readText())
        assertTrue(File(trashDir(), ".nomedia").exists())
        assertEquals(listOf(record), store.all())
    }

    @Test fun restorePutsItBackAndDropsTheRecord() = runTest {
        val f = file("Download/a.txt", "A")
        val record = (trash().moveToTrash(f) as TrashOutcome.Done).record
        val outcome = trash().restore(record) as RestoreOutcome.Restored
        assertEquals(f.absolutePath, outcome.location)
        assertFalse(outcome.renamed)
        assertEquals("A", f.readText())
        assertTrue(store.all().isEmpty())
        assertTrue(trashedFiles().isEmpty())
    }

    @Test fun restoreNeverOverwritesAFileThatTookTheName() = runTest {
        val f = file("Download/a.txt", "old")
        val record = (trash().moveToTrash(f) as TrashOutcome.Done).record
        file("Download/a.txt", "new")
        val outcome = trash().restore(record) as RestoreOutcome.Restored
        assertTrue(outcome.renamed)
        assertEquals("new", f.readText())
        assertEquals("old", File(f.parentFile, "a (restored).txt").readText())
        assertEquals(File(f.parentFile, "a (restored).txt").absolutePath, outcome.location)
    }

    @Test fun restoreRecreatesAMissingFolder() = runTest {
        val f = file("Documents/old/x.txt", "x")
        val record = (trash().moveToTrash(f) as TrashOutcome.Done).record
        f.parentFile.delete()
        trash().restore(record)
        assertEquals("x", f.readText())
    }

    @Test fun purgeDeletesTheTrashedFileAndRecordOnly() = runTest {
        val keep = file("Download/keep.txt")
        val f = file("Download/gone.txt")
        val record = (trash().moveToTrash(f) as TrashOutcome.Done).record
        assertTrue(trash().purge(record))
        assertFalse(File(record.trashedLocation).exists())
        assertTrue(store.all().isEmpty())
        assertTrue(keep.exists())
        // Purging a record whose file is already gone just drops the record.
        val g = (trash().moveToTrash(file("Download/g.txt")) as TrashOutcome.Done).record
        File(g.trashedLocation).delete()
        assertTrue(trash().purge(g))
        assertTrue(store.all().isEmpty())
    }

    @Test fun purgeRefusesPathsOutsideTheTrash() = runTest {
        val victim = file("Download/victim.txt")
        val forged = FileTrashEntity(
            id = 99, backend = FileBackend.LOCAL, state = TrashRecordState.TRASHED, treeUri = null,
            originalParent = volume.path, originalName = "x", trashedLocation = victim.absolutePath, sizeBytes = 1, trashedAtMillis = 0,
        )
        assertFalse(trash().purge(forged))
        assertTrue(victim.exists())
    }

    @Test fun copyFallbackWhenRenameIsImpossible() = runTest {
        val f = file("Download/big.bin", "x".repeat(10_000))
        val record = (trash(FailingOps(atomic = false)).moveToTrash(f) as TrashOutcome.Done).record
        assertFalse(f.exists())
        assertEquals("x".repeat(10_000), File(record.trashedLocation).readText())
        assertTrue(trashedFiles().none { it.name.endsWith(".part") })
    }

    @Test fun failedCopyLeavesTheOriginalAndNoLeftovers() = runTest {
        val f = file("Download/a.txt", "precious")
        val outcome = trash(FailingOps(atomic = false, failCopy = true)).moveToTrash(f)
        assertEquals(TrashOutcome.Failed(TrashFailure.MOVE_FAILED), outcome)
        assertEquals("precious", f.readText())
        assertTrue(trashedFiles().isEmpty())
        assertTrue(store.all().isEmpty())
    }

    @Test fun corruptCopyIsRejectedByVerification() = runTest {
        val f = file("Download/a.txt", "precious")
        val outcome = trash(FailingOps(atomic = false, corruptCopy = true)).moveToTrash(f)
        assertEquals(TrashOutcome.Failed(TrashFailure.MOVE_FAILED), outcome)
        assertEquals("precious", f.readText())
        assertTrue(trashedFiles().isEmpty())
    }

    @Test fun undeletableOriginalKeepsTheOriginalAndDropsTheCopy() = runTest {
        val f = file("Download/a.txt", "precious")
        val outcome = trash(FailingOps(atomic = false, failDelete = true)).moveToTrash(f)
        assertEquals(TrashOutcome.Failed(TrashFailure.MOVE_FAILED), outcome)
        assertEquals("precious", f.readText())
        assertTrue(trashedFiles().isEmpty())
        assertTrue(store.all().isEmpty())
    }

    @Test fun changedFilesAreLeftAlone() = runTest {
        val f = file("Download/a.txt", "12345")
        assertEquals(TrashOutcome.Failed(TrashFailure.CHANGED), trash().moveToTrash(f, expectedSize = 4))
        assertEquals(TrashOutcome.Failed(TrashFailure.CHANGED), trash().moveToTrash(f, expectedModifiedMillis = f.lastModified() + 5_000))
        assertEquals(TrashOutcome.Failed(TrashFailure.CHANGED), trash().moveToTrash(File(volume, "Download/missing.txt")))
        assertTrue(f.exists())
    }

    @Test fun refusesDirectoriesSymlinksAppDataTrashAndOutsideRoots() = runTest {
        val dir = File(volume, "Download/folder").apply { mkdirs() }
        assertEquals(TrashOutcome.Failed(TrashFailure.NOT_ALLOWED), trash().moveToTrash(dir))

        val outside = tmp.newFile("outside.txt").apply { writeText("o") }
        assertEquals(TrashOutcome.Failed(TrashFailure.NOT_ALLOWED), trash().moveToTrash(outside))

        val link = File(volume, "Download/link.txt")
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        assertEquals(TrashOutcome.Failed(TrashFailure.NOT_ALLOWED), trash().moveToTrash(link))

        // A folder symlink inside the volume pointing outside: files reached through it resolve outside.
        val linkedDir = File(volume, "Download/linkdir")
        Files.createSymbolicLink(linkedDir.toPath(), outside.parentFile.toPath())
        assertEquals(TrashOutcome.Failed(TrashFailure.NOT_ALLOWED), trash().moveToTrash(File(linkedDir, "outside.txt")))

        val own = File(appData, "db.sqlite").apply { writeText("d") }
        assertEquals(TrashOutcome.Failed(TrashFailure.NOT_ALLOWED), trash().moveToTrash(own))

        val record = (trash().moveToTrash(file("Download/t.txt")) as TrashOutcome.Done).record
        assertEquals(TrashOutcome.Failed(TrashFailure.NOT_ALLOWED), trash().moveToTrash(File(record.trashedLocation)))

        assertTrue(outside.exists() && link.exists() && own.exists() && File(record.trashedLocation).exists())
        assertEquals(1, store.all().size)
    }

    @Test fun permanentDeleteHasTheSameChecks() {
        val f = file("Download/a.txt", "abc")
        assertEquals(TrashFailure.CHANGED, trash().deletePermanently(f, expectedSize = 99))
        assertTrue(f.exists())
        assertNull(trash().deletePermanently(f, expectedSize = 3))
        assertFalse(f.exists())
        val outside = tmp.newFile("o.txt")
        assertEquals(TrashFailure.NOT_ALLOWED, trash().deletePermanently(outside))
        assertTrue(outside.exists())
    }

    @Test fun reconcileRemovesAnIncompleteCopyWhenTheOriginalIsIntact() = runTest {
        // Crash mid-copy: the original is intact, the trashed copy is short.
        val f = file("Download/a.txt", "orig")
        val trashed = File(trashDir().apply { mkdirs() }, "123-abc").apply { writeText("or") }
        val part = File(trashDir(), "123-abc.77.part").apply { writeText("o") }
        store.insert(pendingRecord(f, trashed))
        trash().reconcile()
        assertEquals("orig", f.readText())
        assertFalse(trashed.exists())
        assertFalse(part.exists())
        assertTrue(store.all().isEmpty())
    }

    @Test fun reconcileNeverDeletesACompleteCopyEvenIfTheNameIsTakenAgain() = runTest {
        // The move finished, then a new file was saved under the same name before the app restarted.
        val f = file("Download/a.txt", "a brand new file")
        val trashed = File(trashDir().apply { mkdirs() }, "456-def").apply { writeText("orig") }
        store.insert(pendingRecord(f, trashed))
        trash().reconcile()
        assertEquals(TrashRecordState.TRASHED, store.all().single().state)
        assertEquals("orig", trashed.readText())
        assertEquals("a brand new file", f.readText())
    }

    @Test fun reconcileKeepsACompletedMove() = runTest {
        // Crash after the rename but before the record was marked TRASHED.
        val f = File(volume, "Download/b.txt")
        val trashed = File(trashDir().apply { mkdirs() }, "456-def").apply { writeText("orig") }
        store.insert(pendingRecord(f, trashed))
        trash().reconcile()
        assertEquals(TrashRecordState.TRASHED, store.all().single().state)
        assertTrue(trashed.exists())
    }

    @Test fun reconcileLeavesMovesOfTheCurrentProcessAlone() = runTest {
        val f = file("Download/a.txt", "orig")
        val trashed = File(trashDir().apply { mkdirs() }, "789-xyz").apply { writeText("or") }
        store.insert(pendingRecord(f, trashed))
        trash().reconcile(startedBefore = now) // record was written at `now`: in flight
        assertTrue(trashed.exists())
        assertEquals(TrashRecordState.PENDING, store.all().single().state)
    }

    @Test fun failedRenameWithAnIoErrorLeavesTheOriginal() = runTest {
        val f = file("Download/a.txt", "precious")
        assertEquals(TrashOutcome.Failed(TrashFailure.MOVE_FAILED), trash(FailingOps(atomicIoError = true)).moveToTrash(f))
        assertEquals("precious", f.readText())
        assertTrue(store.all().isEmpty())
    }

    @Test fun sourceVanishingDuringDeleteKeepsTheCopy() = runTest {
        val f = file("Download/a.txt", "precious")
        val record = (trash(FailingOps(atomic = false, vanishOnDelete = true)).moveToTrash(f) as TrashOutcome.Done).record
        assertFalse(f.exists())
        assertEquals("precious", File(record.trashedLocation).readText())
    }

    @Test fun restoreWithoutHardLinksCopiesExclusivelyAndKeepsOtherFiles() = runTest {
        val f = file("Download/a.txt", "old")
        val record = (trash().moveToTrash(f) as TrashOutcome.Done).record
        val neighbour = file("Download/a.txt.part", "a browser's partial download")
        val outcome = trash(FailingOps(failLink = true)).restore(record) as RestoreOutcome.Restored
        assertEquals("old", f.readText())
        assertEquals(f.absolutePath, outcome.location)
        assertEquals("a browser's partial download", neighbour.readText())
        assertFalse(File(record.trashedLocation).exists())
    }

    @Test fun restoreFailureKeepsTheTrashedCopy() = runTest {
        val f = file("Download/a.txt", "old")
        val record = (trash().moveToTrash(f) as TrashOutcome.Done).record
        val outcome = trash(FailingOps(failLink = true, failCopy = true)).restore(record)
        assertEquals(RestoreOutcome.Failed(TrashFailure.MOVE_FAILED), outcome)
        assertEquals("old", File(record.trashedLocation).readText())
        assertFalse(f.exists())
        assertEquals(1, store.all().size)
    }

    private fun pendingRecord(original: File, trashed: File) = FileTrashEntity(
        backend = FileBackend.LOCAL, state = TrashRecordState.PENDING, treeUri = null,
        originalParent = original.parentFile.absolutePath, originalName = original.name,
        trashedLocation = trashed.absolutePath, sizeBytes = 4, trashedAtMillis = now,
    )
}

class EmptyFolderRemoverTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test fun removesOnlyTreesWithoutFiles() {
        val volume = tmp.newFolder("vol")
        val protectedDir = File(volume, "Android/data").apply { mkdirs() }
        val remover = EmptyFolderRemover(allowedRoots = { listOf(volume) }, protectedRoots = { listOf(protectedDir) })

        val empty = File(volume, "a/b/c").apply { mkdirs() }
        assertTrue(remover.remove(File(volume, "a")))
        assertFalse(File(volume, "a").exists())
        assertFalse(empty.exists())

        val withFile = File(volume, "d/e").apply { mkdirs() }
        File(withFile, "keep.txt").writeText("k")
        assertFalse(remover.remove(File(volume, "d")))
        assertTrue(File(withFile, "keep.txt").exists())
        assertTrue(File(volume, "d/e").exists())

        val outside = tmp.newFolder("outsideEmpty")
        val withLink = File(volume, "f").apply { mkdirs() }
        Files.createSymbolicLink(File(withLink, "l").toPath(), outside.toPath())
        assertFalse(remover.remove(withLink))
        assertTrue(outside.exists())

        assertFalse(remover.remove(outside))
        assertFalse(remover.remove(volume))
        assertFalse(remover.remove(File(protectedDir, "x").apply { mkdirs() }))
        // A folder that contains a protected one is refused before anything inside is touched.
        val inner = File(protectedDir, "com.example/empty").apply { mkdirs() }
        assertFalse(remover.remove(File(volume, "Android")))
        assertTrue(inner.exists())
    }
}

class PathRulesTest {
    @Test fun containmentIgnoresCaseAndRespectsSegments() {
        val data = java.nio.file.Paths.get("/storage/emulated/0/Android/data")
        assertTrue(java.nio.file.Paths.get("/storage/emulated/0/android/DATA/x").isWithin(data))
        assertTrue(data.isWithin(data))
        assertFalse(java.nio.file.Paths.get("/storage/emulated/0/Android/database").isWithin(data))
        assertTrue(java.nio.file.Paths.get("/v/.slidetodeletetrash/f").hasSegment(APP_TRASH_DIR_NAME))
    }
}
