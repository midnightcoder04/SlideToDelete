package app.slidetodelete.data.categories

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageNetCategoriesTest {

    private fun probs(vararg pairs: Pair<Int, Float>) = FloatArray(ImageNetCategories.CLASS_COUNT).also { p ->
        pairs.forEach { (i, v) -> p[i] = v }
    }

    @Test fun knownClassesMapWhereExpected() {
        assertEquals(PhotoCategory.FOOD, ImageNetCategories.categoryOf(963)) // pizza
        assertEquals(PhotoCategory.FOOD, ImageNetCategories.categoryOf(923)) // plate
        assertEquals(PhotoCategory.ANIMALS, ImageNetCategories.categoryOf(207)) // golden retriever
        assertEquals(PhotoCategory.ANIMALS, ImageNetCategories.categoryOf(281)) // tabby
        assertEquals(PhotoCategory.VEHICLES, ImageNetCategories.categoryOf(817)) // sports car
        assertEquals(PhotoCategory.VEHICLES, ImageNetCategories.categoryOf(874)) // trolleybus
        assertEquals(PhotoCategory.LANDSCAPES, ImageNetCategories.categoryOf(970)) // alp
        assertEquals(PhotoCategory.DOCUMENTS, ImageNetCategories.categoryOf(922)) // menu
        assertEquals(PhotoCategory.DOCUMENTS, ImageNetCategories.categoryOf(916)) // web site
    }

    @Test fun ambiguousClassesAreLeftOut() {
        assertNull(ImageNetCategories.categoryOf(109)) // brain coral: fires on sand dunes
        assertNull(ImageNetCategories.categoryOf(108)) // sea anemone
        assertNull(ImageNetCategories.categoryOf(664)) // monitor: a TV showing sport is not a document
        assertNull(ImageNetCategories.categoryOf(851)) // television
        assertNull(ImageNetCategories.categoryOf(947)) // mushroom: often a forest floor
        assertNull(ImageNetCategories.categoryOf(762)) // restaurant: often people at a table
        assertNull(ImageNetCategories.categoryOf(681)) // "notebook" is a laptop in ImageNet
    }

    @Test fun categoriesAreDisjointAndInRange() {
        val seen = HashMap<Int, PhotoCategory>()
        for (c in PhotoCategory.entries) {
            for (i in ImageNetCategories.classesOf(c)) {
                assertTrue("class $i out of range", i in 0 until ImageNetCategories.CLASS_COUNT)
                assertNull("class $i in ${seen[i]} and $c", seen.put(i, c))
            }
        }
        assertTrue(ImageNetCategories.classesOf(PhotoCategory.PEOPLE).isEmpty())
        // Person hints are a veto signal, never a category.
        ImageNetCategories.PERSON_HINTS.forEach { assertNull(ImageNetCategories.categoryOf(it)) }
    }

    @Test fun topKOrdersByValueWithLowerIndexFirstOnTies() {
        val v = floatArrayOf(0.1f, 0.5f, 0.3f, 0.5f, 0.0f, 0.9f)
        assertArrayEquals(intArrayOf(5, 1, 3), ImageNetCategories.topK(v, 3))
        assertArrayEquals(intArrayOf(5, 1, 3, 2, 0, 4), ImageNetCategories.topK(v, 10))
    }

    @Test fun aggregationSumsTheTopClassesPerCategory() {
        // A plate of pizza: pizza, plate and potpie all count for food; a tabby cat at 0.05 counts for animals.
        val e = ImageNetCategories.aggregate(probs(963 to 0.5f, 923 to 0.2f, 964 to 0.1f, 281 to 0.05f, 400 to 0.02f))
        assertEquals(0.8f, e.sum(PhotoCategory.FOOD), 1e-5f)
        assertEquals(0.05f, e.sum(PhotoCategory.ANIMALS), 1e-5f)
        assertEquals(0.02f, e.personHint, 1e-5f) // academic gown
        assertEquals(963, e.topClass)
    }

    @Test fun aggregationIgnoresTheLongTailAndClassesBeyondTopK() {
        // Twenty food classes at 0.04 each: only the top ten count (0.4), not all twenty (0.8).
        val many = (924..943).map { it to 0.04f }.toTypedArray()
        assertEquals(0.4f, ImageNetCategories.aggregate(probs(*many)).sum(PhotoCategory.FOOD), 1e-5f)
        // Below the per-class floor: noise.
        assertEquals(0f, ImageNetCategories.aggregate(probs(963 to 0.009f)).sum(PhotoCategory.FOOD), 0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun aggregationRejectsWrongSize() {
        ImageNetCategories.aggregate(FloatArray(1001))
    }
}
