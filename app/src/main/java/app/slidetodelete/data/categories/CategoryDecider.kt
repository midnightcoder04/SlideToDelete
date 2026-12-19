package app.slidetodelete.data.categories

/**
 * Faces found by Android's built-in detector. [largestEyeFraction]: eye distance of the largest face divided by the
 * picture's shorter side (a face spans roughly 2.5 eye distances).
 */
data class FaceEvidence(val count: Int, val largestEyeFraction: Float, val bestConfidence: Float) {
    companion object {
        val None = FaceEvidence(0, 0f, 0f)
    }
}

/** The stored outcome for one photo: its category, or null for "none", and the category's score (0..1). */
data class CategoryDecision(val category: PhotoCategory?, val score: Float) {
    companion object {
        val None = CategoryDecision(null, 0f)
    }
}

/**
 * Turns the three signals into at most one category. Precision first: anything unclear becomes "none".
 *
 * 1. Someone in the picture (a detected face, or the model seeing mostly clothing): the photo is [PhotoCategory.PEOPLE]
 *    when the face is large enough, otherwise nothing. It is never filed as food, a document or anything else, so a
 *    friend at dinner is not offered for removal as "food".
 * 2. Documents: the text detector and the model's paper classes are blended ([documentScore]); a confident object of
 *    another category vetoes it.
 * 3. Otherwise the model category with the highest summed probability, if it reaches the category's minimum.
 *
 * Only [enabled] categories are ever returned (see [CategoryRegistry]).
 */
object CategoryDecider {
    /** Faces below this confidence are ignored (the detector's own floor is 0.4). */
    const val FACE_MIN_CONFIDENCE = 0.4f

    /** A face smaller than this (eye distance / shorter side, about a tenth of the frame) does not make a People photo. */
    const val PROMINENT_EYE_FRACTION = 0.04f

    /** Eye fraction at which the People score reaches 1 (a close-up). */
    const val CLOSE_UP_EYE_FRACTION = 0.10f

    /** Clothing and person classes adding up to this much mean a person is the subject. */
    const val PERSON_HINT_VETO = 0.4f

    /** A model category this confident rules out "document" (a dog on a white floor is not a page). */
    const val DOCUMENT_OBJECT_VETO = 0.5f

    /** Weight of the text detector in [documentScore]; the rest comes from the model's paper classes. */
    const val DOCUMENT_HEURISTIC_WEIGHT = 0.6f

    /** Model paper-class probability that counts as full agreement. */
    const val DOCUMENT_MODEL_FULL = 0.4f

    fun decide(
        model: ModelEvidence,
        document: DocumentEvidence,
        faces: FaceEvidence,
        enabled: Set<PhotoCategory> = CategoryRegistry.enabled,
    ): CategoryDecision {
        val face = faces.count > 0 && faces.bestConfidence >= FACE_MIN_CONFIDENCE
        if (face || model.personHint >= PERSON_HINT_VETO) {
            if (!face || PhotoCategory.PEOPLE !in enabled) return CategoryDecision.None
            val score = peopleScore(faces.largestEyeFraction)
            return if (score >= PhotoCategory.PEOPLE.minThreshold) CategoryDecision(PhotoCategory.PEOPLE, score) else CategoryDecision.None
        }

        val modelCategories = enabled.filter { it != PhotoCategory.DOCUMENTS && it != PhotoCategory.PEOPLE }
        if (PhotoCategory.DOCUMENTS in enabled) {
            val strongestObject = model.sums.filterKeys { it != PhotoCategory.DOCUMENTS }.values.maxOrNull() ?: 0f
            val doc = documentScore(document.score, model.sum(PhotoCategory.DOCUMENTS))
            if (strongestObject < DOCUMENT_OBJECT_VETO && doc >= PhotoCategory.DOCUMENTS.minThreshold) {
                return CategoryDecision(PhotoCategory.DOCUMENTS, doc)
            }
        }
        val best = modelCategories.maxByOrNull { model.sum(it) } ?: return CategoryDecision.None
        val score = model.sum(best)
        return if (score >= best.minThreshold) CategoryDecision(best, score) else CategoryDecision.None
    }

    /** Blend of the text detector (0..1) and the model's paper/screen classes, 0..1. */
    fun documentScore(heuristic: Float, modelSum: Float): Float =
        (DOCUMENT_HEURISTIC_WEIGHT * heuristic + (1 - DOCUMENT_HEURISTIC_WEIGHT) * (modelSum / DOCUMENT_MODEL_FULL).coerceAtMost(1f))
            .coerceIn(0f, 1f)

    /** 0.5 for the smallest face that counts, rising to 1 for a close-up; 0 below [PROMINENT_EYE_FRACTION]. */
    fun peopleScore(eyeFraction: Float): Float {
        if (eyeFraction < PROMINENT_EYE_FRACTION) return 0f
        val t = ((eyeFraction - PROMINENT_EYE_FRACTION) / (CLOSE_UP_EYE_FRACTION - PROMINENT_EYE_FRACTION)).coerceIn(0f, 1f)
        return 0.5f + 0.5f * t
    }
}
