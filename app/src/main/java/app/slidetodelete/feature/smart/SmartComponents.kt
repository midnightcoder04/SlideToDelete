package app.slidetodelete.feature.smart

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import coil3.compose.AsyncImage
import app.slidetodelete.ui.components.MediaThumbnail

/**
 * A square media thumbnail with a selection mark. Selected means "will be staged". [badge] is a short label
 * such as "Best" or "Keep"; [onSetKeeper] adds a bookmark button (duplicate groups).
 */
@Composable
fun MediaTile(
    item: MediaItem,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    caption: String? = null,
    enabled: Boolean = true,
    onSetKeeper: (() -> Unit)? = null,
    isKeeper: Boolean = false,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(enabled = enabled, onClick = onClick)
            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.error, shape) else Modifier),
    ) {
        AsyncImage(
            model = MediaThumbnail(item.uri),
            contentDescription = item.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().alpha(if (selected || !enabled) 1f else 0.92f),
        )
        Icon(
            painterResource(if (selected) R.drawable.ic_check_circle else R.drawable.ic_circle_outline),
            contentDescription = stringResource(if (selected) R.string.smart_compare_delete else R.string.smart_compare_keep),
            tint = if (selected) MaterialTheme.colorScheme.error else Color.White,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(24.dp)
                .background(Color.Black.copy(alpha = 0.3f), CircleShape),
        )
        if (onSetKeeper != null) {
            // 48dp touch target (the visible badge stays small).
            IconButton(onClick = onSetKeeper, modifier = Modifier.align(Alignment.TopStart).size(48.dp)) {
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
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            if (badge != null) {
                Text(badge, color = MaterialTheme.colorScheme.primaryContainer, style = MaterialTheme.typography.labelSmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.type == MediaType.VIDEO) {
                    Icon(painterResource(R.drawable.ic_play), contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                }
                Text(caption ?: formatSize(item.sizeBytes), color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

/** Bottom bar of every media result view: selection summary, stage/keep, open in Browse, swipe these. */
@Composable
fun SmartActionBar(
    selectedCount: Int,
    selectedBytes: Long,
    busy: Boolean,
    onStage: () -> Unit,
    onKeep: () -> Unit,
    onBrowse: () -> Unit,
    onSwipe: () -> Unit,
) {
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                stringResource(R.string.smart_selected_summary, formatItemCount(selectedCount), formatSize(selectedBytes)),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onKeep, enabled = !busy && selectedCount > 0, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.smart_keep_selected))
                }
                Button(onClick = onStage, enabled = !busy && selectedCount > 0, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.smart_stage_selected))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onBrowse, enabled = !busy, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.smart_open_browse)) }
                TextButton(onClick = onSwipe, enabled = !busy, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.smart_swipe_these)) }
            }
        }
    }
}
