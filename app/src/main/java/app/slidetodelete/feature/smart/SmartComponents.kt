package app.slidetodelete.feature.smart

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.ui.components.ProtectedBadge
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.ui.components.BottomActionBar
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.SelectableMediaTile
import app.slidetodelete.ui.components.SelectionTone
import app.slidetodelete.ui.components.TileBounds
import app.slidetodelete.ui.components.tileBounds
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing

/**
 * A media tile of the smart cleanup views: the shared [SelectableMediaTile] in the destructive tone (selected
 * means "will be staged for deletion"). Tapping opens the photo; the round mark, or holding the photo, selects it.
 * [badge] is a short label such as "Best" or "Keep"; [onSetKeeper] adds a bookmark button (duplicate groups).
 */
@Composable
fun MediaTile(
    item: MediaItem,
    selected: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    bounds: TileBounds? = null,
    badge: String? = null,
    caption: String? = null,
    enabled: Boolean = true,
    onSetKeeper: (() -> Unit)? = null,
    isKeeper: Boolean = false,
    isProtected: Boolean = false,
    tone: SelectionTone = SelectionTone.DESTRUCTIVE,
    onPreview: (() -> Unit)? = null,
    aspect: Float = 1f,
    large: Boolean = false,
    onAspect: ((Float) -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    val toggle = {
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        onToggle()
    }
    SelectableMediaTile(
        thumbnailUri = item.uri,
        contentDescription = item.displayName,
        selected = selected,
        tone = tone,
        caption = caption ?: formatSize(item.sizeBytes),
        label = badge,
        isVideo = item.type == MediaType.VIDEO,
        extra = if (isProtected) {
            { ProtectedBadge(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = if (onSetKeeper != null) 48.dp else 6.dp)) }
        } else {
            null
        },
        aspect = aspect,
        large = large,
        onAspect = onAspect,
        onToggle = toggle,
        toggleEnabled = enabled,
        toggleLabel = stringResource(R.string.tile_select, item.displayName),
        modifier = modifier
            .tileBounds(bounds, item.id)
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(
                onClickLabel = stringResource(R.string.tile_open),
                onLongClickLabel = stringResource(R.string.browse_select_item),
                onLongClick = { if (enabled) onToggle() },
                onClick = onOpen,
            ),
        topEnd = if (onSetKeeper != null) {
            {
                // 48dp touch target (the visible badge stays small).
                IconButton(onClick = onSetKeeper, modifier = Modifier.align(Alignment.TopEnd).size(48.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_bookmark),
                        contentDescription = stringResource(R.string.smart_set_keeper),
                        tint = if (isKeeper) MaterialTheme.colorScheme.primary else Color.White,
                        modifier = Modifier
                            .size(26.dp)
                            .background(Color.Black.copy(alpha = if (isKeeper) 0.6f else 0.3f), CircleShape)
                            .padding(3.dp),
                    )
                }
            }
        } else if (onPreview != null) {
            {
                IconButton(onClick = onPreview, modifier = Modifier.align(Alignment.TopEnd).size(48.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_play),
                        contentDescription = stringResource(R.string.smart_motion_preview),
                        tint = Color.White,
                        modifier = Modifier
                            .size(26.dp)
                            .background(Color.Black.copy(alpha = 0.4f), CircleShape)
                            .padding(3.dp),
                    )
                }
            }
        } else {
            null
        },
    )
}

/** Bottom bar of every media result view: selection summary, stage/keep, open in Browse, swipe these. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartActionBar(
    selectedCount: Int,
    selectedBytes: Long,
    busy: Boolean,
    onStage: () -> Unit,
    onKeep: () -> Unit,
    onBrowse: () -> Unit,
    onSwipe: () -> Unit,
    onMove: (() -> Unit)? = null,
) {
    BottomActionBar {
        Text(
            stringResource(R.string.smart_selected_summary, formatItemCount(selectedCount), formatSize(selectedBytes)),
            style = MaterialTheme.typography.titleSmall,
        )
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            OutlinedButton(onClick = onKeep, enabled = !busy && selectedCount > 0) {
                Text(stringResource(R.string.smart_keep_selected))
            }
            TextButton(onClick = onBrowse, enabled = !busy) { Text(stringResource(R.string.smart_open_browse)) }
            TextButton(onClick = onSwipe, enabled = !busy) { Text(stringResource(R.string.smart_swipe_these)) }
            if (onMove != null) {
                OutlinedButton(onClick = onMove, enabled = !busy && selectedCount > 0) { Text(stringResource(R.string.browse_action_move)) }
            }
        }
        DestructiveButton(
            text = stringResource(R.string.smart_stage_selected),
            onClick = onStage,
            enabled = !busy && selectedCount > 0,
        )
    }
}
