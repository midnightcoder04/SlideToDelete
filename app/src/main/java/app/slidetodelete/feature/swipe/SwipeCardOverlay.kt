package app.slidetodelete.feature.swipe

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.move.AlbumTarget
import app.slidetodelete.data.swipe.ActionBlock
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeDirection
import app.slidetodelete.ui.components.formatSize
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
 * album" is on a direction, Undo, and (unless hidden in Settings) one small button per direction in the action's
 * colour. Light on a dark scrim, so it reads on any photo in either theme. It does not move with the card; areas
 * without a button or chip pass drags and taps through to the card. [onCovered] gets the part of the card it covers.
 *
 * On a video a sound button ([soundOn], [onSoundChange]) follows the info.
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

    val undo = @Composable { onPhoto: Boolean ->
        UndoButton(enabled = canUndo, onPhoto = onPhoto) {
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

    val directionButtons = @Composable {
        spec.buttons.forEach { (direction, action) ->
            DirectionButton(action, blockOf(action, top, album), album) { act(direction, action) }
        }
    }
    val info = @Composable { infoModifier: Modifier ->
        FlowRow(
            infoModifier,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            InfoText(top)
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

    Box(modifier.fillMaxSize().clip(MaterialTheme.shapes.extraLarge)) {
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
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterHorizontally)) {
                    undo(true)
                    directionButtons()
                }
            }
            ControlsPlacement.END_COLUMN -> {
                val columnPx = with(density) { (SwipeOverlayLayout.TOUCH_TARGET_DP.dp + Spacing.s * 2).roundToPx() }
                Column(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .padding(horizontal = Spacing.s)
                        .background(PhotoScrim.copy(alpha = BUTTON_BACKDROP_ALPHA), CircleShape)
                        .padding(vertical = Spacing.xs),
                ) {
                    directionButtons()
                }
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .then(bottomBlock)
                        .padding(end = with(density) { columnPx.toDp() })
                        .onSizeChanged {
                            bottomPx = it.height
                            endPx = columnPx
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    info(Modifier.weight(1f))
                    Spacer(Modifier.width(Spacing.xs))
                    undo(true)
                }
            }
            ControlsPlacement.UNDO_ONLY -> Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .then(bottomBlock)
                    .onSizeChanged {
                        bottomPx = it.height
                        endPx = 0
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                info(Modifier.weight(1f))
                Spacer(Modifier.width(Spacing.xs))
                undo(true)
            }
        }
    }
}

/** Size, resolution or duration, date and folder of [item]; up to two lines, then an ellipsis (large font sizes). */
@Composable
private fun InfoText(item: MediaItem) {
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(item.effectiveDateMillis))
    val detail = when {
        item.type != MediaType.IMAGE && item.durationMillis != null -> DurationFormat.format(item.durationMillis)
        item.width != null && item.height != null -> stringResource(R.string.swipe_resolution, item.width, item.height)
        else -> null
    }
    val rest = listOfNotNull(detail, date, item.bucketName?.takeIf { it.isNotBlank() })
    val separator = stringResource(R.string.swipe_info_separator)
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
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/** "Album: X" (or "Choose album"); tapping it opens the album picker. */
@Composable
private fun AlbumChip(album: AlbumTarget?, onClick: () -> Unit) {
    val changeLabel = stringResource(R.string.swipe_action_change_album)
    Row(
        Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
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
 * and faded but still answers a tap, with the reason in a snackbar (as a swipe that way does).
 */
@Composable
private fun DirectionButton(action: SwipeAction, block: ActionBlock?, album: AlbumTarget?, onClick: () -> Unit) {
    val name = actionName(action, album)
    val label = if (block == null) name else stringResource(R.string.swipe_action_blocked_named, name, stringResource(block.shortLabel))
    OverlayButton(
        icon = action.icon,
        label = label,
        container = if (block == null) action.color else SwipeBlockedColor.copy(alpha = BLOCKED_ALPHA),
        content = if (block == null) OnPhoto else OnPhoto.copy(alpha = BLOCKED_ALPHA),
        enabled = true,
        onClick = onClick,
    )
}

/** Undo: frosted over a photo, theme colours over the deck-finished state. */
@Composable
private fun UndoButton(enabled: Boolean, onPhoto: Boolean, onClick: () -> Unit) {
    OverlayButton(
        icon = R.drawable.ic_undo,
        label = stringResource(R.string.swipe_action_undo),
        container = if (onPhoto) OnPhoto.copy(alpha = FROSTED_ALPHA) else MaterialTheme.colorScheme.secondary,
        content = if (onPhoto) OnPhoto else MaterialTheme.colorScheme.onSecondary,
        enabled = enabled,
        onClick = onClick,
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

/** A 40 dp round icon button in a 48 dp slot (its touch target); a long press shows [label] as a tooltip. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OverlayButton(icon: Int, label: String, container: Color, content: Color, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(SwipeOverlayLayout.TOUCH_TARGET_DP.dp), contentAlignment = Alignment.Center) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip = { PlainTooltip { Text(label) } },
            state = rememberTooltipState(),
        ) {
            FilledIconButton(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.size(BUTTON_SIZE),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = container,
                    contentColor = content,
                    disabledContainerColor = container.copy(alpha = container.alpha * DISABLED_ALPHA),
                    disabledContentColor = content.copy(alpha = content.alpha * DISABLED_ALPHA),
                ),
            ) {
                Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(ICON_SIZE))
            }
        }
    }
}

private val BUTTON_SIZE = 40.dp
private val ICON_SIZE = 20.dp
private const val BUTTON_BACKDROP_ALPHA = 0.45f
private const val FROSTED_ALPHA = 0.22f
private const val BLOCKED_ALPHA = 0.6f
private const val DISABLED_ALPHA = 0.45f
private const val TEXT_SHADOW_BLUR = 6f
