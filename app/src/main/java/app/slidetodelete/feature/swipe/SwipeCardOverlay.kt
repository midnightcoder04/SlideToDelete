package app.slidetodelete.feature.swipe

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.move.AlbumTarget
import app.slidetodelete.data.swipe.ActionBlock
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeDirection
import app.slidetodelete.ui.components.Bounce
import app.slidetodelete.ui.components.bounceScale
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.rememberPressBounce
import app.slidetodelete.ui.theme.OnPhoto
import app.slidetodelete.ui.theme.PHOTO_SCRIM_ALPHA
import app.slidetodelete.ui.theme.PhotoScrim
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.SwipeBlockedColor
import app.slidetodelete.util.DurationFormat
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * What floats over the swipe card (see [SwipeOverlayLayout]): the top card's file info, the album chip when "Move to an
 * album" is on a direction, Undo, and (unless hidden in Settings) one rounded button per direction in the action's
 * colour, with Keep as the larger one in the middle. A button's icon pops when its action has run, by tap or by swipe
 * ([pulses]). Light on a dark scrim, so it reads on any photo in either theme. It does not move with the card; areas
 * without a button or chip pass drags and taps through to the card. [onCovered] gets the part of the card it covers.
 *
 * On a video a sound button ([soundOn], [onSoundChange]) follows the info, and a line to move around in it lies below.
 *
 * With no card left (deck finished) only Undo remains, in theme colours over the empty state.
 */
@Composable
fun SwipeCardOverlay(
    spec: SwipeOverlaySpec,
    top: MediaItem?,
    topState: SwipeCardState,
    canUndo: Boolean,
    album: AlbumTarget?,
    onAct: (MediaItem, SwipeAction) -> Unit,
    onUndo: () -> Unit,
    onChangeAlbum: () -> Unit,
    onCovered: (PaddingValues) -> Unit,
    modifier: Modifier = Modifier,
    soundOn: Boolean = false,
    onSoundChange: (Boolean) -> Unit = {},
    pulses: ActionPulses = remember { ActionPulses() },
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    fun act(direction: SwipeDirection, action: SwipeAction) {
        val item = top ?: return
        if (advancesCard(action, item, album)) {
            scope.launch {
                if (topState.flyOut(direction)) {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    onAct(item, action)
                }
            }
        } else {
            onAct(item, action)
        }
    }

    var showDetails by remember(top?.id) { mutableStateOf(false) }
    if (showDetails && top != null) MediaDetailsSheet(top, onDismiss = { showDetails = false })

    val undo = @Composable { onPhoto: Boolean ->
        UndoButton(enabled = canUndo, onPhoto = onPhoto, pop = rememberPulseBounce(pulses, null)) {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onUndo()
        }
    }

    if (top == null) {
        if (canUndo) {
            Box(modifier.fillMaxSize().padding(Spacing.s), contentAlignment = Alignment.BottomCenter) { undo(false) }
        }
        return
    }

    val directionButtons = @Composable { buttons: List<Pair<SwipeDirection, SwipeAction>>, keepSize: DpSize ->
        buttons.forEach { (direction, action) ->
            key(direction) {
                DirectionButton(action, blockOf(action, top, album), album, rememberPulseBounce(pulses, action), keepSize) { act(direction, action) }
            }
        }
    }
    val info = @Composable { infoModifier: Modifier ->
        FlowRow(
            infoModifier,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            InfoText(top, onClick = { showDetails = true })
            if (spec.albumChip) AlbumChip(album, onChangeAlbum)
            if (top.type == MediaType.VIDEO) SoundButton(soundOn) { onSoundChange(!soundOn) }
        }
    }

    var bottomPx by remember { mutableIntStateOf(0) }
    var endPx by remember { mutableIntStateOf(0) }
    LaunchedEffect(bottomPx, endPx) {
        with(density) { onCovered(PaddingValues(bottom = bottomPx.toDp(), end = endPx.toDp())) }
    }
    val gradient = Brush.verticalGradient(listOf(PhotoScrim.copy(alpha = 0f), PhotoScrim.copy(alpha = PHOTO_SCRIM_ALPHA)))
    val bottomBlock = Modifier
        .fillMaxWidth()
        .background(gradient)
        .padding(start = Spacing.m, end = Spacing.s, top = Spacing.xl, bottom = Spacing.s)

    // Out of the way while the picture is pinched.
    Box(modifier.fillMaxSize().graphicsLayer { alpha = topState.controlsAlpha }.clip(MaterialTheme.shapes.extraLarge)) {
        when (spec.placement) {
            ControlsPlacement.BOTTOM_ROW -> Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .then(bottomBlock)
                    .onSizeChanged {
                        bottomPx = it.height
                        endPx = 0
                    },
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                info(Modifier.fillMaxWidth())
                if (top.type == MediaType.VIDEO) VideoLine(topState.video, Modifier.padding(end = Spacing.s))
                val gap = spec.rowGapDp.dp
                val keepAt = spec.keepIndex
                val keepSize = DpSize(spec.keepWidthDp.dp, KEEP_ROW_HEIGHT)
                if (keepAt < 0) {
                    // No direction keeps: plain buttons side by side, none of them bigger.
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally)) {
                        undo(true)
                        directionButtons(spec.buttons, keepSize)
                    }
                } else {
                    // Two sides of equal width, so Keep is in the middle of the card whatever the other directions do.
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap, Alignment.End)) {
                            undo(true)
                            directionButtons(spec.buttons.take(keepAt), keepSize)
                        }
                        directionButtons(spec.buttons.subList(keepAt, keepAt + 1), keepSize)
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap, Alignment.Start)) {
                            directionButtons(spec.buttons.drop(keepAt + 1), keepSize)
                        }
                    }
                }
            }
            ControlsPlacement.END_COLUMN -> {
                val columnPx = with(density) { (SwipeOverlayLayout.TOUCH_TARGET_DP.dp + Spacing.s * 2).roundToPx() }
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .then(bottomBlock)
                        .padding(end = with(density) { columnPx.toDp() })
                        .onSizeChanged {
                            bottomPx = it.height
                            endPx = columnPx
                        },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        info(Modifier.weight(1f))
                        Spacer(Modifier.width(Spacing.xs))
                        undo(true)
                    }
                    if (top.type == MediaType.VIDEO) VideoLine(topState.video, Modifier.padding(end = Spacing.s))
                }
                // After the info line, whose gradient would otherwise darken the lower buttons.
                Column(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .padding(horizontal = Spacing.s)
                        .background(PhotoScrim.copy(alpha = BUTTON_BACKDROP_ALPHA), MaterialTheme.shapes.medium)
                        .padding(vertical = Spacing.xs),
                ) {
                    directionButtons(spec.buttons, DpSize(TOUCH_TARGET, TOUCH_TARGET))
                }
            }
            ControlsPlacement.UNDO_ONLY -> Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .then(bottomBlock)
                    .onSizeChanged {
                        bottomPx = it.height
                        endPx = 0
                    },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    info(Modifier.weight(1f))
                    Spacer(Modifier.width(Spacing.xs))
                    undo(true)
                }
                if (top.type == MediaType.VIDEO) VideoLine(topState.video, Modifier.padding(end = Spacing.s))
            }
        }
    }
}

