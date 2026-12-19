package app.slidetodelete.data.categories

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.FaceDetector
import androidx.core.graphics.createBitmap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

/**
 * Faces via `android.media.FaceDetector`: built into Android, offline, no model to ship. It is old and conservative:
 * frontal, upright faces of a reasonable size only (profiles, tilted heads, sunglasses and small faces in a crowd are
 * often missed). That suits its two uses here: filing clear portraits and group shots under People, and keeping
 * photos with a visible person out of every other category.
 */
@Singleton
class FaceFinder @Inject constructor() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val faces = arrayOfNulls<FaceDetector.Face>(MAX_FACES)

    @Synchronized
    fun find(source: Bitmap): FaceEvidence {
        val scale = min(1.0, LONG_EDGE.toDouble() / max(source.width, source.height))
        // The detector needs RGB_565 and an even width.
        val w = max(2, (source.width * scale).toInt() and 1.inv())
        val h = max(2, (source.height * scale).toInt())
        val copy = createBitmap(w, h, Bitmap.Config.RGB_565)
        return try {
            Canvas(copy).drawBitmap(source, null, Rect(0, 0, w, h), paint)
            faces.fill(null)
            val found = FaceDetector(w, h, MAX_FACES).findFaces(copy, faces)
            var largest = 0f
            var best = 0f
            for (i in 0 until found) {
                val face = faces[i] ?: continue
                largest = max(largest, face.eyesDistance())
                best = max(best, face.confidence())
            }
            FaceEvidence(found, if (found > 0) largest / min(w, h) else 0f, best)
        } catch (_: IllegalArgumentException) {
            FaceEvidence.None
        } finally {
            copy.recycle()
        }
    }

    private companion object {
        /** Long edge the detector runs at: enough for faces of a tenth of the frame, cheap on a little core. */
        const val LONG_EDGE = 384
        const val MAX_FACES = 8
    }
}
