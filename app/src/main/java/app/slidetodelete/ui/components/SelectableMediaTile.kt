package app.slidetodelete.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.SwipeKeepColor
import app.slidetodelete.ui.theme.appColors
import coil3.compose.AsyncImage

/** What selecting a tile means: [NEUTRAL] (pick for an action) or [DESTRUCTIVE] (this item will be removed). */
enum class SelectionTone { NEUTRAL, DESTRUCTIVE }

/**
 * The one media tile of the app (Browse grid, Review, smart cleanup results).
 *
 * Selection style, the same everywhere: the photo shrinks into a rounded inset over a tinted container and a
 * filled check mark appears at the top start. [tone] picks the accent (primary, or the destructive colour where
 * selected means "will be deleted"). The animation is one float per tile read only in the draw and layer phases,
 * so selecting does not recompose the cell and scrolling cost is unchanged.
 *
 * [showMark] shows the empty circle on unselected tiles (selection mode). [dimUnselected] fades unselected tiles
 * (Review: unselected means "keep"). [cornerRadius] is the tile's resting corner (0 for the dense Browse grid).
 * The caller adds `clickable` and accessibility actions through [modifier].
 *
 * With [onToggle] the mark is a control of its own with a 48 dp touch area: tapping it selects, while tapping the photo
 * does what the caller's `clickable` says (open it). [toggleLabel] is what TalkBack calls it. [aspect] is width by height;
 * [large] loads the photo itself over its thumbnail, for tiles bigger than a thumbnail is sharp.
 */
@Composable
fun SelectableMediaTile(
    thumbnailUri: String,
    contentDescription: String?,
    selected: Boolean,
    modifier: Modifier = Modifier,
    showMark: Boolean = true,
    tone: SelectionTone = SelectionTone.NEUTRAL,
    dimUnselected: Boolean = false,
    cornerRadius: Dp = 12.dp,
    topEnd: (@Composable BoxScope.() -> Unit)? = null,
    caption: String? = null,
    label: String? = null,
    isVideo: Boolean = false,
    extra: (@Composable BoxScope.() -> Unit)? = null,
    onToggle: (() -> Unit)? = null,
    toggleEnabled: Boolean = true,
    toggleLabel: String? = null,
    aspect: Float = 1f,
    large: Boolean = false,
    onAspect: ((Float) -> Unit)? = null,
) {
    val accent = if (tone == SelectionTone.DESTRUCTIVE) MaterialTheme.appColors.destructive else MaterialTheme.colorScheme.primary
    val container = if (tone == SelectionTone.DESTRUCTIVE) {
        MaterialTheme.appColors.destructiveContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val placeholder = MaterialTheme.colorScheme.surfaceContainerHighest
    val progress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium),
        label = "select",
    )
    val baseCorner = cornerRadius
    Box(
        modifier
            .aspectRatio(aspect)
            .semantics { this.selected = selected }
            .drawBehind {
                // Tinted container behind the inset photo; drawn only while (partly) selected.
                if (progress > 0f) drawRect(container.copy(alpha = progress))
            },
    ) {
        // Photo and caption shrink together into the rounded inset.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress
                    // A large photo is there to be looked at: a thin frame, so it keeps nearly all of its size.
                    val s = 1f - (if (large) LARGE_INSET_SCALE else INSET_SCALE) * p
                    scaleX = s
                    scaleY = s
                    val corner = baseCorner.toPx() + (SELECTED_CORNER.toPx() - baseCorner.toPx()).coerceAtLeast(0f) * p
                    // No clipping at rest in the square Browse grid: the cheapest layer while scrolling.
                    if (corner > 0f) {
                        shape = RoundedCornerShape(corner)
                        clip = true
                    } else {
                        clip = false
                    }
                    alpha = if (dimUnselected) DIM_ALPHA + (1f - DIM_ALPHA) * p else 1f
                }
                .background(placeholder),
        ) {
            AsyncImage(
                model = MediaThumbnail(thumbnailUri),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onSuccess = onAspect?.let { report ->
                    { result ->
                        val size = result.painter.intrinsicSize
                        if (size.isSpecified && size.height > 0f) report(size.width / size.height)
                    }
                },
            )
            if (large) {
                AsyncImage(model = thumbnailUri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (caption != null || label != null || isVideo) {
                TileCaption(caption, label, isVideo, large, Modifier.align(Alignment.BottomStart))
            }
        }
        if (onToggle != null) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .size(48.dp)
                    .clip(CircleShape)
                    .toggleable(value = selected, enabled = toggleEnabled, role = Role.Checkbox) { onToggle() }
                    .semantics { if (toggleLabel != null) this.contentDescription = toggleLabel },
            ) {
                // The same spot as the plain mark, inside the larger touch area.
                if (showMark || selected) SelectionMark(selected, accent, Modifier.padding(Spacing.xs).size(28.dp), described = false)
            }
        } else if (showMark || selected) {
            SelectionMark(selected, accent, Modifier.align(Alignment.TopStart).padding(Spacing.xs))
        }
        topEnd?.invoke(this)
        extra?.invoke(this)
    }
}

