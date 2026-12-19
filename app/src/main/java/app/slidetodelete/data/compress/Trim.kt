package app.slidetodelete.data.compress

import kotlin.math.abs
import kotlin.math.roundToLong

/** A kept range of a video, in milliseconds from its start. */
data class TrimSelection(val startMillis: Long, val endMillis: Long) {
    val lengthMillis: Long get() = endMillis - startMillis
}

/** Which end of a [TrimSelection] is moved. */
enum class TrimHandle { START, END }

/**
 * Pure maths of the trim screen: moving and nudging the handles (never closer than [MIN_SELECTION_MILLIS], never
 * outside the video), snapping to whole seconds, and the size estimate.
 */
object TrimMath {
    /** The shortest clip that can be saved. */
    const val MIN_SELECTION_MILLIS = 1_000L

    /** A handle within this distance of a whole second snaps to it. */
    const val SNAP_MILLIS = 120L

    /** One nudge button press. */
    const val NUDGE_MILLIS = 100L

    fun full(durationMillis: Long) = TrimSelection(0L, durationMillis.coerceAtLeast(0L))

    /** True when [selection] can be saved from a video of [durationMillis]: inside it, long enough, and not the whole video. */
    fun isValid(selection: TrimSelection, durationMillis: Long): Boolean =
        selection.startMillis >= 0 && selection.endMillis <= durationMillis &&
            selection.lengthMillis >= MIN_SELECTION_MILLIS && !isWhole(selection, durationMillis)

    /** Nothing is cut (within a frame or so): saving would only duplicate the video. */
    fun isWhole(selection: TrimSelection, durationMillis: Long): Boolean =
        selection.startMillis <= WHOLE_TOLERANCE_MILLIS && selection.endMillis >= durationMillis - WHOLE_TOLERANCE_MILLIS

    /** [handle] moved to [positionMillis], clamped to the video and to the minimum length against the other handle. */
    fun move(selection: TrimSelection, handle: TrimHandle, positionMillis: Long, durationMillis: Long): TrimSelection {
        if (durationMillis <= MIN_SELECTION_MILLIS) return full(durationMillis)
        return when (handle) {
            TrimHandle.START -> selection.copy(startMillis = positionMillis.coerceIn(0L, selection.endMillis - MIN_SELECTION_MILLIS))
            TrimHandle.END -> selection.copy(endMillis = positionMillis.coerceIn(selection.startMillis + MIN_SELECTION_MILLIS, durationMillis))
        }
    }

    /** One nudge of [handle] by [steps] times [NUDGE_MILLIS] (negative: earlier). */
    fun nudge(selection: TrimSelection, handle: TrimHandle, steps: Int, durationMillis: Long): TrimSelection {
        val current = if (handle == TrimHandle.START) selection.startMillis else selection.endMillis
        return move(selection, handle, current + steps * NUDGE_MILLIS, durationMillis)
    }

    /** [positionMillis] snapped to the nearest whole second when within [SNAP_MILLIS] of it, else unchanged. */
    fun snap(positionMillis: Long): Long {
        val second = ((positionMillis / 1000.0).roundToLong()) * 1000
        return if (abs(second - positionMillis) <= SNAP_MILLIS) second else positionMillis
    }

    /**
     * Size of the trimmed copy: the kept fraction of the file. The frames are copied (only the first group of pictures
     * may be re-encoded), so the bitrate stays the source's.
     */
    fun estimateBytes(sizeBytes: Long, durationMillis: Long, selection: TrimSelection): Long {
        if (durationMillis <= 0 || sizeBytes <= 0) return sizeBytes.coerceAtLeast(0L)
        val fraction = (selection.lengthMillis.toDouble() / durationMillis).coerceIn(0.0, 1.0)
        return (sizeBytes * fraction).roundToLong()
    }

    fun savingBytes(sizeBytes: Long, durationMillis: Long, selection: TrimSelection): Long =
        (sizeBytes - estimateBytes(sizeBytes, durationMillis, selection)).coerceAtLeast(0L)

    private const val WHOLE_TOLERANCE_MILLIS = 50L
}