/** Size, date and (video and audio) duration of [item] in one line. Tapping it opens all the details. */
@Composable
private fun InfoText(item: MediaItem, onClick: () -> Unit) {
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(item.effectiveDateMillis))
    val duration = item.durationMillis?.takeIf { item.type != MediaType.IMAGE }?.let(DurationFormat::format)
    val rest = listOfNotNull(duration, date)
    val separator = stringResource(R.string.swipe_info_separator)
    Row(
        // Low, so it covers little of the photo; the touch area reaches past it.
        Modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(onClickLabel = stringResource(R.string.details_open), role = Role.Button, onClick = onClick)
            .padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_info), contentDescription = null, tint = OnPhoto, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(Spacing.xs))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(formatSize(item.sizeBytes)) }
                rest.forEach {
                    append(separator)
                    append(it)
                }
            },
            color = OnPhoto,
            style = MaterialTheme.typography.bodySmall.copy(shadow = Shadow(PhotoScrim, blurRadius = TEXT_SHADOW_BLUR)),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "Album: X" (or "Choose album"); tapping it opens the album picker. */
@Composable
private fun AlbumChip(album: AlbumTarget?, onClick: () -> Unit) {
    val changeLabel = stringResource(R.string.swipe_action_change_album)
    Row(
        Modifier
            .minimumInteractiveComponentSize()
            .clip(MaterialTheme.shapes.small)
            .background(PhotoScrim.copy(alpha = BUTTON_BACKDROP_ALPHA))
            .clickable(onClickLabel = changeLabel, role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.m, vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_folder), contentDescription = null, tint = OnPhoto, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(Spacing.xs))
        Text(
            album?.let { stringResource(R.string.swipe_album_current, it.name) } ?: stringResource(R.string.swipe_album_chip_choose),
            color = OnPhoto,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/**
 * One direction's button in the action's colour. A direction that cannot be used on this card ([block]) is drawn grey
 * and faded but still answers a tap, with the reason in a snackbar (as a swipe that way does). Keep is the main button:
 * it takes [keepSize] and a larger tick.
 */
@Composable
private fun DirectionButton(action: SwipeAction, block: ActionBlock?, album: AlbumTarget?, pop: Bounce, keepSize: DpSize, onClick: () -> Unit) {
    val main = action == SwipeAction.KEEP
    val name = actionName(action, album)
    val label = if (block == null) name else stringResource(R.string.swipe_action_blocked_named, name, stringResource(block.shortLabel))
    OverlayButton(
        icon = action.icon,
        label = label,
        container = if (block == null) action.color else SwipeBlockedColor.copy(alpha = BLOCKED_ALPHA),
        content = if (block == null) OnPhoto else OnPhoto.copy(alpha = BLOCKED_ALPHA),
        enabled = true,
        onClick = onClick,
        pop = pop,
        size = if (main) keepSize else DpSize(TOUCH_TARGET, TOUCH_TARGET),
        inset = if (main && keepSize.width > TOUCH_TARGET) 0.dp else BUTTON_INSET,
        iconSize = if (main) KEEP_ICON_SIZE else ICON_SIZE,
        shape = if (main) MaterialTheme.shapes.medium else MaterialTheme.shapes.small,
    )
}

/** Undo: frosted over a photo, theme colours over the deck-finished state. */
@Composable
private fun UndoButton(enabled: Boolean, onPhoto: Boolean, pop: Bounce, onClick: () -> Unit) {
    OverlayButton(
        icon = R.drawable.ic_undo,
        label = stringResource(R.string.swipe_action_undo),
        container = if (onPhoto) OnPhoto.copy(alpha = FROSTED_ALPHA) else MaterialTheme.colorScheme.secondary,
        content = if (onPhoto) OnPhoto else MaterialTheme.colorScheme.onSecondary,
        enabled = enabled,
        onClick = onClick,
        pop = pop,
    )
}

/** Shows whether videos have sound; tapping it mutes or unmutes this and the following videos. */
@Composable
private fun SoundButton(on: Boolean, onClick: () -> Unit) {
    OverlayButton(
        icon = if (on) R.drawable.ic_volume_up else R.drawable.ic_volume_off,
        label = stringResource(if (on) R.string.swipe_sound_mute else R.string.swipe_sound_unmute),
        container = PhotoScrim.copy(alpha = BUTTON_BACKDROP_ALPHA),
        content = OnPhoto,
        enabled = true,
        onClick = onClick,
    )
}

/**
 * An icon on a rounded rectangle. All of [size] (at least 48 dp each way) answers a tap; the visible shape is [inset]
 * smaller on every side. It shrinks while pressed, and [pop] scales the icon; both only while drawing. A long press
 * shows [label] as a tooltip.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OverlayButton(
    icon: Int,
    label: String,
    container: Color,
    content: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    pop: Bounce? = null,
    size: DpSize = DpSize(TOUCH_TARGET, TOUCH_TARGET),
    inset: Dp = BUTTON_INSET,
    iconSize: Dp = ICON_SIZE,
    shape: Shape = MaterialTheme.shapes.small,
) {
    val source = remember { MutableInteractionSource() }
    val press = rememberPressBounce(source)
    val strength = if (enabled) 1f else DISABLED_ALPHA
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        Box(
            Modifier
                .size(size)
                // The press is shown on the visible shape below, not on the whole touch target.
                .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label }
                .padding(inset)
                .bounceScale(press)
                .clip(shape)
                .background(container.copy(alpha = container.alpha * strength))
                .indication(source, ripple(color = content)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = content.copy(alpha = content.alpha * strength),
                modifier = Modifier.size(iconSize).then(if (pop != null) Modifier.bounceScale(pop) else Modifier),
            )
        }
    }
}

private val TOUCH_TARGET = SwipeOverlayLayout.TOUCH_TARGET_DP.dp
private val BUTTON_INSET = 2.dp
private val ICON_SIZE = 22.dp
private val KEEP_ROW_HEIGHT = 54.dp
private val KEEP_ICON_SIZE = 30.dp
private const val BUTTON_BACKDROP_ALPHA = 0.45f
private const val FROSTED_ALPHA = 0.22f
private const val BLOCKED_ALPHA = 0.6f
private const val DISABLED_ALPHA = 0.45f
private const val TEXT_SHADOW_BLUR = 6f
