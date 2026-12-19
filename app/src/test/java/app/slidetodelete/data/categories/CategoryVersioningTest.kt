package app.slidetodelete.data.categories

import app.slidetodelete.data.analysis.AnalysisCachePlanner
import app.slidetodelete.data.db.MediaAnalysisEntity
import app.slidetodelete.data.smart.SmartCleanupRepository
import app.slidetodelete.data.stats.FreedSource
import app.slidetodelete.data.swipe.DeckId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When results are recomputed, how keys are formed and attributed, and the confidence slider. */
class CategoryVersioningTest {

    private val all = PhotoCategory.entries.toSet()

    @Test fun versionChangesWithTheRulesAndTheEnabledSet() {
        val v = CategoryRegistry.versionOf(1, all)
        assertNotEquals(0, v)
        assertNotEquals(v, CategoryRegistry.versionOf(2, all))
        assertNotEquals(v, CategoryRegistry.versionOf(1, all - PhotoCategory.LANDSCAPES))
        assertEquals(v, CategoryRegistry.versionOf(1, all.reversed().toSet()))
        assertNotEquals(0, CategoryRegistry.versionOf(1, emptySet()))
        assertEquals(CategoryRegistry.versionOf(CategoryRegistry.RULES_VERSION, CategoryRegistry.enabled), CategoryRegistry.version)
    }

    @Test fun onlyPhotosWithoutACurrentResultAreClassified() {
        val v = CategoryRegistry.version
        val fresh = MediaAnalysisEntity(1, 10, 0, updatedAtMillis = 0)
        assertTrue(AnalysisCachePlanner.needsCategory(true, null, v))
        assertTrue(AnalysisCachePlanner.needsCategory(true, fresh, v)) // version 0: never classified
        assertFalse(AnalysisCachePlanner.needsCategory(false, fresh, v)) // screenshots, GIFs, videos
        assertFalse(AnalysisCachePlanner.needsCategory(true, fresh.copy(categoryVersion = v), v))
        assertTrue(AnalysisCachePlanner.needsCategory(true, fresh.copy(categoryVersion = v + 1), v)) // other model or rules
    }

    @Test fun decisionsAreStoredWithTheirVersion() {
        val row = MediaAnalysisEntity(1, 10, 0, updatedAtMillis = 0)
        val food = AnalysisCachePlanner.withCategory(row, CategoryDecision(PhotoCategory.FOOD, 0.7f), 77, 5)
        assertEquals("food", food.category)
        assertEquals(0.7, food.categoryScore!!, 1e-6)
        assertEquals(77, food.categoryVersion)
        assertEquals(5, food.updatedAtMillis)
        val none = AnalysisCachePlanner.withCategory(food, CategoryDecision.None, 78, 6)
        assertNull(none.category)
        assertNull(none.categoryScore)
        assertEquals(78, none.categoryVersion)
        // Unreadable photo: stored as "none" so it is not retried until it changes or the version moves on.
        assertNull(AnalysisCachePlanner.withCategory(row, null, 78, 6).category)
    }

    @Test fun keysCarryTheSmartPrefixSoStatsCountThemAsSmartCleanup() {
        assertTrue(CategoryKeys.PREFIX.startsWith(SmartCleanupRepository.SOURCE_PREFIX))
        for (c in PhotoCategory.entries) {
            assertEquals(FreedSource.SMART_CLEANUP, FreedSource.fromDeckKey(CategoryKeys.sourceKey(c)))
            assertEquals(FreedSource.SMART_CLEANUP, FreedSource.fromDeckKey(CategoryKeys.deckKey(c)))
            assertEquals(c, CategoryKeys.categoryOf(CategoryKeys.setKey(c)))
            val deck = DeckId.Category(c.key)
            assertEquals(CategoryKeys.deckKey(c), deck.key)
            assertEquals(deck, DeckId.parse(deck.key))
        }
        assertNull(CategoryKeys.categoryOf("smart:duplicates"))
        assertNull(DeckId.parse(CategoryKeys.PREFIX))
    }

    @Test fun keysNeverChange() {
        assertEquals(
            listOf("documents", "food", "animals", "landscapes", "vehicles", "people"),
            PhotoCategory.entries.map { it.key },
        )
        assertEquals("smart:category:food", CategoryKeys.deckKey(PhotoCategory.FOOD))
    }

    @Test fun sliderSpansMinimumToCeilingAndStartsAtTheDefault() {
        for (c in PhotoCategory.entries) {
            assertTrue(c.minThreshold <= c.defaultThreshold)
            assertEquals(CategoryThreshold.MAX_THRESHOLD, CategoryThreshold.threshold(c, 0f), 1e-6f)
            assertEquals(c.minThreshold, CategoryThreshold.threshold(c, 1f), 1e-6f)
            assertEquals(c.defaultThreshold, CategoryThreshold.threshold(c, CategoryThreshold.defaultPosition(c)), 1e-5f)
        }
        assertEquals(CategoryThreshold.MAX_THRESHOLD, CategoryThreshold.threshold(PhotoCategory.FOOD, -3f), 1e-6f)
    }

    @Test fun deckPickerOffersOnlyEnabledCategoriesWithResults() {
        val counts = mapOf("food" to 3, "documents" to 0, "people" to 2, "retired" to 9)
        assertEquals(listOf(PhotoCategory.FOOD, PhotoCategory.PEOPLE), CategoryDecks.available(counts, PhotoCategory.entries))
        assertEquals(listOf(PhotoCategory.PEOPLE), CategoryDecks.available(counts, listOf(PhotoCategory.DOCUMENTS, PhotoCategory.PEOPLE)))
    }
}
