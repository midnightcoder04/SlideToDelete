package app.slidetodelete.data.categories

/**
 * Maps the 1000 ImageNet-1k classes of the bundled classifier (index order of its `labels_without_background.txt`)
 * onto [PhotoCategory]. Only classes that are good evidence for a category are mapped; everything else (furniture,
 * tools, clothing, buildings, ...) counts for nothing.
 *
 * Deliberately left out: texture-prone sea life (coral, anemones, slugs, starfish...) which fires on sand, rock and
 * fabric; mushrooms and corn (often a forest or a field); monitors and televisions (a football match on a TV is not a
 * document); "restaurant" and cups (often people at a table).
 */
object ImageNetCategories {
    const val CLASS_COUNT = 1000

    /** How many of the most likely classes are summed per category. */
    const val TOP_K = 10

    /** Classes below this probability are noise and are not summed. */
    const val MIN_CLASS_PROBABILITY = 0.01f

    private fun range(first: Int, last: Int) = (first..last).toList()

    private val ANIMALS: Set<Int> = (range(0, 397) - range(69, 69) - range(107, 117) - range(126, 126) - range(327, 329)).toSet()

    private val FOOD: Set<Int> = (
        listOf(923) + // plate
            range(924, 935) + // guacamole ... mashed potato
            range(936, 946) + // cabbage ... cardoon
            range(948, 957) + // apples ... pomegranate
            range(959, 965) + // carbonara ... burrito
            listOf(967, 969, 809, 909, 926, 415, 509) // espresso, eggnog, soup bowl, wok, hot pot, bakery, confectionery
        ).toSet()

    private val VEHICLES: Set<Int> = setOf(
        // Road
        407, 436, 468, 511, 609, 627, 656, 661, 717, 751, 817, 479, 581, 654, 675, 734, 779, 874, 569, 555, 864, 867, 757,
        // Rail
        705, 547, 820, 466, 565, 829,
        // Two and three wheels, small vehicles
        665, 670, 671, 444, 870, 880, 573, 575,
        // Farm, construction, military, snow
        866, 595, 847, 586, 408, 802, 803, 561,
        // Air and space
        404, 895, 908, 405, 812,
        // Water
        403, 472, 484, 510, 554, 576, 625, 628, 694, 780, 814, 833, 871, 914,
    )

    private val LANDSCAPES: Set<Int> = setOf(970, 972, 973, 974, 975, 976, 977, 978, 979, 980, 460, 984, 958)

    /** Paper and screens of text the model knows: web site, comic book, crossword, book jacket, menu, envelope, binder, packet. */
    private val DOCUMENTS: Set<Int> = setOf(916, 917, 918, 921, 922, 549, 446, 692)

    /**
     * Clothing and roles that mostly appear on a person (gown, suit, jersey, swimwear, groom, ballplayer, ...). Not a
     * category: used as a veto, so a photo of someone eating is not filed under food.
     */
    val PERSON_HINTS: Set<Int> = setOf(981, 982, 983, 400, 578, 834, 652, 610, 445, 638, 639, 842, 697, 655, 869, 474, 841, 608, 399, 601, 614, 689, 775, 887)

    private val byCategory: Map<PhotoCategory, Set<Int>> = mapOf(
        PhotoCategory.DOCUMENTS to DOCUMENTS,
        PhotoCategory.FOOD to FOOD,
        PhotoCategory.ANIMALS to ANIMALS,
        PhotoCategory.LANDSCAPES to LANDSCAPES,
        PhotoCategory.VEHICLES to VEHICLES,
    )

    /** The classes counted for [category]; empty for categories that do not come from the model (people). */
    fun classesOf(category: PhotoCategory): Set<Int> = byCategory[category].orEmpty()

    /** The category a class counts for, or null. */
    fun categoryOf(classIndex: Int): PhotoCategory? = byCategory.entries.firstOrNull { classIndex in it.value }?.key

    /**
     * Sums, per category, the probabilities of the [TOP_K] most likely classes that map to it (classes under
     * [MIN_CLASS_PROBABILITY] are skipped). [personHint] is the same sum over [PERSON_HINTS].
     */
    fun aggregate(probabilities: FloatArray): ModelEvidence {
        require(probabilities.size == CLASS_COUNT) { "expected $CLASS_COUNT probabilities, got ${probabilities.size}" }
        val top = topK(probabilities, TOP_K)
        val sums = HashMap<PhotoCategory, Float>()
        var person = 0f
        for (index in top) {
            val p = probabilities[index]
            if (p < MIN_CLASS_PROBABILITY) continue
            categoryOf(index)?.let { sums[it] = (sums[it] ?: 0f) + p }
            if (index in PERSON_HINTS) person += p
        }
        return ModelEvidence(sums.mapValues { it.value.coerceAtMost(1f) }, person.coerceAtMost(1f), top.firstOrNull() ?: -1)
    }

    /** Indices of the [k] largest values, largest first; ties go to the lower index. */
    fun topK(values: FloatArray, k: Int): IntArray {
        val n = minOf(k, values.size)
        val out = IntArray(n) { -1 }
        for (i in values.indices) {
            val v = values[i]
            var pos = n
            while (pos > 0 && (out[pos - 1] == -1 || values[out[pos - 1]] < v)) pos--
            if (pos < n) {
                System.arraycopy(out, pos, out, pos + 1, n - pos - 1)
                out[pos] = i
            }
        }
        return out
    }
}

/** What the classifier says about one photo, per category (0..1), plus the person veto sum and the top class. */
data class ModelEvidence(val sums: Map<PhotoCategory, Float>, val personHint: Float, val topClass: Int) {
    fun sum(category: PhotoCategory): Float = sums[category] ?: 0f

    companion object {
        val None = ModelEvidence(emptyMap(), 0f, -1)
    }
}
