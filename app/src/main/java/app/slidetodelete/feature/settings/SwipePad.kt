package app.slidetodelete.feature.settings

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.slidetodelete.R
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeDirection
import app.slidetodelete.feature.swipe.arrowRotation
import app.slidetodelete.feature.swipe.buttonLabel
import app.slidetodelete.feature.swipe.color
import app.slidetodelete.feature.swipe.icon
import app.slidetodelete.feature.swipe.label
import app.slidetodelete.ui.theme.SlideToDeleteTheme
import app.slidetodelete.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What each swipe does, laid out like the gesture itself: a card with a label on every side. Tapping a label lists the
 * actions for that direction ([onAssign]); after a choice the card shows that swipe once. Used by Settings and by the
 * introduction. Not [enabled], it only shows them, faded.
 */
@Composable
fun SwipePad(actions: SwipeActionMap, onAssign: (SwipeDirection, SwipeAction?) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var editing by rememberSaveable { mutableStateOf<SwipeDirection?>(null) }
    var shown by remember { mutableStateOf<SwipeDirection?>(null) }
    // Counts the choices, so choosing the same direction again shows it again.
    var choices by remember { mutableIntStateOf(0) }
    val label = @Composable { direction: SwipeDirection, m: Modifier ->
        DirectionLabel(direction, actions.actionFor(direction), onClick = { editing = direction }, m, enabled)
    }
    Column(modifier.fillMaxWidth().alpha(if (enabled) 1f else DISABLED_ALPHA), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        label(SwipeDirection.UP, Modifier.widthIn(min = LABEL_MIN_WIDTH))
        Row(
            Modifier.fillMaxWidth().zIndex(1f),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            label(SwipeDirection.LEFT, Modifier.weight(1f))
            PadCard(shown, shown?.let(actions::actionFor), choices, Modifier.zIndex(1f))
            label(SwipeDirection.RIGHT, Modifier.weight(1f))
        }
        label(SwipeDirection.DOWN, Modifier.widthIn(min = LABEL_MIN_WIDTH))
    }
    editing?.let { direction ->
        ActionChoiceDialog(
            direction = direction,
            current = actions.actionFor(direction),
            onPick = { action ->
                editing = null
                onAssign(direction, action)
                shown = direction
                choices++
            },
            onDismiss = { editing = null },
        )
    }
}

/** An arrow, the action's sign in its colour and its name: one button. */
@Composable
private fun DirectionLabel(direction: SwipeDirection, action: SwipeAction?, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val spoken = stringResource(R.string.swipe_hint_row, stringResource(direction.settingsTitle), stringResource(action?.label ?: R.string.swipe_action_none))
    val change = stringResource(R.string.settings_swipe_change)
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerHighest,
        modifier = modifier.clearAndSetSemantics {
            contentDescription = spoken
            role = Role.Button
            if (enabled) {
                onClick(change) {
                    onClick()
                    true
                }
            } else {
                disabled()
            }
        },
    ) {
        Column(
            Modifier.heightIn(min = 56.dp).padding(horizontal = Spacing.s, vertical = Spacing.s),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                val arrow = @Composable {
                    Icon(
                        painterResource(R.drawable.ic_arrow_upward),
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp).rotate(direction.arrowRotation),
                    )
                }
                // The arrow stands on the side it points to.
                if (direction != SwipeDirection.RIGHT) arrow()
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(action?.color ?: colors.outlineVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    if (action != null) Icon(painterResource(action.icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                if (direction == SwipeDirection.RIGHT) arrow()
            }
            Spacer(Modifier.height(Spacing.xs))
            Text(
                stringResource(action?.buttonLabel ?: R.string.swipe_action_none),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The card in the middle; swipes towards [direction] and comes back whenever [play] goes up. */
@Composable
private fun PadCard(direction: SwipeDirection?, action: SwipeAction?, play: Int, modifier: Modifier = Modifier) {
    val offset = remember { Animatable(0f) }
    var stamped by remember { mutableStateOf(false) }
    LaunchedEffect(play) {
        offset.snapTo(0f)
        stamped = false
        // Without an action the card does not move, as in a deck.
        if (play == 0 || action == null) return@LaunchedEffect
        delay(150)
        launch {
            delay(120)
            stamped = true
        }
        offset.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        delay(500)
        stamped = false
        offset.animateTo(0f, tween(350))
    }
    val travel = with(LocalDensity.current) { TRAVEL.toPx() }
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        shadowElevation = 4.dp,
        modifier = modifier
            .size(width = CARD_WIDTH, height = CARD_HEIGHT)
            .preferredFrameRate(FrameRateCategory.High)
            .graphicsLayer {
                val way = offset.value * travel
                when (direction) {
                    SwipeDirection.LEFT -> translationX = -way
                    SwipeDirection.RIGHT -> translationX = way
                    SwipeDirection.UP -> translationY = -way
                    SwipeDirection.DOWN -> translationY = way
                    null -> Unit
                }
                rotationZ = translationX / travel * TILT
            }
            .clearAndSetSemantics {},
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (stamped && action != null) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(action.color), contentAlignment = Alignment.Center) {
                    Icon(painterResource(action.icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
                }
            } else {
                Icon(painterResource(R.drawable.ic_browse), contentDescription = null, modifier = Modifier.size(40.dp))
            }
        }
    }
}

@Composable
private fun ActionChoiceDialog(direction: SwipeDirection, current: SwipeAction?, onPick: (SwipeAction?) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(direction.settingsTitle)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                (SwipeAction.entries + null).forEach { action ->
                    ChoiceRow(
                        title = stringResource(action?.label ?: R.string.swipe_action_none),
                        body = stringResource(action.description),
                        selected = action == current,
                        onClick = { onPick(action) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@get:StringRes
private val SwipeDirection.settingsTitle: Int
    get() = when (this) {
        SwipeDirection.LEFT -> R.string.settings_swipe_left
        SwipeDirection.RIGHT -> R.string.settings_swipe_right
        SwipeDirection.UP -> R.string.settings_swipe_up
        SwipeDirection.DOWN -> R.string.settings_swipe_down
    }

@get:StringRes
private val SwipeAction?.description: Int
    get() = when (this) {
        SwipeAction.DELETE -> R.string.settings_swipe_desc_delete
        SwipeAction.KEEP -> R.string.settings_swipe_desc_keep
        SwipeAction.LATER -> R.string.settings_swipe_desc_later
        SwipeAction.SHARE -> R.string.settings_swipe_desc_share
        SwipeAction.FAVORITE -> R.string.settings_swipe_desc_favorite
        SwipeAction.MOVE_TO_ALBUM -> R.string.settings_swipe_desc_album
        SwipeAction.SHRINK -> R.string.settings_swipe_desc_shrink
        null -> R.string.settings_swipe_desc_none
    }

private val CARD_WIDTH = 112.dp
private val CARD_HEIGHT = 148.dp
private val LABEL_MIN_WIDTH = 104.dp
private val TRAVEL = 64.dp
private const val TILT = 10f
private const val DISABLED_ALPHA = 0.45f

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun SwipePadPreview() {
    SlideToDeleteTheme { SwipePad(SwipeActionMap.DEFAULT, { _, _ -> }, Modifier.padding(Spacing.l)) }
}
