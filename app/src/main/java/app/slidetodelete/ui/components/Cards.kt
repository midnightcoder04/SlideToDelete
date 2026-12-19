package app.slidetodelete.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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

/** A size such as "12.4 GB" that counts up (see [animatedLong]). */
@Composable
fun AnimatedSizeText(bytes: Long, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val final = formatSize(bytes)
    Text(
        formatSize(animatedLong(bytes)),
        style = style,
        color = color,
        // TalkBack reads the final value, not the frames.
        modifier = modifier.clearAndSetSemantics { contentDescription = final },
    )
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
) {
    Surface(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.tertiaryContainer) {
        Column(Modifier.padding(Spacing.card), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    painterResource(icon),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(top = 2.dp).size(24.dp),
                )
                Spacer(Modifier.width(Spacing.m))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                    Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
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
 * Donut chart of storage. Segments sweep in from zero on first display ([progress] is driven by the caller so the
 * centre text and the ring can share one animation). Drawn on a Canvas: no recomposition per frame.
 */
@Composable
fun StorageRing(
    segments: List<RingSegment>,
    trackColor: Color,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 18.dp,
    description: String? = null,
) {
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(Unit) { sweep.animateTo(1f, tween(1_100, easing = FastOutSlowInEasing)) }
    Canvas(modifier.then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) {
        val stroke = strokeWidth.toPx()
        val arcSize = Size(size.minDimension - stroke, size.minDimension - stroke)
        val topLeft = Offset((size.width - arcSize.width) / 2f, (size.height - arcSize.height) / 2f)
        drawArc(trackColor, 0f, 360f, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke))
        val total = 360f * sweep.value
        // A small gap between segments; round caps make each read as its own share.
        val gap = if (segments.count { it.fraction > 0f } > 1) GAP_DEGREES else 0f
        var start = -90f
        segments.forEach { seg ->
            val angle = 360f * seg.fraction.coerceIn(0f, 1f)
            val visible = (minOf(start + 90f + angle, total) - (start + 90f)).coerceAtLeast(0f)
            val drawn = (visible - gap).coerceAtLeast(0f)
            if (drawn > 0.5f) {
                drawArc(
                    seg.color,
                    start + gap / 2f,
                    drawn,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            start += angle
        }
    }
}

/** Small coloured dot plus label, the legend of [StorageRing]. */
@Composable
fun LegendDot(color: Color, modifier: Modifier = Modifier) {
    Surface(color = color, shape = CircleShape, modifier = modifier.size(10.dp)) {}
}

private const val GAP_DEGREES = 14f
