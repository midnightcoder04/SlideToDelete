package app.slidetodelete.feature.smart

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect

/**
 * One zoom for two photos. [offset] and every other distance is a fraction of the pane, so both photos show the same spot
 * and full screen shows it too, whatever size the pane is there.
 */
@Stable
class SharedZoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    /** Far enough in that the photo needs more pixels than the screen-sized version has. */
    val needsDetail by derivedStateOf { scale > DETAIL_SCALE }
    val zoomed: Boolean get() = scale > 1f

    /** A pinch or drag: [focal] is where the fingers are, from the middle of the pane; the spot under them stays there. */
    fun transform(focal: Offset, pan: Offset, zoom: Float) {
        val next = (scale * zoom).coerceIn(1f, MAX_SCALE)
        offset = limited(focal + (offset + pan - focal) * (next / scale), next)
        scale = next
    }

    /** Double tap: into [focal], or back out. */
    fun toggle(focal: Offset) {
        if (zoomed) reset() else transform(focal, Offset.Zero, DOUBLE_TAP_SCALE)
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    private fun limited(value: Offset, scale: Float): Offset {
        val most = (scale - 1f) / 2f
        return Offset(value.x.coerceIn(-most, most), value.y.coerceIn(-most, most))
    }

    companion object {
        const val MAX_SCALE = 8f
        const val DOUBLE_TAP_SCALE = 3f
        const val DETAIL_SCALE = 1.4f

        /** [position] as a fraction of [pane], measured from its middle. */
        fun focal(position: Offset, pane: Rect): Offset =
            if (pane.isEmpty) Offset.Zero else Offset((position.x - pane.center.x) / pane.width, (position.y - pane.center.y) / pane.height)
    }
}
