package app.slidetodelete.data.move

import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.MoveItemEntity
import app.slidetodelete.data.db.MoveKind
import app.slidetodelete.data.db.MoveResult
import app.slidetodelete.data.db.MoveState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** An in-memory destination with switches for every failure the copier must survive. */
class FakeTarget : MoveTarget {
    data class Node(val parent: String, var name: String, val isFolder: Boolean, var bytes: ByteArray = ByteArray(0), var modified: Long = 0)

    val nodes = LinkedHashMap<String, Node>()
    private var next = 0
    var available = true
    var free: Long? = Long.MAX_VALUE
    var revoked = false

    /** Flips a byte of what is written (the device returns different bytes). */
    var corruptWrites = false

    /** Drops the last byte when the file is closed (incomplete write). */
    var truncateOnClose = false

    /** Throws after this many bytes were written and marks the drive gone (pulled mid-copy). */
    var unplugAfterBytes: Long? = null

    /** Throws ENOSPC after this many bytes, drive still there. */
    var fullAfterBytes: Long? = null

    /** Deleting fails (the drive is gone). */
    var deleteFails = false

    init {
        nodes["root"] = Node("", "", true)
    }

    private fun guard() {
        if (revoked) throw SecurityException("revoked")
        if (!available) throw IOException("not mounted")
    }

    fun filesIn(path: List<String>): List<Node> {
        var current = "root"
        for (segment in path) current = nodes.entries.firstOrNull { it.value.parent == current && it.value.isFolder && it.value.name == segment }?.key ?: return emptyList()
        return nodes.values.filter { it.parent == current && !it.isFolder }
    }

    fun put(path: List<String>, name: String, bytes: ByteArray) {
        val folder = folder(path)
        nodes["n${next++}"] = Node(folder, name, false, bytes)
    }

    override fun isAvailable() = available && !revoked

    override fun freeBytes(): Long? = free

    override fun folder(segments: List<String>): String {
        guard()
        var current = "root"
        for (segment in segments) {
            current = nodes.entries.firstOrNull { it.value.parent == current && it.value.isFolder && it.value.name.equals(segment, true) }?.key
                ?: "n${next++}".also { nodes[it] = Node(current, segment, true) }
        }
        return current
    }

    override fun children(folder: String): List<TargetEntry> {
        guard()
        return nodes.entries.filter { it.value.parent == folder }.map { TargetEntry(it.key, it.value.name, it.value.bytes.size.toLong(), it.value.isFolder) }
    }

    override fun create(folder: String, name: String, mimeType: String): TargetEntry {
        guard()
        var unique = name
        var n = 1
        while (nodes.values.any { it.parent == folder && it.name == unique }) unique = "$name ($n)".also { n++ }
        val handle = "n${next++}"
        nodes[handle] = Node(folder, unique, false)
        return TargetEntry(handle, unique, 0)
    }

    override fun openWrite(handle: String): OutputStream {
        guard()
        val node = nodes[handle] ?: throw IOException("gone")
        return object : OutputStream() {
            val buffer = ByteArrayOutputStream()
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) {
                guard()
                unplugAfterBytes?.let { limit ->
                    if (buffer.size() + len > limit) {
                        available = false
                        throw IOException("EIO")
                    }
                }
                fullAfterBytes?.let { limit -> if (buffer.size() + len > limit) throw IOException("write failed: ENOSPC (No space left on device)") }
                buffer.write(b, off, len)
                node.bytes = buffer.toByteArray()
            }
            override fun close() {
                var bytes = buffer.toByteArray()
                if (corruptWrites && bytes.isNotEmpty()) bytes = bytes.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
                if (truncateOnClose && bytes.isNotEmpty()) bytes = bytes.copyOf(bytes.size - 1)
                node.bytes = bytes
            }
        }
    }

    override fun openRead(handle: String): InputStream {
        guard()
        return ByteArrayInputStream(nodes[handle]?.bytes ?: throw IOException("gone"))
    }

    override fun size(handle: String): Long? = if (!available) null else nodes[handle]?.bytes?.size?.toLong()

    override fun rename(handle: String, name: String): TargetEntry {
        guard()
        val node = nodes[handle] ?: throw IOException("gone")
        var unique = name
        var n = 1
        while (nodes.entries.any { it.key != handle && it.value.parent == node.parent && it.value.name == unique }) unique = "$name ($n)".also { n++ }
        node.name = unique
        return TargetEntry(handle, unique, node.bytes.size.toLong())
    }

    override fun delete(handle: String): Boolean {
        if (deleteFails || !available) return false
        return nodes.remove(handle) != null
    }

    override fun setModified(handle: String, millis: Long): Boolean {
        nodes[handle]?.modified = millis
        return true
    }
}

