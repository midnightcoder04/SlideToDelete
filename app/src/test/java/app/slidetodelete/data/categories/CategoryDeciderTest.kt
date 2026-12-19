package app.slidetodelete.data.categories

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CategoryDeciderTest {

    private val all = PhotoCategory.entries.toSet()

    private fun model(vararg sums: Pair<PhotoCategory, Float>, person: Float = 0f) = ModelEvidence(sums.toMap(), person, 0)

    private fun doc(score: Float) = DocumentEvidence(score, 0.3f, 0.6f, 0.1f, 1.4f, false)

    private fun decide(m: ModelEvidence, d: DocumentEvidence = DocumentEvidence.None, f: FaceEvidence = FaceEvidence.None, enabled: Set<PhotoCategory> = all) =
        CategoryDecider.decide(m, d, f, enabled)

    @Test fun confidentModelCategoryWins() {
        val d = decide(model(PhotoCategory.FOOD to 0.8f, PhotoCategory.ANIMALS to 0.1f))
        assertEquals(PhotoCategory.FOOD, d.category)
        assertEquals(0.8f, d.score, 1e-6f)
    }

    @Test fun belowTheCategoryMinimumIsNone() {
        assertNull(decide(model(PhotoCategory.FOOD to 0.39f)).category)
        assertNull(decide(model(PhotoCategory.LANDSCAPES to 0.34f)).category)
        assertEquals(PhotoCategory.LANDSCAPES, decide(model(PhotoCategory.LANDSCAPES to 0.36f)).category)
        assertNull(decide(model()).category)
    }

    @Test fun switchedOffCategoriesAreNeverReturned() {
        val m = model(PhotoCategory.FOOD to 0.9f, PhotoCategory.ANIMALS to 0.45f)
        assertEquals(PhotoCategory.ANIMALS, decide(m, enabled = all - PhotoCategory.FOOD).category)
        assertNull(decide(m, enabled = setOf(PhotoCategory.VEHICLES)).category)
    }

    @Test fun aLargeFaceMakesPeople() {
        val d = decide(model(PhotoCategory.FOOD to 0.9f), f = FaceEvidence(1, 0.1f, 0.52f))
        assertEquals(PhotoCategory.PEOPLE, d.category)
        assertEquals(1f, d.score, 1e-6f)
    }

    @Test fun aSmallFaceOrClothingVetoesEveryOtherCategory() {
        // Someone eating in the background: not "food", and too small for "people".
        assertEquals(CategoryDecision.None, decide(model(PhotoCategory.FOOD to 0.9f), f = FaceEvidence(1, 0.02f, 0.5f)))
        // No face found, but the model mostly sees a suit and a gown.
        assertEquals(CategoryDecision.None, decide(model(PhotoCategory.FOOD to 0.5f, person = 0.45f)))
        // With People switched off a face still vetoes.
        assertEquals(CategoryDecision.None, decide(model(PhotoCategory.FOOD to 0.9f), f = FaceEvidence(2, 0.1f, 0.5f), enabled = all - PhotoCategory.PEOPLE))
    }

    @Test fun lowConfidenceFacesAreIgnored() {
        assertEquals(PhotoCategory.FOOD, decide(model(PhotoCategory.FOOD to 0.9f), f = FaceEvidence(1, 0.1f, 0.3f)).category)
    }

    @Test fun documentsNeedTheTextDetectorOrStrongModelAgreement() {
        // Detector certain, model unsure: exactly the default threshold.
        assertEquals(0.6f, decide(model(), doc(1f)).score, 1e-6f)
        assertEquals(PhotoCategory.DOCUMENTS, decide(model(), doc(1f)).category)
        // Both agree.
        assertEquals(1f, decide(model(PhotoCategory.DOCUMENTS to 0.4f), doc(1f)).score, 1e-6f)
        // The model alone (a colourful menu) is not enough.
        assertNull(decide(model(PhotoCategory.DOCUMENTS to 0.9f), doc(0f)).category)
        // A weak detector reading is not enough either.
        assertNull(decide(model(PhotoCategory.DOCUMENTS to 0.1f), doc(0.5f)).category)
    }

    @Test fun aConfidentObjectVetoesDocument() {
        val d = decide(model(PhotoCategory.ANIMALS to 0.6f), doc(1f))
        assertEquals(PhotoCategory.ANIMALS, d.category)
    }

    @Test fun documentsOffFallsBackToTheModel() {
        assertNull(decide(model(PhotoCategory.DOCUMENTS to 0.9f), doc(1f), enabled = all - PhotoCategory.DOCUMENTS).category)
    }

    @Test fun scoreFormulas() {
        assertEquals(0f, CategoryDecider.peopleScore(0.039f), 0f)
        assertEquals(0.5f, CategoryDecider.peopleScore(0.04f), 1e-6f)
        assertEquals(0.75f, CategoryDecider.peopleScore(0.07f), 1e-5f)
        assertEquals(1f, CategoryDecider.peopleScore(0.5f), 0f)
        assertEquals(0.3f + 0.2f, CategoryDecider.documentScore(0.5f, 0.2f), 1e-6f)
        assertEquals(1f, CategoryDecider.documentScore(1f, 3f), 0f)
    }
}
