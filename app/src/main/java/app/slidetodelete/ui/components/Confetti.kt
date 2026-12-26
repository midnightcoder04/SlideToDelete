package app.slidetodelete.ui.components

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import app.slidetodelete.ui.theme.ConfettiGold
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * A short burst of coloured dots drawn on a Canvas; runs once, then reports [onFinished]. With system animations off
 * nothing is drawn and [onFinished] is reported at once. Touches go through it.
 */
@Composable
fun Confetti(onFinished: () -> Unit, modifier: Modifier = Modifier) {
    val animate = remember { ValueAnimator.areAnimatorsEnabled() }
    val t = remember { Animatable(0f) }
    val colors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.secondary,
        ConfettiGold,
    )
    val particles = remember {
        val r = Random(7)
        List(36) { Triple(r.nextFloat() * 2f * PI.toFloat(), 0.4f + r.nextFloat() * 0.6f, it % 4) }
    }
    LaunchedEffect(Unit) {
        if (animate) t.animateTo(1f, tween(1_600, easing = LinearEasing))
        onFinished()
    }
    if (!animate) return
    Canvas(modifier) {
        val origin = Offset(size.width / 2f, size.height / 2f)
        val reach = size.minDimension * 0.9f
        val p = t.value
        particles.forEach { (angle, speed, color) ->
            val d = reach * speed * p
            // A little gravity so the burst falls as it fades.
            val pos = Offset(origin.x + cos(angle) * d, origin.y + sin(angle) * d + 60f * p * p)
            drawCircle(colors[color].copy(alpha = 1f - p), radius = 5.dp.toPx() * (1f - p * 0.5f), center = pos)
        }
    }
}
