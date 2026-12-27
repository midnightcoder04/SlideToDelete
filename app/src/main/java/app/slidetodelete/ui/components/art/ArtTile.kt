package app.slidetodelete.ui.components.art

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import app.slidetodelete.ui.theme.AccentTone
import app.slidetodelete.ui.theme.DarkAccents
import app.slidetodelete.ui.theme.LightAccents
import app.slidetodelete.ui.theme.SwipeDeleteColor
import app.slidetodelete.ui.theme.SwipeKeepColor
import app.slidetodelete.ui.theme.ConfettiGold
import app.slidetodelete.ui.theme.appColors
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/** The canvas the drawings are made on. */
internal const val ART_SIZE = 48f

/** What a part of a drawing is coloured with: three shades of the drawing's tone, and four fixed colours. */
internal enum class Shade { DEEP, MAIN, PALE, WHITE, GOLD, RED, GREEN }

/** A filled path, or a line [stroke] wide, turned by [degrees] around ([pivotX], [pivotY]). */
internal class ArtShape(
    val shade: Shade,
    val outline: () -> Path,
    val stroke: Float?,
    val alpha: Float,
    val degrees: Float,
    val pivotX: Float,
    val pivotY: Float,
    val glint: Glint? = null,
)

/**
 * How a part moves while its drawing sparkles: it grows from [rest] to [peak] and back while turning by [turn] degrees,
 * starting [delay] of the way in. Without a sparkle it is drawn at [rest].
 */
internal class Glint(val rest: Float = 1f, val peak: Float = 1f, val turn: Float = 0f, private val delay: Float = 0f) {
    /** How far out it is at [time] (0 to 1): 0 at both ends, 1 in the middle. */
    fun at(time: Float): Float = sin(((time - delay) / GLINT_PART).coerceIn(0f, 1f) * PI.toFloat())
}

/** The part of a sparkle that one [Glint] takes. */
private const val GLINT_PART = 0.6f

/** Collects the parts of a [DeckArt]; sizes are in the units of a 48 x 48 canvas. */
class ArtBuilder internal constructor() {
    internal val shapes = mutableListOf<ArtShape>()
    private var degrees = 0f
    private var pivotX = 0f
    private var pivotY = 0f
    private var glint: Glint? = null

    internal fun rect(shade: Shade, x: Number, y: Number, width: Number, height: Number, corner: Number, alpha: Number = 1f) = add(shade, alpha = alpha.toFloat()) {
        val left = x.toFloat()
        val top = y.toFloat()
        Path().apply { addRoundRect(RoundRect(Rect(left, top, left + width.toFloat(), top + height.toFloat()), CornerRadius(corner.toFloat()))) }
    }

    internal fun circle(shade: Shade, x: Number, y: Number, radius: Number, alpha: Number = 1f) = add(shade, alpha = alpha.toFloat()) {
        Path().apply { addOval(Rect(Offset(x.toFloat(), y.toFloat()), radius.toFloat())) }
    }

    /** [data] is SVG path data. */
    internal fun path(shade: Shade, data: String, alpha: Number = 1f) = add(shade, alpha = alpha.toFloat()) { PathParser().parsePathString(data).toPath() }

    internal fun line(shade: Shade, data: String, width: Number) = add(shade, stroke = width.toFloat()) { PathParser().parsePathString(data).toPath() }

    internal fun turn(degrees: Number, pivotX: Number, pivotY: Number, block: ArtBuilder.() -> Unit) {
        this.degrees = degrees.toFloat()
        this.pivotX = pivotX.toFloat()
        this.pivotY = pivotY.toFloat()
        block()
        this.degrees = 0f
    }

    /** Parts that sparkle around ([x], [y]). */
    internal fun glint(x: Number, y: Number, glint: Glint, block: ArtBuilder.() -> Unit) {
        this.glint = glint
        turn(0, x, y, block)
        this.glint = null
    }

    private fun add(shade: Shade, stroke: Float? = null, alpha: Float = 1f, outline: () -> Path) {
        shapes += ArtShape(shade, outline, stroke, alpha, degrees, pivotX, pivotY, glint)
    }
}

private fun Shade.color(tone: AccentTone, dark: Boolean): Color {
    val spec = LightAccents.getValue(tone)
    return when (this) {
        // The darkest shade would sink into a dark tile.
        Shade.DEEP -> if (dark) lerp(spec.color, spec.fill, 0.5f) else spec.color
        Shade.MAIN -> spec.fill
        Shade.PALE -> DarkAccents.getValue(tone).onContainer
        Shade.WHITE -> Color.White
        Shade.GOLD -> ConfettiGold
        Shade.RED -> SwipeDeleteColor
        Shade.GREEN -> SwipeKeepColor
    }
}

/**
 * Only the drawing, filling the square it is given. Decorative: the text next to it says the same. With [sparkling] its
 * stars twinkle for a moment every few seconds (nothing is redrawn in between), unless the phone's animations are off.
 */
@Composable
fun ArtImage(art: DeckArt, modifier: Modifier = Modifier, sparkling: Boolean = false) {
    val dark = MaterialTheme.appColors.isDark
    val sparkle = remember { Animatable(0f) }
    if (sparkling) {
        LaunchedEffect(Unit) {
            delay(FIRST_SPARKLE_MILLIS)
            while (true) {
                if (ValueAnimator.areAnimatorsEnabled()) {
                    sparkle.animateTo(1f, tween(SPARKLE_MILLIS, easing = LinearEasing))
                    sparkle.snapTo(0f)
                }
                delay(SPARKLE_PAUSE_MILLIS)
            }
        }
    }
    Box(
        modifier.aspectRatio(1f).drawWithCache {
            // Built once per size, so scrolling only replays the paths.
            val parts = art.shapes.map { Triple(it, it.outline(), it.shade.color(art.tone, dark)) }
            val factor = size.width / ART_SIZE
            onDrawBehind {
                scale(factor, Offset.Zero) {
                    parts.forEach { (shape, path, color) ->
                        val style = shape.stroke?.let { Stroke(it, cap = StrokeCap.Round, join = StrokeJoin.Round) } ?: Fill
                        val pivot = Offset(shape.pivotX, shape.pivotY)
                        val glint = shape.glint
                        val out = glint?.at(sparkle.value) ?: 0f
                        val grown = if (glint == null) 1f else glint.rest + (glint.peak - glint.rest) * out
                        if (grown <= 0f) return@forEach
                        withTransform({
                            rotate(shape.degrees + (glint?.turn ?: 0f) * out, pivot)
                            scale(grown, grown, pivot)
                        }) {
                            drawPath(path, color, alpha = shape.alpha, style = style)
                        }
                    }
                }
            }
        },
    )
}

/** The drawing on a tile tinted with its own tone, for rows and lists. */
@Composable
fun ArtTile(art: DeckArt, size: Dp, modifier: Modifier = Modifier, sparkling: Boolean = false) {
    Box(
        modifier.size(size).background(MaterialTheme.appColors.accent(art.tone).container, MaterialTheme.shapes.medium),
        contentAlignment = Alignment.Center,
    ) {
        ArtImage(art, Modifier.fillMaxSize(ART_FRACTION), sparkling)
    }
}

/** How much of its tile a drawing fills. */
internal const val ART_FRACTION = 0.76f

private const val FIRST_SPARKLE_MILLIS = 900L
private const val SPARKLE_MILLIS = 1_300
private const val SPARKLE_PAUSE_MILLIS = 4_500L
