package app.slidetodelete.data.smart

import app.slidetodelete.data.categories.CategoryThreshold
import app.slidetodelete.data.categories.PhotoCategory
import app.slidetodelete.data.db.MediaEntity
import app.slidetodelete.data.db.SmartRow
import app.slidetodelete.data.db.VisualState
import app.slidetodelete.data.media.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

/** Category lists in the smart snapshot: what is listed, in which order, and where the slider cuts. */
class SmartCategoriesTest {

    private fun row(
        id: Long,
        category: String?,
        score: Double?,
        kept: Boolean = false,
        staged: Boolean = false,
        protected: Boolean = false,
        photo: Boolean = true,
        categorised: Boolean = true,
    ) = SmartRow(
        MediaEntity(id, MediaType.IMAGE, "content://x/$id", "f$id.jpg", 1000L * id, 1_000L + id, 1, 0, 1, "b", "DCIM/Camera/", "image/jpeg", 100, 100, null),
        fullHash = null, hashSource = null, dhash = null, sharpness = null, luminance = null, visualState = VisualState.DONE,
        isPhoto = photo, isScreenshot = !photo, isRecording = false, isKept = kept, isStaged = staged, isProtected = protected,
        category = category, categoryScore = score, isCategorised = categorised,
    )

    private val rows = listOf(
        row(1, "food", 0.62),
        row(2, "food", 0.95),
        row(3, "food", 0.45),
        row(4, "food", 0.9, kept = true),
        row(5, "food", 0.9, staged = true),
        row(6, "food", 0.9, protected = true),
        row(7, "food", 0.9, photo = false), // a screenshot can never be listed
        row(8, "animals", 0.7),
        row(9, null, null),
        row(10, null, null, categorised = false),
    )

    @Test fun listsExcludeKeptStagedProtectedAndNonPhotosMostConfidentFirst() {
        val snapshot = SmartAnalysis.compute(rows)
        assertEquals(listOf(2L, 1L, 3L), snapshot.categories.getValue(PhotoCategory.FOOD).map { it.item.id })
        assertEquals(listOf(8L), snapshot.categories.getValue(PhotoCategory.ANIMALS).map { it.item.id })
        assertEquals(emptyList<Long>(), snapshot.categories.getValue(PhotoCategory.VEHICLES).map { it.item.id })
    }

    @Test fun progressCountsClassifiedPhotos() {
        val snapshot = SmartAnalysis.compute(rows)
        // Staged item 5 is left out of everything, like in the other cards; screenshot 7 is not a photo.
        assertEquals(8, snapshot.photoCount)
        assertEquals(7, snapshot.photosCategorised)
        assertEquals(false, snapshot.categoriesComplete)
    }

    @Test fun sliderCutsTheListAndTheHubUsesTheDefault() {
        val snapshot = SmartAnalysis.compute(rows)
        val food = PhotoCategory.FOOD
        assertEquals(listOf(2L, 1L), SmartAnalysis.category(snapshot, food, CategoryThreshold.defaultPosition(food)).map { it.item.id })
        assertEquals(listOf(2L), SmartAnalysis.category(snapshot, food, 0f).map { it.item.id })
        assertEquals(listOf(2L, 1L, 3L), SmartAnalysis.category(snapshot, food, 1f).map { it.item.id })
        assertEquals(CardSummary(2, 3000L), SmartAnalysis.categorySummary(snapshot, food))
    }

    @Test fun nothingIsPreselected() {
        // Category results are a plain list: the selection starts empty (only duplicates pre-select).
        assertEquals(null, SmartAnalysis.summary(SmartCard.CATEGORY, SmartAnalysis.compute(rows), java.time.Instant.EPOCH, java.time.ZoneOffset.UTC))
    }
}