/** Bottom caption over a soft gradient: optional accent [label] ("Best"), play mark, size or duration. */
@Composable
private fun TileCaption(caption: String?, label: String?, isVideo: Boolean, large: Boolean, modifier: Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
            .padding(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isVideo) {
            Icon(painterResource(R.drawable.ic_play), contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(2.dp))
        }
        if (label != null) {
            Text(
                label,
                color = Color.White,
                style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .background(SwipeKeepColor, CircleShape)
                    .padding(horizontal = if (large) 10.dp else 6.dp, vertical = if (large) 2.dp else 0.dp),
            )
            Spacer(Modifier.width(4.dp))
        }
        if (caption != null) {
            Text(
                caption,
                color = Color.White,
                style = if (large) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

/** Filled check (selected) or hollow ring (selectable). */
@Composable
fun SelectionMark(selected: Boolean, accent: Color, modifier: Modifier = Modifier, described: Boolean = true) {
    val tick = when (accent) {
        MaterialTheme.appColors.destructive -> MaterialTheme.appColors.onDestructive
        MaterialTheme.colorScheme.primary -> MaterialTheme.colorScheme.onPrimary
        else -> Color.White
    }
    Icon(
        painterResource(if (selected) R.drawable.ic_check_circle else R.drawable.ic_circle_outline),
        contentDescription = if (described) stringResource(if (selected) R.string.browse_cell_selected else R.string.browse_cell_unselected) else null,
        tint = if (selected) accent else Color.White,
        modifier = modifier
            .size(24.dp)
            // The tick is a hole in the icon: what is behind it has to stand out from the accent, which is light in dark themes.
            .background(if (selected) tick else Color.Black.copy(alpha = 0.28f), CircleShape),
    )
}

/** A small round badge for overlays on photos (kept, staged, keeper). */
@Composable
fun TileBadge(icon: Int, label: String, color: Color, modifier: Modifier = Modifier, shape: Shape = CircleShape) {
    Icon(
        painterResource(icon),
        contentDescription = label,
        tint = Color.White,
        modifier = modifier
            .size(20.dp)
            .background(color, shape)
            .padding(3.dp),
    )
}

private const val INSET_SCALE = 0.14f
private const val LARGE_INSET_SCALE = 0.05f
private const val DIM_ALPHA = 0.45f
private val SELECTED_CORNER = 16.dp

/** The shield on protected items (favourites while "Protect favourites" is on, and items in protected albums). */
@Composable
fun ProtectedBadge(modifier: Modifier = Modifier) {
    TileBadge(R.drawable.ic_shield, stringResource(R.string.protected_badge), MaterialTheme.colorScheme.tertiary, modifier)
}