class FakeSource(var bytes: ByteArray, var modified: Long = 1_000L) : MoveSource {
    var gone = false
    var unreadable = false

    /** Bytes served differ from [bytes] in length (the file grew while being read). */
    var extraOnRead = 0

    override fun stat(item: MoveItemEntity): SourceStat? = if (gone) null else SourceStat(bytes.size.toLong(), modified)

    override fun open(item: MoveItemEntity): InputStream {
        if (unreadable) throw SecurityException("no")
        return ByteArrayInputStream(bytes + ByteArray(extraOnRead))
    }
}

class MoveCopierTest {

    private val content = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val target = FakeTarget()
    private val source = FakeSource(content)
    private val temps = ArrayList<String>()

    private fun item(id: Long = 7, name: String = "report.pdf", path: String = "Download/Work/") = MoveItemEntity(
        id = id,
        kind = MoveKind.FILE,
        backend = FileBackend.LOCAL,
        sourceLocation = "/storage/emulated/0/$path$name",
        parentLocation = "/storage/emulated/0/$path",
        displayName = name,
        relativePath = path,
        sourceVolume = "primary",
        sizeBytes = content.size.toLong(),
        modifiedMillis = 1_000L,
        sourceKey = "test",
        state = MoveState.COPYING,
        createdAtMillis = 0,
        updatedAtMillis = 0,
    )

    private fun copy(it: MoveItemEntity = item(), cancelAfter: Int? = null): CopyOutcome = runBlocking {
        var calls = 0
        MoveCopier(source, target).copy(it, onTempCreated = { temps += it }, checkCancelled = {
            if (cancelAfter != null && ++calls > cancelAfter) throw CancellationException("stop")
        })
    }

    private val folder = listOf(MovePaths.TOP_FOLDER, "Download", "Work")

    private fun noTempLeft() = assertTrue(target.nodes.values.none { it.name.startsWith(".slidetodelete-move-") })

    @Test fun copiesVerifiesAndKeepsTheFolderStructure() {
        val outcome = copy() as CopyOutcome.Verified
        assertEquals(MoveResult.COPIED, outcome.result)
        assertEquals("report.pdf", outcome.name)
        val files = target.filesIn(folder)
        assertEquals(1, files.size)
        assertTrue(files[0].bytes.contentEquals(content))
        assertEquals(1_000L, files[0].modified)
        assertEquals(MoveCopier.sha256(ByteArrayInputStream(content)), outcome.sha256)
        assertEquals(1, temps.size) // The temp handle was journalled before writing.
        noTempLeft()
    }

    @Test fun hashMismatchDeletesTheCopy() {
        target.corruptWrites = true
        assertEquals(CopyOutcome.Failed(MoveResult.HASH_MISMATCH), copy())
        assertTrue(target.filesIn(folder).isEmpty())
    }

    @Test fun shortWriteDeletesTheCopy() {
        target.truncateOnClose = true
        assertEquals(CopyOutcome.Failed(MoveResult.SHORT_WRITE), copy())
        assertTrue(target.filesIn(folder).isEmpty())
    }

    @Test fun sourceThatGrewWhileReadingIsNotClaimed() {
        source.extraOnRead = 10
        assertEquals(CopyOutcome.Failed(MoveResult.SOURCE_CHANGED), copy())
        assertTrue(target.filesIn(folder).isEmpty())
    }

    @Test fun identicalFileAlreadyThereIsReusedWithoutWriting() {
        target.put(folder, "report.pdf", content.copyOf())
        val outcome = copy() as CopyOutcome.Verified
        assertEquals(MoveResult.ALREADY_THERE, outcome.result)
        assertEquals(1, target.filesIn(folder).size)
        assertTrue(temps.isEmpty())
    }

