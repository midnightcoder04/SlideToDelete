package app.slidetodelete.data.protect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteQueueTest {

    private fun target(id: Long) = FavoriteTarget(id, "content://media/external/images/media/$id")

    @Test fun allQueuedFavouritesGoIntoOneRequest() {
        val queued = (1L..120L).map(::target)
        val plan = FavoriteQueue.plan(queued, queued.associate { it.mediaId to false })
        assertEquals(1, plan.batches.size)
        assertEquals(120, plan.itemCount)
    }

    @Test fun hugeQueuesAreSplitIntoBoundedRequests() {
        val queued = (1L..1_001L).map(::target)
        val plan = FavoriteQueue.plan(queued, queued.associate { it.mediaId to false })
        assertEquals(listOf(500, 500, 1), plan.batches.map { it.size })
    }

    @Test fun alreadyFavouriteAndVanishedItemsAreNotAskedFor() {
        val queued = listOf(target(1), target(2), target(3), target(1))
        val plan = FavoriteQueue.plan(queued, mapOf(1L to false, 2L to true))
        assertEquals(listOf(listOf(1L)), plan.batches.map { b -> b.map { it.mediaId } })
        assertEquals(listOf(2L), plan.alreadyFavorite)
        assertEquals(listOf(3L), plan.vanished)
    }

    @Test fun settleReadsTheFlagBackInsteadOfTrustingTheResultCode() {
        val batch = listOf(target(1), target(2), target(3))
        val outcome = FavoriteQueue.settle(batch, mapOf(1L to true, 2L to false))
        assertEquals(listOf(1L), outcome.applied)
        assertEquals(listOf(2L, 3L), outcome.declined)
    }

    @Test fun declinedDialogLeavesEverythingDeclined() {
        val batch = listOf(target(1), target(2))
        val outcome = FavoriteQueue.settle(batch, mapOf(1L to false, 2L to false))
        assertTrue(outcome.applied.isEmpty())
        assertEquals(listOf(1L, 2L), outcome.declined)
    }
}
