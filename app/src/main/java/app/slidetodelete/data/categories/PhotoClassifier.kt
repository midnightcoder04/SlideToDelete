package app.slidetodelete.data.categories

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import androidx.core.graphics.createBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.InterpreterApi
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The bundled ImageNet classifier (EfficientNet-Lite0, int8; see docs/photo-categories.md), run with LiteRT on the
 * calling thread with one CPU thread. The model is memory-mapped from the APK (stored uncompressed) and nothing is ever
 * downloaded. All buffers are allocated once and reused; callers must use one instance from one thread at a time (the
 * analyzer's single background thread), which the lock enforces.
 *
 * If the runtime or the model cannot be loaded (an ABI without the native library, a damaged install), [isAvailable]
 * is false and categories are simply not computed.
 */
@Singleton
class PhotoClassifier @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private var interpreter: Interpreter? = null

    /** Set once loading failed (no native library for this ABI, damaged model); read by the UI to explain. */
    @Volatile
    var loadFailed = false
        private set
    private var outputScale = 1f / 256
    private var outputZeroPoint = 0

    private val input: ByteBuffer = ByteBuffer.allocateDirect(INPUT_SIZE * INPUT_SIZE * 3).order(ByteOrder.nativeOrder())
    private val output: ByteBuffer = ByteBuffer.allocateDirect(ImageNetCategories.CLASS_COUNT).order(ByteOrder.nativeOrder())
    private val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
    private val probabilities = FloatArray(ImageNetCategories.CLASS_COUNT)
    private val scaled: Bitmap by lazy { createBitmap(INPUT_SIZE, INPUT_SIZE) }
    private val canvas: Canvas by lazy { Canvas(scaled) }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val target = Rect(0, 0, INPUT_SIZE, INPUT_SIZE)

    @get:Synchronized
    val isAvailable: Boolean get() = load() != null

    /**
     * Class probabilities (0..1, ImageNet order) for [bitmap], squeezed to the model's 224x224 input. The returned
     * array is reused by the next call. Null when the classifier is unavailable or inference fails.
     */
    @Synchronized
    fun classify(bitmap: Bitmap): FloatArray? {
        val model = load() ?: return null
        canvas.drawBitmap(bitmap, null, target, paint)
        scaled.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        input.rewind()
        for (p in pixels) {
            input.put(((p shr 16) and 0xff).toByte())
            input.put(((p shr 8) and 0xff).toByte())
            input.put((p and 0xff).toByte())
        }
        input.rewind()
        output.rewind()
        return try {
            model.run(input, output)
            output.rewind()
            for (i in probabilities.indices) {
                probabilities[i] = ((output.get().toInt() and 0xff) - outputZeroPoint) * outputScale
            }
            probabilities
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "inference failed", e)
            null
        } catch (e: IllegalStateException) {
            Log.w(TAG, "inference failed", e)
            null
        }
    }

    /** Releases the native interpreter; it is loaded again on the next use. */
    @Synchronized
    fun close() {
        interpreter?.close()
        interpreter = null
    }

    private fun load(): Interpreter? {
        interpreter?.let { return it }
        if (loadFailed) return null
        return try {
            val buffer = context.assets.openFd(MODEL_ASSET).use { fd ->
                FileInputStream(fd.fileDescriptor).use { stream ->
                    stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                }
            }
            val options = Interpreter.Options()
            options.setNumThreads(1)
            // Only the runtime bundled in this APK; never the Play services one.
            options.setRuntime(InterpreterApi.Options.TfLiteRuntime.FROM_APPLICATION_ONLY)
            val created = Interpreter(buffer, options)
            val inTensor = created.getInputTensor(0)
            val outTensor = created.getOutputTensor(0)
            val expectedIn = intArrayOf(1, INPUT_SIZE, INPUT_SIZE, 3)
            val expectedOut = intArrayOf(1, ImageNetCategories.CLASS_COUNT)
            if (!inTensor.shape().contentEquals(expectedIn) || inTensor.dataType() != DataType.UINT8 ||
                !outTensor.shape().contentEquals(expectedOut) || outTensor.dataType() != DataType.UINT8
            ) {
                Log.w(TAG, "unexpected model signature")
                created.close()
                loadFailed = true
                return null
            }
            outTensor.quantizationParams().let { q ->
                if (q.scale > 0f) {
                    outputScale = q.scale
                    outputZeroPoint = q.zeroPoint
                }
            }
            interpreter = created
            created
        } catch (e: IOException) {
            Log.w(TAG, "model not readable", e)
            loadFailed = true
            null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "model rejected", e)
            loadFailed = true
            null
        } catch (e: UnsatisfiedLinkError) {
            Log.w(TAG, "LiteRT native library missing", e)
            loadFailed = true
            null
        }
    }

    companion object {
        const val MODEL_ASSET = "models/efficientnet_lite0_int8.tflite"
        const val INPUT_SIZE = 224
        private const val TAG = "PhotoClassifier"
    }
}
