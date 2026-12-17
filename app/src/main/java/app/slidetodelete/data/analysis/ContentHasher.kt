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

/**
 * Where a cached hash came from (column `media_analysis.hash_source`, schema v5).
 *
 * On Android 10+ an app without ACCESS_MEDIA_LOCATION reads location-redacted bytes, so two photos that differ
 * only in their GPS tags would hash alike. Only hashes read through `MediaStore.setRequireOriginal` are trusted.
 */
object HashSource {
    /** Not hashed under the current rules (including every row from before schema v5, whose hashes were wiped). */
    const val NONE = 0

    /** Hashed from the original, unredacted bytes. The only source a duplicate may be claimed on. */
    const val ORIGINAL = 1

    /**
     * Original bytes were withheld (ACCESS_MEDIA_LOCATION missing or revoked). Never reported as a duplicate; the
     * duplicates view says how many items could not be checked. Retried once original access is available.
     */
    const val UNAVAILABLE = 2
}

/** What reading one item for hashing produced. */
sealed interface HashRead {
    data class Hashed(val hash: String) : HashRead

    /** The original bytes could not be read (no original-media access); redacted bytes are never hashed. */
    data object OriginalUnavailable : HashRead

    /** The content could not be read at all. */
    data object Failed : HashRead
}

/** One indexed item as far as duplicate hashing is concerned. [source] is one of [HashSource]. */
data class HashEntry(
    val id: Long,
    val sizeBytes: Long,
    val partialHash: String?,
    val fullHash: String?,
    val failed: Boolean = false,
    val source: Int = HashSource.ORIGINAL,
) {
    /** Can take part in grouping at all: non-empty, readable, and not withheld. */
    val hashable: Boolean get() = sizeBytes > 0 && !failed && source != HashSource.UNAVAILABLE
}

/**
 * Rules for when an item may be hashed and when a hash may support an exact-duplicate claim (the carry-over fix
 * for location redaction). Pure, so the decisions are unit-tested.
 */
object DuplicateEligibility {

    /** A cached row must be reset to [HashSource.NONE] (and hashed again) when original bytes have become readable. */
    fun needsRetry(source: Int, originalAvailable: Boolean): Boolean = originalAvailable && source == HashSource.UNAVAILABLE

    /**
     * Whether the analyzer may read the item now. Without original access nothing is read: hashing redacted bytes
     * could make files that differ only in location look identical.
     */
    fun mayRead(originalAvailable: Boolean): Boolean = originalAvailable

    /** The source recorded for a read result. */
    fun sourceFor(read: HashRead): Int = when (read) {
        is HashRead.Hashed -> HashSource.ORIGINAL
        HashRead.OriginalUnavailable -> HashSource.UNAVAILABLE
        HashRead.Failed -> HashSource.NONE
    }

    /** True when [entry]'s full hash may be used to claim an exact duplicate. */
    fun canClaimDuplicate(entry: HashEntry): Boolean =
        entry.hashable && entry.source == HashSource.ORIGINAL && entry.fullHash != null

    /**
     * Items that share their size with another item but could not be checked because original bytes were withheld:
     * shown as a count, never silently dropped.
     */
    fun unverifiable(entries: Collection<HashEntry>): List<Long> {
        val candidates = entries.filter { it.sizeBytes > 0 && !it.failed }
        val sizeCounts = candidates.groupingBy { it.sizeBytes }.eachCount()
        return candidates.filter { it.source == HashSource.UNAVAILABLE && (sizeCounts[it.sizeBytes] ?: 0) > 1 }.map { it.id }.sorted()
    }
}

/**
 * Exact-duplicate grouping in three stages, so most files are never read: group by size, then by partial hash
 * within size collisions, then by full hash within partial collisions. Zero-byte, failed and withheld
 * ([HashSource.UNAVAILABLE]) items never match, and only hashes of original bytes ([HashSource.ORIGINAL]) count.
 */
object DuplicateGrouper {

    /** Items that share their size with another readable item and have no partial hash yet. */
    fun needingPartial(entries: Collection<HashEntry>): List<Long> =
        entries.filter { it.hashable }
            .groupBy { it.sizeBytes }
            .values.filter { it.size > 1 }
            .flatMap { group -> group.filter { it.partialHash == null }.map { it.id } }
            .sorted()

    /** Items that share size and partial hash with another item and have no full hash yet. */
    fun needingFull(entries: Collection<HashEntry>): List<Long> =
        entries.filter { it.hashable && it.source == HashSource.ORIGINAL && it.partialHash != null }
            .groupBy { it.sizeBytes to it.partialHash }
            .values.filter { it.size > 1 }
            .flatMap { group -> group.filter { it.fullHash == null }.map { it.id } }
            .sorted()

    /** Groups of two or more items with the same size and full hash, each sorted by id, largest groups first. */
    fun groups(entries: Collection<HashEntry>): List<List<Long>> =
        entries.filter(DuplicateEligibility::canClaimDuplicate)
            .groupBy { it.sizeBytes to it.fullHash }
            .values.filter { it.size > 1 }
            .map { group -> group.map { it.id }.sorted() }
            .sortedWith(compareByDescending<List<Long>> { it.size }.thenBy { it.first() })
}
