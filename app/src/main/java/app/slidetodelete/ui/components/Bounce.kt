package app.slidetodelete.ui.components

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.preferredFrameRate
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance

/**
 * A scale that springs away from 1 and back, for small reactions (a button press, a counter going up). Show it with
 * [bounceScale]: the value is read while drawing only, so an animation never recomposes or lays anything out. Nothing
 * moves while the system's animations are switched off.
 */
@Stable
class Bounce {
    private val anim = Animatable(1f)

    /** Current scale. Read it in a graphicsLayer or draw block, not in composition. */
    val scale: Float get() = anim.value

    /** Swells to [peak] and springs back. A second call takes over from wherever the first one was. */
    suspend fun pop(peak: Float = POP_PEAK) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        anim.animateTo(peak, tween(POP_MILLIS))
        anim.animateTo(1f, RETURN)
    }

    /** Shrinks for as long as the finger is down. */
    suspend fun press() {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        anim.animateTo(PRESSED, tween(PRESS_MILLIS))
    }

    /** Springs back after [press]; a quick tap still shrinks the whole way first. */
    suspend fun release() {
        if (!ValueAnimator.areAnimatorsEnabled()) return reset()
        if (anim.value > PRESSED && anim.targetValue == PRESSED) anim.animateTo(PRESSED, tween(PRESS_MILLIS / 2))
        anim.animateTo(1f, RETURN)
    }

    suspend fun reset() {
        anim.snapTo(1f)
    }

    private companion object {
        const val POP_PEAK = 1.3f
        const val PRESSED = 0.88f
        const val POP_MILLIS = 90
        const val PRESS_MILLIS = 70
        val RETURN = spring<Float>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
    }
}

/** Draws the content at [bounce]'s scale; [strength] 2 doubles how far it moves from 1. */
fun Modifier.bounceScale(bounce: Bounce, strength: Float = 1f): Modifier =
    preferredFrameRate(FrameRateCategory.High).graphicsLayer {
        val s = 1f + (bounce.scale - 1f) * strength
        scaleX = s
        scaleY = s
    }

/** A [Bounce] that shrinks while [source] is pressed and springs back when it is let go. */
@Composable
fun rememberPressBounce(source: InteractionSource): Bounce {
    val bounce = remember { Bounce() }
    LaunchedEffect(source) {
        source.interactions.filterIsInstance<PressInteraction>().collectLatest {
            if (it is PressInteraction.Press) bounce.press() else bounce.release()
        }
    }
    return bounce
}
