package app.slidetodelete.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import app.slidetodelete.ui.components.art.ArtTile
import app.slidetodelete.ui.components.art.DeckArt
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.slidetodelete.R
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.numberLarge

/**
 * A value that counts up from zero the first time it is shown and then animates between later values. Only the
 * caller's text recomposes per frame.
 */
@Composable
fun animatedLong(target: Long, durationMillis: Int = 900): Long {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target) {
        anim.animateTo(target.toFloat(), tween(durationMillis, easing = FastOutSlowInEasing))
    }
    // Float precision is plenty for a displayed size; the final frame shows the exact target.
    return if (anim.isRunning) anim.value.toLong() else target
}

/**
 * A size such as "12.4 GB" that counts up (see [animatedLong]). Always one line, as large as the final value fits, and the
 * final value alone decides the space it takes: the frames in between never wrap or move what is around it.
 */
@Composable
fun AnimatedSizeText(bytes: Long, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val final = formatSize(bytes)
    var fitted by remember(style) { mutableStateOf(style.fontSize) }
    // TalkBack reads the final value, not the frames.
    Box(modifier.clearAndSetSemantics { contentDescription = final }) {
        Text(
            final,
            style = style,
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * MIN_SIZE_SCALE, maxFontSize = style.fontSize, stepSize = 1.sp),
            onTextLayout = { fitted = it.layoutInput.style.fontSize },
            modifier = Modifier.alpha(0f),
        )
        Text(
            formatSize(animatedLong(bytes)),
            style = style.copy(fontSize = fitted),
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
            modifier = Modifier.matchParentSize(),
        )
    }
}

private const val MIN_SIZE_SCALE = 0.5f

/**
 * Text that changes many times while something runs ("Read 1,500 of 33,100 items"). It takes the space of the tallest of
 * [widest] from the start, so it never goes from one line to two and back.
 */
@Composable
fun SteadyText(
    text: String,
    widest: List<String>,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    val steady = style.copy(fontFeatureSettings = "tnum")
    Box(modifier) {
        widest.forEach { Text(it, style = steady, modifier = Modifier.alpha(0f).clearAndSetSemantics { }) }
        Text(text, style = steady, color = color)
    }
}

/** One figure with a label (stats, compression results, storage). */
@Composable
fun StatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Surface(modifier = modifier, shape = MaterialTheme.shapes.large, color = containerColor) {
        Column(Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.numberLarge, color = valueColor)
            if (supporting != null) {
                Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Explains a missing permission or access and offers to fix it. Buttons wrap under each other when they do not
 * fit side by side (large fonts, narrow screens).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccessPrompt(
    title: String,
    body: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int = R.drawable.ic_info,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    dismissLabel: String? = null,
    art: DeckArt? = null,
) {
    // With a drawing it is an offer among other cards, not a notice: the drawing brings the colour.
    val container = if (art == null) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainer
    Surface(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = container, contentColor = contentColorFor(container)) {
        Column(Modifier.padding(Spacing.card), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Row(verticalAlignment = Alignment.Top) {
                if (art != null) ArtTile(art, size = 52.dp) else Icon(painterResource(icon), contentDescription = null, modifier = Modifier.padding(top = 2.dp).size(24.dp))
                Spacer(Modifier.width(Spacing.m))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(body, style = MaterialTheme.typography.bodyMedium)
                }
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                if (onDismiss != null && dismissLabel != null) {
                    TextButton(onClick = onDismiss) { Text(dismissLabel) }
                }
                if (onSecondary != null && secondaryLabel != null) {
                    TextButton(onClick = onSecondary) { Text(secondaryLabel) }
                }
                Button(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

/** One coloured share of a [StorageRing]. */
data class RingSegment(val fraction: Float, val color: Color)

/**
 * Segmented donut chart of storage: one flat-ended arc per non-zero share, separated by thin even gaps, with the
 * free space as the track after the last share. The gap and the minimum size of a share are lengths along the
 * ring's centre line, so they look the same at any ring size (angles from [ringArcs]). Everything sweeps in
 * clockwise from 12 o'clock on first display. Drawn on a Canvas: no recomposition per frame.
 */
@Composable
fun StorageRing(
    segments: List<RingSegment>,
    trackColor: Color,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 18.dp,
    gap: Dp = RingGap,
    minSegment: Dp = RingMinSegment,
    description: String? = null,
) {
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(Unit) { sweep.animateTo(1f, tween(1_100, easing = FastOutSlowInEasing)) }
    val fractions = remember(segments) { segments.map { it.fraction } }
    Canvas(modifier.then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) {
        val stroke = strokeWidth.toPx()
        val radius = (size.minDimension - stroke) / 2f
        if (radius <= 0f) return@Canvas
        val arcSize = Size(radius * 2f, radius * 2f)
        val topLeft = Offset(center.x - radius, center.y - radius)
        val layout = ringArcs(fractions, gapDegrees = arcDegrees(gap.toPx(), radius), minDegrees = arcDegrees(minSegment.toPx(), radius))
        val shown = 360f * sweep.value
        fun draw(arc: RingArc, color: Color) {
            val visible = minOf(arc.end, shown) - arc.start
            if (visible > 0f) {
                drawArc(color, arc.start - 90f, visible, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
            }
        }
        layout.segments.forEach { draw(it, segments[it.index].color) }
        layout.free?.let { draw(it, trackColor) }
    }
}

/** The gap between two shares of a [StorageRing], along its centre line. */
val RingGap: Dp = 3.dp

/** The smallest a non-zero share of a [StorageRing] is drawn, along its centre line. */
val RingMinSegment: Dp = 4.dp

/** Small coloured dot plus label, the legend of [StorageRing]. */
@Composable
fun LegendDot(color: Color, modifier: Modifier = Modifier) {
    Surface(color = color, shape = CircleShape, modifier = modifier.size(10.dp)) {}
}

