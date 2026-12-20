package app.slidetodelete.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.data.stats.GoalMath
import app.slidetodelete.data.stats.GoalProgress
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.ConfettiGold
import app.slidetodelete.ui.theme.Spacing
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** No goal yet: a quiet invitation to set one. */
@Composable
fun SetGoalCard(onSetGoal: () -> Unit) {
    AppCard(contentPadding = PaddingValues(start = Spacing.card, end = Spacing.s, top = Spacing.m, bottom = Spacing.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.goal_invite),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.s))
            FilledTonalButton(onClick = onSetGoal) { Text(stringResource(R.string.goal_set)) }
        }
    }
}

/** Progress toward the goal; on completion a one-time burst and the option to set a new goal. */
@Composable
fun GoalCard(progress: GoalProgress, onNewGoal: () -> Unit, onClear: () -> Unit, onCelebrated: () -> Unit) {
    val complete = progress.complete
    val shown by animateFloatAsState(progress.fraction, tween(900), label = "goal")
    Box {
        AppCard(containerColor = if (complete) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
            Text(
                stringResource(if (complete) R.string.goal_done_title else R.string.goal_title, formatSize(progress.goal.targetBytes)),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(Spacing.m))
            LinearProgressIndicator(
                progress = { shown },
                modifier = Modifier.fillMaxWidth().height(10.dp),
                strokeCap = StrokeCap.Round,
                gapSize = 4.dp,
            )
            Spacer(Modifier.height(Spacing.s))
            Text(
                if (complete) {
                    stringResource(R.string.goal_done_body, formatSize(progress.freedBytes))
                } else {
                    stringResource(R.string.goal_progress, formatSize(progress.freedBytes), formatSize(progress.remainingBytes))
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.End)) {
                TextButton(onClick = onClear) { Text(stringResource(R.string.goal_clear)) }
                TextButton(onClick = onNewGoal) {
                    Text(stringResource(if (complete) R.string.goal_new else R.string.goal_change))
                }
            }
        }
        if (complete && !progress.goal.celebrated) {
            Confetti(onFinished = onCelebrated, modifier = Modifier.matchParentSize())
        }
    }
}

/** A short burst of coloured dots drawn on a Canvas; runs once, then reports [onFinished]. */
@Composable
private fun Confetti(onFinished: () -> Unit, modifier: Modifier = Modifier) {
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
        t.animateTo(1f, tween(1_600, easing = LinearEasing))
        onFinished()
    }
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

/** Presets plus a custom amount in GB. [onSet] receives bytes. */
@Composable
fun GoalDialog(current: Long?, onDismiss: () -> Unit, onSet: (Long) -> Unit) {
    var selected by rememberSaveable { mutableLongStateOf(current?.takeIf { it in GoalMath.PRESETS } ?: GoalMath.PRESETS[1]) }
    var custom by rememberSaveable { mutableStateOf("") }
    val customBytes = GoalMath.parseGigabytes(custom)
    val customInvalid = custom.isNotBlank() && customBytes == null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.goal_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.goal_dialog_body), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GoalMath.PRESETS.forEach { bytes ->
                        FilterChip(
                            selected = custom.isBlank() && selected == bytes,
                            onClick = {
                                selected = bytes
                                custom = ""
                            },
                            label = { Text(formatSize(bytes)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = custom,
                    onValueChange = { custom = it.take(8) },
                    label = { Text(stringResource(R.string.goal_dialog_custom)) },
                    suffix = { Text(stringResource(R.string.goal_dialog_gb)) },
                    isError = customInvalid,
                    supportingText = if (customInvalid) {
                        { Text(stringResource(R.string.goal_dialog_invalid)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !customInvalid,
                onClick = { onSet(customBytes ?: selected) },
            ) { Text(stringResource(R.string.goal_set)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
