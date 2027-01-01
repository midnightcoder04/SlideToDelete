package app.slidetodelete.feature.home

import app.slidetodelete.data.delete.TrashSpace
import app.slidetodelete.data.smart.SimilarSummary
import app.slidetodelete.data.suggestions.Suggestion
import app.slidetodelete.data.suggestions.SuggestionKind
import org.junit.Assert.assertEquals
import org.junit.Test

class FreeUpSpaceTest {
    private val wins = listOf(Suggestion(SuggestionKind.entries[0], 1, 50), Suggestion(SuggestionKind.entries[1], 1, 500))
    private fun similar(count: Int, bytes: Long, complete: Boolean = true) = SimilarSummary(count, count, bytes, null, complete, 100)

    private fun sizes(similar: SimilarSummary?, trash: Long = 0) = FreeUpRow.list(similar, wins, trash).map {
        when (it) {
            is FreeUpRow.Similar -> it.summary.bytes
            is FreeUpRow.Win -> it.suggestion.bytes
            is FreeUpRow.Trash -> it.bytes
        }
    }

    @Test fun theBiggestSavingComesFirst() {
        assertEquals(listOf(500L, 200L, 50L), sizes(similar(3, 200)))
        assertEquals(listOf(500L, 50L), sizes(null))
    }

    @Test fun theTrashIsOnlyOfferedWhenItIsWorthEmptying() {
        val enough = TrashSpace.WORTH_EMPTYING_BYTES
        assertEquals(listOf(500L, 50L), sizes(null, enough - 1))
        assertEquals(listOf(enough, 500L, 50L, 0L), sizes(similar(0, 0, complete = false), enough))
    }

    @Test fun photosNotCheckedYetComeLastAndNothingFoundIsLeftOut() {
        assertEquals(listOf(500L, 50L, 0L), sizes(similar(0, 0, complete = false)))
        assertEquals(listOf(500L, 50L), sizes(similar(0, 0)))
    }
}
