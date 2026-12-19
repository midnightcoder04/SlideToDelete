package app.slidetodelete.data.move

import app.slidetodelete.data.db.MoveItemEntity
import app.slidetodelete.data.db.MoveResult
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** A file as the source reports it now. */
data class SourceStat(val sizeBytes: Long, val modifiedMillis: Long)

/** Read side of a move: the phone copy. Never written to. */
interface MoveSource {
    /** Current size and date of [item]'s file, or null when it is gone. A [modifiedMillis] of 0 means "not known". */
    fun stat(item: MoveItemEntity): SourceStat?

    /** Opens the file for reading (original bytes for media). Throws IOException or SecurityException. */
    fun open(item: MoveItemEntity): InputStream
}

/** One entry in a destination folder. [handle] is opaque (a document URI in the app). */
data class TargetEntry(val handle: String, val name: String, val sizeBytes: Long?, val isFolder: Boolean = false)

/**
 * The destination file system (an SD card or USB drive folder in the app; an in-memory fake in tests). Every
 * method may throw IOException (e.g. the drive was pulled) or SecurityException (permission revoked).
 */
interface MoveTarget {
    /** The drive is mounted and the folder permission is still held. */
    fun isAvailable(): Boolean

    /** Free bytes at the destination, or null when unknown. */
    fun freeBytes(): Long?

    /** The folder at [segments] under the destination root, created when missing. */
    fun folder(segments: List<String>): String

    fun children(folder: String): List<TargetEntry>

    /** Creates an empty file. Never replaces an existing file (the provider picks another name instead). */
    fun create(folder: String, name: String, mimeType: String): TargetEntry

    /** Opens [handle] for writing; closing the stream flushes it to the device (fsync). */
    fun openWrite(handle: String): OutputStream

    fun openRead(handle: String): InputStream

    /** Current size, or null when the file is gone. */
    fun size(handle: String): Long?

    /** Renames; returns the new entry (the provider may adjust the name when it is taken). */
    fun rename(handle: String, name: String): TargetEntry

    /** Deletes a file created by the move. Returns false when it could not be deleted (it may be gone already). */
    fun delete(handle: String): Boolean

    /** Sets the last-modified date where the provider allows it. */
    fun setModified(handle: String, millis: Long): Boolean
}

/** What one copy attempt ended with. */
sealed interface CopyOutcome {
    /** A verified copy exists at [handle] named [name]. [result] is COPIED, RENAMED or ALREADY_THERE. */
    data class Verified(val handle: String, val name: String, val sha256: String, val result: MoveResult) : CopyOutcome

    /** Not copied for [reason]; nothing of ours is left at the destination (or, failing that, the temp is recorded). */
    data class Failed(val reason: MoveResult) : CopyOutcome

    /** Not enough space for this file; the item should stay queued and the queue stop. */
    data object NoSpace : CopyOutcome

    /** The drive or permission went away; the item should stay queued and the queue pause. */
    data object DestinationLost : CopyOutcome
}

/**
 * Copies one file to the destination and verifies it. The phone copy is only read here, never removed (removal lives
 * in `data/delete` and happens after [CopyOutcome.Verified]).
 *
 * Steps: check the source is unchanged and the destination reachable, check free space, find a name (an existing file
 * with the same name and identical content means the copy is already there; a different one makes it "name (1).ext"),
 * write to a temporary name while hashing the source bytes, flush and close, re-read the copy and compare size and
 * SHA-256, rename to the final name, set the date where possible.
 *
 * Interruptions: [onTempCreated] persists the temp handle before any byte is written; on any failure or cancellation
 * the temp file is deleted (when the drive is gone this may fail, and the recorded handle is cleaned up on resume).
 * The final name only ever holds a verified copy, because only a verified temp file is renamed.
 */
