package app.slidetodelete.data.categories

/**
 * The cleanup categories a photo can be sorted into on the device. Every photo gets at most one (its most likely
 * category), or none when nothing is confident enough. [key] is stored in `media_analysis.category` and used in deck
 * and smart-set keys; never change it.
 *
 * Scores are 0..1 and comparable only within one category. [defaultThreshold] is where the result screen starts;
 * [minThreshold] is the lowest score that is stored at all (the left end of its confidence slider).
 */
enum class PhotoCategory(val key: String, val defaultThreshold: Float, val minThreshold: Float) {
    /** Photographed paper, receipts, whiteboards, screens of text. Classical text detector plus the model. */
    DOCUMENTS("documents", defaultThreshold = 0.6f, minThreshold = 0.45f),

    /** Dishes, plates, fruit and vegetables, baked goods (ImageNet food classes). */
    FOOD("food", defaultThreshold = 0.6f, minThreshold = 0.4f),

    /** Pets and other animals (ImageNet animal classes, minus texture-prone sea life). */
    ANIMALS("animals", defaultThreshold = 0.6f, minThreshold = 0.4f),

    /** Mountains, coast, lakes, valleys, fields (ImageNet scene classes). The weakest model-based category. */
    LANDSCAPES("landscapes", defaultThreshold = 0.5f, minThreshold = 0.35f),

    /** Cars, buses, trains, bikes, planes, boats (ImageNet vehicle classes). */
    VEHICLES("vehicles", defaultThreshold = 0.6f, minThreshold = 0.4f),

    /** A clearly visible face (Android's built-in face detector). Only frontal faces of a reasonable size count. */
    PEOPLE("people", defaultThreshold = 0.6f, minThreshold = 0.5f),
    ;

    companion object {
        fun fromKey(key: String?): PhotoCategory? = entries.firstOrNull { it.key == key }
    }
}

/**
 * The one switchboard for categories. Remove a category from [enabled] to drop it everywhere (classification, Smart
 * hub, swipe decks, Browse filter); [version] changes with it, so every photo is re-classified on the next analysis
 * run and nothing is left labelled with a dropped category.
 *
 * Bump [RULES_VERSION] whenever the model file, the class map, the document detector or the decision rules change.
 */
object CategoryRegistry {
    const val RULES_VERSION = 1

    /** Categories that are computed and shown. Drop entries here after testing them on a real library. */
    val enabled: Set<PhotoCategory> = linkedSetOf(
        PhotoCategory.DOCUMENTS,
        PhotoCategory.FOOD,
        PhotoCategory.ANIMALS,
        PhotoCategory.LANDSCAPES,
        PhotoCategory.VEHICLES,
        PhotoCategory.PEOPLE,
    )

    /** Shown order: the categories people tend to clear in bulk first. */
    val shown: List<PhotoCategory> get() = PhotoCategory.entries.filter { it in enabled }

    /**
     * Stored with every classification (`media_analysis.category_version`); results with another version are
     * recomputed. Encodes [RULES_VERSION] and which categories are enabled. Never 0 (0 means "not classified").
     */
    val version: Int get() = versionOf(RULES_VERSION, enabled)

    fun versionOf(rules: Int, enabled: Set<PhotoCategory>): Int {
        require(rules in 1..0x3fffff) { "rules version out of range: $rules" }
        val mask = enabled.fold(0) { acc, c -> acc or (1 shl c.ordinal) }
        return (rules shl 8) or mask
    }

    fun isEnabled(category: PhotoCategory): Boolean = category in enabled
}
