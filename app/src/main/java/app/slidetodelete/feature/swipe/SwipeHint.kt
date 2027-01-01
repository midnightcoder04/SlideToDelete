package app.slidetodelete.feature.swipe

import android.animation.ValueAnimator
import androidx.annotation.StringRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.data.move.AlbumTarget
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeDirection
import app.slidetodelete.ui.theme.OnPhoto
import app.slidetodelete.ui.theme.PhotoScrim
import app.slidetodelete.ui.theme.Spacing
import kotlin.math.PI
import kotlin.math.sin

/** One row per direction that does something, as configured in Settings. Shown by the introduction. */
@Composable
fun SwipeHintRows(actions: SwipeActionMap, modifier: Modifier = Modifier, album: AlbumTarget? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.assigned.forEach { (direction, action) ->
            HintRow(
                rotation = direction.arrowRotation,
                color = action.color,
                text = stringResource(R.string.swipe_hint_row, stringResource(direction.label), actionHint(action, album)),
            )
        }
    }
}

@Composable
private fun HintRow(rotation: Float, color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = CircleShape, color = color, modifier = Modifier.size(32.dp)) {
            Box(contentAlignment = Alignment.Center) {
                // ic_arrow_upward rotated: -90 points left, 90 points right.
                Icon(
                    painterResource(R.drawable.ic_arrow_upward),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp).rotate(rotation),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false))
    }
}

/**
 * The first-run tutorial over the real top card: one idea per step (see [SwipeTutorial.steps]), a small moving cue for
 * the gesture and one line of text in a panel at the bottom. The card underneath stays draggable; the screen turns a
 * practice swipe into [SwipeTutorial.afterSwipe] instead of a decision. "Next" and "Skip" always work, so TalkBack
 * users never need the gesture; each step's text is announced as it changes. With animations off the cue stands still.
 * While [browsing] the sideways swipes are only mentioned, as they decide nothing.
 * The last step adds that nothing is removed until Review; [lastTried] says its swipe was practised, which ends the cue.
 */
@Composable
fun SwipeTutorialOverlay(
    steps: List<TutorialStep>,
    index: Int,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    album: AlbumTarget? = null,
    lastTried: Boolean = false,
    browsing: Boolean = false,
) {
    val step = steps.getOrNull(index) ?: return
    val last = index == steps.lastIndex
    val animate = remember { ValueAnimator.areAnimatorsEnabled() }
    val text = when (step) {
        is TutorialStep.Swipe -> step.moves.map { (direction, action) ->
            stringResource(direction.tutorialLine, actionHint(action, album))
        }.joinToString(" ")
        TutorialStep.Finish -> stringResource(R.string.swipe_tutorial_finish)
    }
    val notes = buildList {
        if (browsing && last) add(stringResource(R.string.swipe_tutorial_browse))
        if (step is TutorialStep.Swipe && !(last && lastTried)) add(stringResource(R.string.swipe_tutorial_practice))
        if (step is TutorialStep.Swipe && last) add(stringResource(R.string.swipe_tutorial_finish))
        if (last) add(stringResource(R.string.swipe_hint_settings))
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (!(last && lastTried)) key(index) { GestureCue(step, animate, Modifier.align(Alignment.Center)) }
        Card(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(Spacing.s)
                // Scrolls at large font sizes or in landscape rather than covering the whole card.
                .heightIn(max = maxHeight * PANEL_MAX_FRACTION),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(Spacing.l)) {
                Column(
                    Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Text(
                        stringResource(R.string.swipe_tutorial_step, index + 1, steps.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(text, style = MaterialTheme.typography.titleMedium)
                    notes.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                Spacer(Modifier.height(Spacing.s))
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.End),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!last) TextButton(onClick = onSkip) { Text(stringResource(R.string.swipe_tutorial_skip)) }
                    Button(onClick = onNext) {
                        Text(stringResource(if (last) R.string.swipe_tutorial_done else R.string.swipe_tutorial_next))
                    }
                }
            }
        }
    }
}

/**
 * The moving hint in the middle of the card: an arrow in the action's colour sliding the way to swipe (two for the
 * vertical step), or the Undo sign gently pulsing when no direction does anything. Decorative: no semantics, no touch handling.
 */
@Composable
private fun GestureCue(step: TutorialStep, animate: Boolean, modifier: Modifier = Modifier) {
    // Kept as state and only read while drawing, so the cue does not recompose for every frame.
    val phaseState = if (animate) {
        val transition = rememberInfiniteTransition(label = "tutorial cue")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(CUE_MILLIS, easing = FastOutSlowInEasing), RepeatMode.Restart),
            label = "tutorial cue phase",
        )
    } else {
        null
    }
    Box(modifier.clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        when (step) {
            is TutorialStep.Swipe -> step.moves.forEach { (direction, action) ->
                // Vertical arrows start a little above or below the middle so both fit when up and down are shown.
                val start = if (step.moves.size > 1) CUE_SPREAD else 0.dp
                CueBubble(
                    icon = R.drawable.ic_arrow_upward,
                    color = action.color,
                    rotation = direction.arrowRotation,
                    modifier = Modifier.preferredFrameRate(FrameRateCategory.High).graphicsLayer {
                        val phase = phaseState?.value
                        val travel = (start + CUE_TRAVEL * (phase ?: STATIC_PHASE)).toPx()
                        val (x, y) = when (direction) {
                            SwipeDirection.LEFT -> -travel to 0f
                            SwipeDirection.RIGHT -> travel to 0f
                            SwipeDirection.UP -> 0f to -travel
                            SwipeDirection.DOWN -> 0f to travel
                        }
                        translationX = x
                        translationY = y
                        // Fades in, travels, fades out, so the restart is not a jump.
                        alpha = phase?.let { sin(it * PI).toFloat().coerceIn(0f, 1f) } ?: 1f
                    },
                )
            }
            TutorialStep.Finish -> CueBubble(
                icon = R.drawable.ic_undo,
                color = PhotoScrim.copy(alpha = UNDO_CUE_ALPHA),
                rotation = 0f,
                modifier = Modifier.preferredFrameRate(FrameRateCategory.High).graphicsLayer {
                    val phase = phaseState?.value
                    val s = 1f + PULSE * (phase?.let { sin(it * PI).toFloat() } ?: 0f)
                    scaleX = s
                    scaleY = s
                },
            )
        }
    }
}

@Composable
private fun CueBubble(icon: Int, color: Color, rotation: Float, modifier: Modifier = Modifier) {
    Box(modifier.size(56.dp).shadow(6.dp, CircleShape).background(color, CircleShape), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), contentDescription = null, tint = OnPhoto, modifier = Modifier.size(32.dp).rotate(rotation))
    }
}

@get:StringRes
private val SwipeDirection.tutorialLine: Int
    get() = when (this) {
        SwipeDirection.LEFT -> R.string.swipe_tutorial_left
        SwipeDirection.RIGHT -> R.string.swipe_tutorial_right
        SwipeDirection.UP -> R.string.swipe_tutorial_up
        SwipeDirection.DOWN -> R.string.swipe_tutorial_down
    }

private const val CUE_MILLIS = 1400
private val CUE_TRAVEL = 56.dp
private val CUE_SPREAD = 36.dp
private const val STATIC_PHASE = 0.5f
private const val PULSE = 0.12f
private const val UNDO_CUE_ALPHA = 0.6f
private const val PANEL_MAX_FRACTION = 0.6f
