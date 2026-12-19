package app.slidetodelete.data.categories

import android.graphics.Bitmap
import android.util.Log
import app.slidetodelete.data.analysis.GrayImage
import app.slidetodelete.data.analysis.ImageSignals
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs the three category signals on one decoded photo and decides its category ([CategoryDecider]). Used only from
 * the analyzer's single background thread. Keeps per-stage timings so a run can log what a photo costs on this device
 * (no file names or results are logged, only counts and milliseconds).
 */
@Singleton
class CategoryAnalyzer @Inject constructor(
    private val classifier: PhotoClassifier,
    private val faces: FaceFinder,
) {
    private var count = 0
    private var modelNanos = 0L
    private var textNanos = 0L
    private var faceNanos = 0L

    /** Loads the model on first use; false when it cannot run on this device. */
    val isAvailable: Boolean get() = classifier.isAvailable

    /** The decision for one photo, or null when the classifier failed on it. [gray] is the photo in greyscale. */
    fun decide(bitmap: Bitmap, gray: GrayImage): CategoryDecision? {
        val enabled = CategoryRegistry.enabled
        var t = System.nanoTime()
        val probabilities = classifier.classify(bitmap) ?: return null
        val model = ImageNetCategories.aggregate(probabilities)
        var now = System.nanoTime()
        modelNanos += now - t
        t = now

        // The text detector only matters when documents are on and no other object is confidently in the picture.
        val strongestObject = model.sums.filterKeys { it != PhotoCategory.DOCUMENTS }.values.maxOrNull() ?: 0f
        val document = if (PhotoCategory.DOCUMENTS in enabled && strongestObject < CategoryDecider.DOCUMENT_OBJECT_VETO) {
            DocumentSignal.analyze(ImageSignals.normalised(gray, DocumentSignal.WORK_LONG_EDGE))
        } else {
            DocumentEvidence.None
        }
        now = System.nanoTime()
        textNanos += now - t
        t = now

        val face = faces.find(bitmap)
        faceNanos += System.nanoTime() - t
        count++
        return CategoryDecider.decide(model, document, face, enabled)
    }

    /** Logs the mean cost per photo since the last call (if any photo was classified) and frees the interpreter. */
    fun finishRun(decodeNanos: Long) {
        if (count > 0) {
            fun ms(n: Long) = "%.1f".format(java.util.Locale.ROOT, n / 1e6 / count)
            Log.i(TAG, "classified $count photos; ms/photo decode=${ms(decodeNanos)} model=${ms(modelNanos)} text=${ms(textNanos)} faces=${ms(faceNanos)}")
        }
        count = 0
        modelNanos = 0
        textNanos = 0
        faceNanos = 0
        classifier.close()
    }

    private companion object {
        const val TAG = "PhotoCategories"
    }
}
