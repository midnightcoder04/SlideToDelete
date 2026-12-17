package app.slidetodelete.data.analysis

import java.io.InputStream
import java.security.MessageDigest

/** Random-access, read-only view of a file's bytes, so hashing is testable on plain byte arrays. */
interface ByteSource {
    val size: Long

    /** Reads up to [length] bytes at [position] into [buffer] at [offset]; returns the count, or -1 at the end. */
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int
}

class ByteArraySource(private val bytes: ByteArray) : ByteSource {
    override val size: Long get() = bytes.size.toLong()

    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (position >= bytes.size) return -1
        val n = minOf(length.toLong(), bytes.size - position).toInt()
        System.arraycopy(bytes, position.toInt(), buffer, offset, n)
        return n
    }
}

/**
 * Content hashes for exact-duplicate detection. Both are SHA-256 hex strings.
 *
 * - [partialHash] reads at most three [CHUNK]-sized pieces (head, middle, tail) plus the size. Equal partial
 *   hashes only mean "worth comparing in full"; they never prove a duplicate.
 * - [fullHash] reads every byte. Only a full-hash match is ever reported as a duplicate.
 */
object ContentHasher {
    const val CHUNK = 64 * 1024

    fun partialHash(source: ByteSource): String {
        val digest = MessageDigest.getInstance(ALGORITHM)
        val size = source.size
        digest.update(longBytes(size))
        val buffer = ByteArray(CHUNK)
        if (size <= 3L * CHUNK) {
            digestRange(source, 0, size, digest, buffer)
        } else {
            digestRange(source, 0, CHUNK.toLong(), digest, buffer)
            digestRange(source, size / 2 - CHUNK / 2, CHUNK.toLong(), digest, buffer)
            digestRange(source, size - CHUNK, CHUNK.toLong(), digest, buffer)
        }
        return digest.digest().toHex()
    }

    /** [checkCancelled] runs between buffers and may throw to abort a long read. */
    fun fullHash(source: ByteSource, checkCancelled: () -> Unit = {}): String {
        val digest = MessageDigest.getInstance(ALGORITHM)
        val buffer = ByteArray(STREAM_BUFFER)
        var position = 0L
        while (true) {
            checkCancelled()
            val n = source.read(position, buffer, 0, buffer.size)
            if (n <= 0) break
            digest.update(buffer, 0, n)
            position += n
        }
        return digest.digest().toHex()
    }

    /** Full hash of a stream; same result as [fullHash] over the same bytes. Does not close [input]. */
    fun fullHash(input: InputStream, checkCancelled: () -> Unit = {}): String {
        val digest = MessageDigest.getInstance(ALGORITHM)
        val buffer = ByteArray(STREAM_BUFFER)
        while (true) {
            checkCancelled()
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
        return digest.digest().toHex()
    }

    private fun digestRange(source: ByteSource, start: Long, length: Long, digest: MessageDigest, buffer: ByteArray) {
        var position = start
        val end = start + length
        while (position < end) {
            val n = source.read(position, buffer, 0, minOf(buffer.size.toLong(), end - position).toInt())
            if (n <= 0) break
            digest.update(buffer, 0, n)
            position += n
        }
    }

    private fun longBytes(v: Long) = ByteArray(8) { i -> (v ushr (56 - 8 * i)).toByte() }

    private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    private const val ALGORITHM = "SHA-256"
    private const val STREAM_BUFFER = 128 * 1024
}

/** One indexed item as far as duplicate hashing is concerned. */
data class HashEntry(
    val id: Long,
    val sizeBytes: Long,
    val partialHash: String?,
    val fullHash: String?,
    val failed: Boolean = false,
)

/**
 * Exact-duplicate grouping in three stages, so most files are never read: group by size, then by partial hash
 * within size collisions, then by full hash within partial collisions. Zero-byte and failed items never match.
 */
object DuplicateGrouper {

    /** Items that share their size with another readable item and have no partial hash yet. */
    fun needingPartial(entries: Collection<HashEntry>): List<Long> =
        entries.filter { it.sizeBytes > 0 && !it.failed }
            .groupBy { it.sizeBytes }
            .values.filter { it.size > 1 }
            .flatMap { group -> group.filter { it.partialHash == null }.map { it.id } }
            .sorted()

    /** Items that share size and partial hash with another item and have no full hash yet. */
    fun needingFull(entries: Collection<HashEntry>): List<Long> =
        entries.filter { it.sizeBytes > 0 && !it.failed && it.partialHash != null }
            .groupBy { it.sizeBytes to it.partialHash }
            .values.filter { it.size > 1 }
            .flatMap { group -> group.filter { it.fullHash == null }.map { it.id } }
            .sorted()

    /** Groups of two or more items with the same size and full hash, each sorted by id, largest groups first. */
    fun groups(entries: Collection<HashEntry>): List<List<Long>> =
        entries.filter { it.sizeBytes > 0 && !it.failed && it.fullHash != null }
            .groupBy { it.sizeBytes to it.fullHash }
            .values.filter { it.size > 1 }
            .map { group -> group.map { it.id }.sorted() }
            .sortedWith(compareByDescending<List<Long>> { it.size }.thenBy { it.first() })
}
