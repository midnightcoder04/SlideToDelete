package app.slidetodelete.data.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import kotlin.random.Random

class DuplicateHashingTest {

    private fun bytes(size: Int, seed: Int) = Random(seed).nextBytes(size)

    @Test fun fullHashIsTheSameForSourceAndStreamAndDiffersOnAnyByte() {
        val a = bytes(300_000, 1)
        val b = a.copyOf().also { it[150_000] = (it[150_000] + 1).toByte() }
        assertEquals(ContentHasher.fullHash(ByteArraySource(a)), ContentHasher.fullHash(ByteArrayInputStream(a)))
        assertNotEquals(ContentHasher.fullHash(ByteArraySource(a)), ContentHasher.fullHash(ByteArraySource(b)))
    }

    @Test fun partialHashOnlySamplesHeadMiddleAndTail() {
        val size = 1_000_000
        val a = bytes(size, 2)
        // A change outside the three sampled chunks keeps the partial hash but changes the full hash.
        val outside = a.copyOf().also { it[200_000] = (it[200_000] + 1).toByte() }
        assertEquals(ContentHasher.partialHash(ByteArraySource(a)), ContentHasher.partialHash(ByteArraySource(outside)))
        assertNotEquals(ContentHasher.fullHash(ByteArraySource(a)), ContentHasher.fullHash(ByteArraySource(outside)))
        // Changes inside head, middle or tail are caught.
        for (pos in listOf(10, size / 2, size - 10)) {
            val inside = a.copyOf().also { it[pos] = (it[pos] + 1).toByte() }
            assertNotEquals(ContentHasher.partialHash(ByteArraySource(a)), ContentHasher.partialHash(ByteArraySource(inside)))
        }
    }

    @Test fun smallFilesArePartialHashedWhole() {
        val a = bytes(1000, 3)
        val b = a.copyOf().also { it[500] = (it[500] + 1).toByte() }
        assertNotEquals(ContentHasher.partialHash(ByteArraySource(a)), ContentHasher.partialHash(ByteArraySource(b)))
        assertEquals(ContentHasher.partialHash(ByteArraySource(a)), ContentHasher.partialHash(ByteArraySource(a.copyOf())))
    }

    @Test fun groupingNarrowsBySizeThenPartialThenFull() {
        val entries = listOf(
            HashEntry(1, 100, null, null),
            HashEntry(2, 100, null, null),
            HashEntry(3, 200, null, null), // unique size: never read
            HashEntry(4, 0, null, null),
            HashEntry(5, 0, null, null), // empty files never match
        )
        assertEquals(listOf(1L, 2L), DuplicateGrouper.needingPartial(entries))
        assertTrue(DuplicateGrouper.needingFull(entries).isEmpty())
        assertTrue(DuplicateGrouper.groups(entries).isEmpty())

        val partial = listOf(
            HashEntry(1, 100, "p", null),
            HashEntry(2, 100, "p", null),
            HashEntry(6, 100, "q", null), // same size, different partial: no full hash needed
            HashEntry(3, 200, null, null),
        )
        assertTrue(DuplicateGrouper.needingPartial(partial).isEmpty())
        assertEquals(listOf(1L, 2L), DuplicateGrouper.needingFull(partial))
        // Equal partial hashes alone never make a group.
        assertTrue(DuplicateGrouper.groups(partial).isEmpty())
    }

    @Test fun onlyFullHashMatchesAreDuplicates() {
        val entries = listOf(
            HashEntry(1, 100, "p", "F"),
            HashEntry(2, 100, "p", "F"),
            HashEntry(3, 100, "p", "G"), // partial collision, different content
            HashEntry(7, 100, "p", "F"),
            HashEntry(8, 300, "x", "H"),
            HashEntry(9, 300, "x", "H"),
            HashEntry(10, 300, "x", null, failed = true),
        )
        assertEquals(listOf(listOf(1L, 2L, 7L), listOf(8L, 9L)), DuplicateGrouper.groups(entries))
    }

    @Test fun failedItemsAreNotReadAgainAndDoNotForceOthersToBeRead() {
        val entries = listOf(HashEntry(1, 100, null, null), HashEntry(2, 100, null, null, failed = true))
        assertTrue(DuplicateGrouper.needingPartial(entries).isEmpty())
    }

