package app.slidetodelete.data.delete

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeletionPlannerTest {

    private fun target(id: Long, size: Long = 10) = DeletionTarget(id, "content://media/external/images/media/$id", size)
    private fun present(vararg ids: Long) = ids.associateWith { target(it) }

    @Test fun chunksLargeBatches() {
        val ids = (1L..1_234L).toList()
        val plan = DeletionPlanner.plan(ids, ids.associateWith { target(it) })
        assertEquals(listOf(500, 500, 234), plan.batches.map { it.size })
        assertEquals(ids, plan.batches.flatten().map { it.mediaId })
        assertEquals(1_234, plan.itemCount)
        assertEquals(12_340L, plan.totalBytes)
    }

    @Test fun exactMultipleHasNoEmptyBatch() {
        val ids = (1L..1_000L).toList()
        assertEquals(listOf(500, 500), DeletionPlanner.plan(ids, ids.associateWith { target(it) }).batches.map { it.size })
    }

    @Test fun vanishedItemsAreReportedNotFatal() {
        val plan = DeletionPlanner.plan(listOf(1, 2, 3, 4), present(1, 3), maxBatch = 1)
        assertEquals(listOf(listOf(1L), listOf(3L)), plan.batches.map { b -> b.map { it.mediaId } })
        assertEquals(listOf(2L, 4L), plan.vanishedIds)
    }

    @Test fun everythingVanishedGivesEmptyPlan() {
        val plan = DeletionPlanner.plan(listOf(1, 2), emptyMap())
        assertTrue(plan.isEmpty)
        assertEquals(listOf(1L, 2L), plan.vanishedIds)
    }

    @Test fun duplicatesAreDropped() {
        assertEquals(listOf(1L, 2L), DeletionPlanner.plan(listOf(1, 2, 1, 2), present(1, 2)).batches.flatten().map { it.mediaId })
    }

    @Test fun settleCountsOnlyItemsReallyGone() {
        val batch = listOf(target(1, 100), target(2, 200), target(3, 300))
        val outcome = DeletionPlanner.settle(batch, stillPresentIds = setOf(2))
        assertEquals(listOf(1L, 3L), outcome.removedIds)
        assertEquals(400L, outcome.removedBytes)
        assertEquals(listOf(2L), outcome.remainingIds)
    }

    @Test fun cancelledRequestRemovesNothing() {
        val batch = listOf(target(1), target(2))
        val outcome = DeletionPlanner.settle(batch, stillPresentIds = setOf(1, 2))
        assertEquals(0, outcome.removedCount)
        assertEquals(0L, outcome.removedBytes)
        assertEquals(listOf(1L, 2L), outcome.remainingIds)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveBatchSize() {
        DeletionPlanner.plan(listOf(1), present(1), maxBatch = 0)
    }
}