    @Test fun differentFileWithTheSameNameIsNeverOverwritten() {
        val theirs = content.copyOf().also { it[0] = 99 }
        target.put(folder, "report.pdf", theirs)
        val outcome = copy() as CopyOutcome.Verified
        assertEquals(MoveResult.RENAMED, outcome.result)
        assertEquals("report (1).pdf", outcome.name)
        val files = target.filesIn(folder).associateBy { it.name }
        assertTrue(files.getValue("report.pdf").bytes.contentEquals(theirs))
        assertTrue(files.getValue("report (1).pdf").bytes.contentEquals(content))
    }

    @Test fun nameClashIsCaseInsensitiveLikeFat() {
        target.put(folder, "REPORT.PDF", ByteArray(10))
        assertEquals("report (1).pdf", (copy() as CopyOutcome.Verified).name)
    }

    @Test fun unplugMidCopyKeepsTheItemQueuedAndNoFinalFile() {
        target.unplugAfterBytes = 100_000
        target.deleteFails = true
        assertEquals(CopyOutcome.DestinationLost, copy())
        // Only a temp file may remain, and its handle was journalled for cleanup on resume.
        assertTrue(target.filesIn(folder).none { it.name == "report.pdf" })
        assertEquals(1, temps.size)
        assertNotNull(target.nodes[temps[0]])
    }

    @Test fun resumeAfterCrashRemovesTheLeftoverTempAndCopiesAgain() {
        // A previous process died mid-copy and left a partial temp file of this item.
        target.put(folder, MoveNaming.tempName(7), content.copyOf(1000))
        val outcome = copy() as CopyOutcome.Verified
        assertEquals("report.pdf", outcome.name)
        noTempLeft()
        assertEquals(1, target.filesIn(folder).size)
    }

    @Test fun crashAfterRenameIsRecognisedAsAlreadyThere() {
        assertTrue(copy() is CopyOutcome.Verified)
        temps.clear()
        // The DB update after the rename was lost: the item is copied again and finds its own verified copy.
        assertEquals(MoveResult.ALREADY_THERE, (copy() as CopyOutcome.Verified).result)
        assertEquals(1, target.filesIn(folder).size)
    }

    @Test fun noFreeSpaceStopsBeforeWriting() {
        target.free = content.size.toLong()
        assertEquals(CopyOutcome.NoSpace, copy())
        assertTrue(temps.isEmpty())
        assertTrue(target.filesIn(folder).isEmpty())
    }

    @Test fun diskFullDuringWriteRemovesTheTemp() {
        target.fullAfterBytes = 50_000
        assertEquals(CopyOutcome.NoSpace, copy())
        noTempLeft()
    }

    @Test fun revokedPermissionPausesWithoutTouchingAnything() {
        target.revoked = true
        assertEquals(CopyOutcome.DestinationLost, copy())
        assertTrue(temps.isEmpty())
    }

    @Test fun changedOrMissingSourceIsRefused() {
        source.modified = 2_000L
        assertEquals(CopyOutcome.Failed(MoveResult.SOURCE_CHANGED), copy())
        source.modified = 1_000L
        source.gone = true
        assertEquals(CopyOutcome.Failed(MoveResult.SOURCE_CHANGED), copy())
    }

    @Test fun unreadableSourceLeavesNoCopy() {
        source.unreadable = true
        assertEquals(CopyOutcome.Failed(MoveResult.SOURCE_UNREADABLE), copy())
        noTempLeft()
    }

    @Test fun cancellationRemovesTheTempAndRethrows() {
        try {
            copy(cancelAfter = 1)
            fail("expected cancellation")
        } catch (_: CancellationException) {
        }
        noTempLeft()
        assertTrue(target.filesIn(folder).isEmpty())
    }

    @Test fun noSpaceIsRecognisedFromTheErrno() {
        assertTrue(MoveCopier.isNoSpace(IOException("write failed: ENOSPC (No space left on device)")))
        assertFalse(MoveCopier.isNoSpace(IOException("EIO")))
        assertNull(null)
    }
}