class MoveCopier(
    private val source: MoveSource,
    private val target: MoveTarget,
    /** Extra free space left on the destination beyond the file itself. */
    private val spareBytes: Long = SPARE_BYTES,
) {
    suspend fun copy(
        item: MoveItemEntity,
        onTempCreated: suspend (String) -> Unit,
        onProgress: (Long) -> Unit = {},
        checkCancelled: () -> Unit = {},
    ): CopyOutcome {
        val stat = try {
            source.stat(item)
        } catch (_: SecurityException) {
            return CopyOutcome.Failed(MoveResult.SOURCE_UNREADABLE)
        }
        if (stat == null || stat.sizeBytes != item.sizeBytes ||
            (item.modifiedMillis > 0 && stat.modifiedMillis > 0 && stat.modifiedMillis != item.modifiedMillis)
        ) {
            return CopyOutcome.Failed(MoveResult.SOURCE_CHANGED)
        }
        if (!available()) return CopyOutcome.DestinationLost
        val free = try {
            target.freeBytes()
        } catch (_: Exception) {
            null
        }
        if (free != null && free < item.sizeBytes + spareBytes) return CopyOutcome.NoSpace

        val folder: String
        val existing: List<TargetEntry>
        try {
            folder = target.folder(MovePaths.segments(item.relativePath))
            existing = target.children(folder)
        } catch (_: IOException) {
            return if (available()) CopyOutcome.Failed(MoveResult.COPY_FAILED) else CopyOutcome.DestinationLost
        } catch (_: SecurityException) {
            return CopyOutcome.DestinationLost
        }

        // Leftovers of an interrupted earlier attempt of this item (temp names are per item).
        val tempName = MoveNaming.tempName(item.id)
        existing.filter { it.name == tempName }.forEach { runCatching { target.delete(it.handle) } }

        // Pick the name. An equal-size file of a candidate name is compared by content first.
        val wanted = MovePaths.safeName(item.displayName)
        val taken = existing.filter { !it.isFolder }.associateBy { it.name.lowercase() }
        var sourceHash: String? = null
        var finalName: String? = null
        var n = 0
        while (finalName == null) {
            val candidate = MoveNaming.candidate(wanted, n)
            val clash = taken[candidate.lowercase()]
            if (clash == null && existing.none { it.isFolder && it.name.equals(candidate, ignoreCase = true) }) {
                finalName = candidate
            } else if (clash != null && clash.sizeBytes == item.sizeBytes) {
                val theirs = hashTarget(clash.handle, checkCancelled) ?: return failedOrLost(MoveResult.COPY_FAILED)
                val ours = sourceHash ?: (hashSource(item, checkCancelled) ?: return CopyOutcome.Failed(MoveResult.SOURCE_UNREADABLE))
                sourceHash = ours
                if (theirs == ours) return CopyOutcome.Verified(clash.handle, clash.name, ours, MoveResult.ALREADY_THERE)
            }
            n++
            if (n > MAX_CANDIDATES) return CopyOutcome.Failed(MoveResult.COPY_FAILED)
        }

        // Write to the temp name, hashing the source bytes as they are read.
        val temp = try {
            target.create(folder, tempName, item.mimeType ?: OCTET_STREAM)
        } catch (_: IOException) {
            return failedOrLost(MoveResult.COPY_FAILED)
        } catch (_: SecurityException) {
            return CopyOutcome.DestinationLost
        }
        onTempCreated(temp.handle)
        var keepTemp = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            try {
                source.open(item).use { input ->
                    target.openWrite(temp.handle).use { output ->
                        val buffer = ByteArray(BUFFER)
                        while (true) {
                            checkCancelled()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            written += read
                            onProgress(written)
                        }
                    }
                }
            } catch (e: IOException) {
                if (!available()) {
                    keepTemp = !tryDelete(temp.handle)
                    return CopyOutcome.DestinationLost
                }
                return if (isNoSpace(e)) CopyOutcome.NoSpace else CopyOutcome.Failed(MoveResult.COPY_FAILED)
            } catch (_: SecurityException) {
                // Either side: reading the phone copy was refused, or the destination grant was revoked.
                if (!available()) {
                    keepTemp = !tryDelete(temp.handle)
                    return CopyOutcome.DestinationLost
                }
                return CopyOutcome.Failed(MoveResult.SOURCE_UNREADABLE)
            }
            if (written != item.sizeBytes) return CopyOutcome.Failed(MoveResult.SOURCE_CHANGED)
            val hash = digest.digest().toHex()
            if (sourceHash != null && sourceHash != hash) return CopyOutcome.Failed(MoveResult.SOURCE_CHANGED)

            // Verify by reading the copy back.
            val size = try {
                target.size(temp.handle)
            } catch (_: Exception) {
                null
            }
            if (size == null) return failedOrLost(MoveResult.SHORT_WRITE)
            if (size != written) return CopyOutcome.Failed(MoveResult.SHORT_WRITE)
            val copyHash = hashTarget(temp.handle, checkCancelled) ?: return failedOrLost(MoveResult.HASH_MISMATCH)
            if (copyHash != hash) return CopyOutcome.Failed(MoveResult.HASH_MISMATCH)

            val final = try {
                target.rename(temp.handle, finalName)
            } catch (_: IOException) {
                return failedOrLost(MoveResult.COPY_FAILED)
            } catch (_: SecurityException) {
                return CopyOutcome.DestinationLost
            }
            keepTemp = true // Renamed: the temp name no longer exists, the file is the verified copy.
            if (target.size(final.handle) != written) {
                // Should never happen; do not claim a copy we cannot see. Leave the verified file where it is.
                return failedOrLost(MoveResult.COPY_FAILED)
            }
            if (item.modifiedMillis > 0) runCatching { target.setModified(final.handle, item.modifiedMillis) }
            val result = if (final.name == wanted) MoveResult.COPIED else MoveResult.RENAMED
            return CopyOutcome.Verified(final.handle, final.name, hash, result)
        } finally {
            if (!keepTemp) tryDelete(temp.handle)
        }
    }

    private fun failedOrLost(reason: MoveResult): CopyOutcome =
        if (available()) CopyOutcome.Failed(reason) else CopyOutcome.DestinationLost

    private fun available(): Boolean = try {
        target.isAvailable()
    } catch (_: Exception) {
        false
    }

    private fun tryDelete(handle: String): Boolean = try {
        target.delete(handle) || (available() && target.size(handle) == null)
    } catch (_: Exception) {
        false
    }

    private fun hashSource(item: MoveItemEntity, checkCancelled: () -> Unit): String? = try {
        source.open(item).use { sha256(it, checkCancelled) }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private fun hashTarget(handle: String, checkCancelled: () -> Unit): String? = try {
        target.openRead(handle).use { sha256(it, checkCancelled) }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    companion object {
        /** Kept free on the destination beyond the file: file-system metadata and some slack. */
        const val SPARE_BYTES = 1_048_576L
        private const val BUFFER = 256 * 1024
        private const val MAX_CANDIDATES = 1_000
        private const val OCTET_STREAM = "application/octet-stream"

        fun sha256(input: InputStream, checkCancelled: () -> Unit = {}): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(BUFFER)
            while (true) {
                checkCancelled()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
            return digest.digest().toHex()
        }

        internal fun isNoSpace(e: IOException): Boolean {
            val text = generateSequence<Throwable>(e) { it.cause }.joinToString(" ") { it.message.orEmpty() }
            return "ENOSPC" in text || "No space left" in text
        }

        private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}