    @Test fun endToEndOnRealBytes() {
        val original = bytes(500_000, 4)
        val sameEnds = original.copyOf().also { it[100_000] = 0; it[100_001] = 1 }
        val files = mapOf(1L to original, 2L to original.copyOf(), 3L to sameEnds, 4L to bytes(400_000, 5))
        var entries = files.map { (id, b) -> HashEntry(id, b.size.toLong(), null, null) }
        val needPartial = DuplicateGrouper.needingPartial(entries).toSet()
        entries = entries.map { if (it.id in needPartial) it.copy(partialHash = ContentHasher.partialHash(ByteArraySource(files.getValue(it.id)))) else it }
        val needFull = DuplicateGrouper.needingFull(entries).toSet()
        assertEquals(setOf(1L, 2L, 3L), needFull)
        entries = entries.map { if (it.id in needFull) it.copy(fullHash = ContentHasher.fullHash(ByteArraySource(files.getValue(it.id)))) else it }
        assertEquals(listOf(listOf(1L, 2L)), DuplicateGrouper.groups(entries))
    }

    // --- Carry-over: duplicates only on original (unredacted) bytes --------------------------------

    @Test fun onlyHashesOfOriginalBytesCanClaimADuplicate() {
        val entries = listOf(
            HashEntry(1, 100, "p", "F", source = HashSource.ORIGINAL),
            HashEntry(2, 100, "p", "F", source = HashSource.NONE), // legacy hash: possibly of redacted bytes
            HashEntry(3, 100, "p", "F", source = HashSource.UNAVAILABLE),
        )
        assertTrue(DuplicateGrouper.groups(entries).isEmpty())
        assertTrue(DuplicateEligibility.canClaimDuplicate(entries[0]))
        assertFalse(DuplicateEligibility.canClaimDuplicate(entries[1]))
        assertFalse(DuplicateEligibility.canClaimDuplicate(entries[2]))
        val withSecondOriginal = entries + HashEntry(4, 100, "p", "F", source = HashSource.ORIGINAL)
        assertEquals(listOf(listOf(1L, 4L)), DuplicateGrouper.groups(withSecondOriginal))
    }

    @Test fun withheldItemsAreNeitherReadNorMatchedButAreCounted() {
        val entries = listOf(
            HashEntry(1, 100, null, null, source = HashSource.UNAVAILABLE),
            HashEntry(2, 100, null, null, source = HashSource.UNAVAILABLE),
            HashEntry(3, 200, null, null, source = HashSource.UNAVAILABLE), // unique size: could not be a duplicate anyway
            HashEntry(4, 300, "p", null, source = HashSource.ORIGINAL),
            HashEntry(5, 300, null, null, source = HashSource.UNAVAILABLE),
        )
        assertTrue(DuplicateGrouper.needingPartial(entries).isEmpty())
        assertTrue(DuplicateGrouper.needingFull(entries).isEmpty())
        assertTrue(DuplicateGrouper.groups(entries).isEmpty())
        assertEquals(listOf(1L, 2L, 5L), DuplicateEligibility.unverifiable(entries))
    }

    @Test fun redactedBytesAreNeverHashedAndWithheldRowsAreRetriedOnceAccessExists() {
        assertFalse(DuplicateEligibility.mayRead(originalAvailable = false))
        assertTrue(DuplicateEligibility.mayRead(originalAvailable = true))
        assertTrue(DuplicateEligibility.needsRetry(HashSource.UNAVAILABLE, originalAvailable = true))
        assertFalse(DuplicateEligibility.needsRetry(HashSource.UNAVAILABLE, originalAvailable = false))
        assertFalse(DuplicateEligibility.needsRetry(HashSource.ORIGINAL, originalAvailable = true))
        assertFalse(DuplicateEligibility.needsRetry(HashSource.NONE, originalAvailable = true))
        assertEquals(HashSource.ORIGINAL, DuplicateEligibility.sourceFor(HashRead.Hashed("x")))
        assertEquals(HashSource.UNAVAILABLE, DuplicateEligibility.sourceFor(HashRead.OriginalUnavailable))
        assertEquals(HashSource.NONE, DuplicateEligibility.sourceFor(HashRead.Failed))
    }

    @Test fun twoFilesDifferingOnlyInLocationAreNotDuplicatesWhenReadInFull() {
        // Simulates what redaction hides: identical except for a few GPS bytes in the header.
        val original = bytes(200_000, 6)
        val otherPlace = original.copyOf().also { it[40] = (it[40] + 1).toByte() }
        val a = HashEntry(1, original.size.toLong(), ContentHasher.partialHash(ByteArraySource(original)), ContentHasher.fullHash(ByteArraySource(original)))
        val b = HashEntry(2, otherPlace.size.toLong(), ContentHasher.partialHash(ByteArraySource(otherPlace)), ContentHasher.fullHash(ByteArraySource(otherPlace)))
        assertTrue(DuplicateGrouper.groups(listOf(a, b)).isEmpty())
    }
}
