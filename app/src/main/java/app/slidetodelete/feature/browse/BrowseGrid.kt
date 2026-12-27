package app.slidetodelete.feature.browse

import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import app.slidetodelete.R
import app.slidetodelete.ui.components.ProtectedBadge
import app.slidetodelete.data.browse.Selection
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.feature.swipe.formatMonth
import app.slidetodelete.ui.components.SelectableMediaTile
import app.slidetodelete.ui.components.SelectionMark
import app.slidetodelete.ui.components.TileBadge
import app.slidetodelete.ui.components.TileBounds
import app.slidetodelete.ui.components.tileBounds
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.SwipeDeleteColor
import app.slidetodelete.ui.theme.SwipeKeepColor
import app.slidetodelete.util.DurationFormat
import coil3.compose.AsyncImage
import app.slidetodelete.ui.components.MediaThumbnail
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.text.DateFormat
import java.util.Date

/**
 * The paged grid (or, with [columns] 0, a one-column list). Long-press starts selecting and dragging extends
 * the selection over every cell between the pressed one and the finger, auto-scrolling near the edges; the
 * range is applied to the selection as it was when the drag began, so dragging back un-does it. Taps open the
 * viewer, or toggle while a selection is active. A two-finger pinch steps through the layouts ([onColumns]).
 */
@Composable
fun BrowseGrid(
    items: LazyPagingItems<BrowseEntry>,
    state: LazyGridState,
    columns: Int,
    selection: Selection,
    grouped: Boolean,
    onOpen: (MediaItem) -> Unit,
    onSelectionChange: (Selection) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    onColumns: (Int) -> Unit = {},
    bounds: TileBounds? = null,
) {
    val selecting = selection.active
    val currentSelection by rememberUpdatedState(selection)
    val changeSelection by rememberUpdatedState(onSelectionChange)
    val haptics = LocalHapticFeedback.current
    val edge = with(LocalDensity.current) { AUTO_SCROLL_EDGE.toPx() }
    val autoScroll = remember { mutableFloatStateOf(0f) }
    val longPress = remember { LongPressGuard() }

    LaunchedEffect(autoScroll.floatValue) {
        val speed = autoScroll.floatValue
        if (speed != 0f) {
            while (isActive) {
                state.scrollBy(speed)
                delay(AUTO_SCROLL_FRAME_MILLIS)
            }
        }
    }

    fun rowsBetween(a: Int, b: Int): Map<Long, Long> {
        val last = items.itemCount - 1
        val range = minOf(a, b).coerceIn(0, last)..maxOf(a, b).coerceIn(0, last)
        return range.mapNotNull { (items.peek(it) as? BrowseEntry.Item)?.item }.associate { it.id to it.sizeBytes }
    }

    val dragModifier = Modifier.pointerInput(items, state) {
        var anchor: Int? = null
        var start: Selection = Selection.None
        var target = true
        detectDragGesturesAfterLongPress(
            onDragStart = start@{ offset ->
                val index = state.itemIndexAt(offset) ?: return@start
                val entry = items.peek(index) as? BrowseEntry.Item ?: return@start
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                longPress.active = true
                anchor = index
                start = currentSelection
                target = !start.isSelected(entry.item.id)
                changeSelection(start.with(mapOf(entry.item.id to entry.item.sizeBytes), target))
            },
            onDrag = drag@{ change, _ ->
                val a = anchor ?: return@drag
                val y = change.position.y
                val height = size.height
                autoScroll.floatValue = when {
                    y < edge -> -(edge - y).coerceAtMost(edge) / 2f
                    y > height - edge -> (y - (height - edge)).coerceAtMost(edge) / 2f
                    else -> 0f
                }
                val index = state.itemIndexAt(change.position) ?: return@drag
                changeSelection(start.with(rowsBetween(a, index), target))
            },
            onDragEnd = {
                anchor = null
                autoScroll.floatValue = 0f
                longPress.finish()
            },
            onDragCancel = {
                anchor = null
                autoScroll.floatValue = 0f
                longPress.finish()
            },
        )
    }

    val currentColumns by rememberUpdatedState(columns)
    val changeColumns by rememberUpdatedState(onColumns)
    val pinchModifier = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var pinching = false
            var zoom = 1f
            do {
                // Initial pass: a pinch is consumed before the grid scrolls or a cell sees a tap. One finger is left alone,
                // and so is a second one that lands while a selection is being dragged.
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (!longPress.active && event.changes.count { it.pressed } > 1) pinching = true
                if (pinching) {
                    zoom *= event.calculateZoom()
                    if (zoom > PINCH_STEP || zoom < 1f / PINCH_STEP) {
                        val next = pinchedLayout(currentColumns, zoomIn = zoom > 1f)
                        zoom = 1f
                        if (next != currentColumns) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            changeColumns(next)
                        }
                    }
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
        }
    }

    val currentGroup by remember(items, grouped) {
        derivedStateOf {
            if (!grouped || state.firstVisibleItemIndex >= items.itemCount) return@derivedStateOf null
            if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) return@derivedStateOf null
            when (val e = items.peek(state.firstVisibleItemIndex)) {
                is BrowseEntry.Item -> e.group
                is BrowseEntry.Header -> e.group
                null -> null
            }
        }
    }

    Box(modifier.then(pinchModifier)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (columns <= 0) 1 else columns),
            state = state,
            // No top or side padding: drag hit-testing compares touch positions with item offsets directly.
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxSize().then(dragModifier),
        ) {
            items(
                count = items.itemCount,
                key = items.itemKey { entry ->
                    when (entry) {
                        is BrowseEntry.Item -> entry.item.id
                        is BrowseEntry.Header -> "header:${entry.group}"
                    }
                },
                span = { index ->
                    if (columns > 0 && index < items.itemCount && items.peek(index) is BrowseEntry.Header) {
                        GridItemSpan(maxLineSpan)
                    } else {
                        GridItemSpan(1)
                    }
                },
                contentType = items.itemContentType { if (it is BrowseEntry.Header) HEADER else if (columns > 0) CELL else ROW },
            ) { index ->
                when (val entry = items[index]) {
                    is BrowseEntry.Header -> GroupHeader(entry.group, Modifier.fillMaxWidth())
                    is BrowseEntry.Item -> {
                        val selected = selecting && selection.isSelected(entry.item.id)
                        val onClick = onClick@{
                            // The release that ends a long press also reaches the cell's clickable.
                            if (longPress.swallowsClick()) return@onClick
                            if (selecting) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onSelectionChange(selection.toggle(entry.item.id, entry.item.sizeBytes))
                            } else {
                                onOpen(entry.item)
                            }
                        }
                        val toggleLabel = stringResource(R.string.browse_select_item)
                        val cellModifier = Modifier
                            .tileBounds(bounds, entry.item.id)
                            .clickable(onClick = onClick)
                            .semantics {
                                onLongClick(label = toggleLabel) {
                                    onSelectionChange(selection.toggle(entry.item.id, entry.item.sizeBytes))
                                    true
                                }
                            }
                        if (columns > 0) {
                            GridCell(entry, selecting, selected, showBadges = columns <= 4, modifier = cellModifier)
                        } else {
                            ListRow(entry, selecting, selected, modifier = cellModifier)
                        }
                    }
                    // Placeholder while the page loads.
                    null -> Box(
                        Modifier
                            .then(if (columns > 0) Modifier.aspectRatio(1f) else Modifier.fillMaxWidth().padding(vertical = 36.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                }
            }
        }
        currentGroup?.let { group ->
            // Pinned copy of the header of the group at the top of the viewport.
            GroupHeader(group, Modifier.fillMaxWidth().align(Alignment.TopStart), pinned = true)
        }
    }
}

/**
 * A long press (handled by the grid) ends with a release that the pressed cell's `clickable` also sees, after
 * the grid's own handler has run. Without this guard that click would immediately undo the selection the long
 * press just made (or open the viewer).
 */
private class LongPressGuard {
    var active = false
    private var endedAt = 0L

    fun finish() {
        active = false
        endedAt = SystemClock.uptimeMillis()
    }

    fun swallowsClick(): Boolean = active || SystemClock.uptimeMillis() - endedAt < CLICK_AFTER_LONG_PRESS_MILLIS

    private companion object {
        const val CLICK_AFTER_LONG_PRESS_MILLIS = 250L
    }
}

/** Index of the item under [position] (grid coordinates), or null over a gap. */
private fun LazyGridState.itemIndexAt(position: Offset): Int? {
    val x = position.x.toInt()
    val y = position.y.toInt()
    return layoutInfo.visibleItemsInfo.firstOrNull { info ->
        x in info.offset.x until info.offset.x + info.size.width && y in info.offset.y until info.offset.y + info.size.height
    }?.index
}

@Composable
@ReadOnlyComposable
fun groupLabel(group: GroupKey): String = when (group) {
    is GroupKey.Month -> formatMonth(group.month)
    is GroupKey.Folder -> group.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.home_folder_unknown)
}

@Composable
private fun GroupHeader(group: GroupKey, modifier: Modifier = Modifier, pinned: Boolean = false) {
    Surface(modifier, color = if (pinned) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surface) {
        Text(
            groupLabel(group),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .semantics { heading() },
        )
    }
}

/**
 * A grid cell: the shared [SelectableMediaTile] with square corners (dense grid). Size and duration are shown
 * only when cells are big enough ([showBadges]); videos always get the play mark.
 */
@Composable
private fun GridCell(entry: BrowseEntry.Item, selecting: Boolean, selected: Boolean, showBadges: Boolean, modifier: Modifier = Modifier) {
    val item = entry.item
    val caption = if (showBadges) {
        val duration = item.durationMillis?.takeIf { item.type == MediaType.VIDEO }?.let(DurationFormat::format)
        listOfNotNull(duration, formatSize(item.sizeBytes)).joinToString(" · ")
    } else {
        null
    }
    SelectableMediaTile(
        thumbnailUri = item.uri,
        contentDescription = item.displayName,
        selected = selected,
        showMark = selecting,
        cornerRadius = 0.dp,
        caption = caption,
        isVideo = item.type == MediaType.VIDEO,
        topEnd = if (entry.isKept || entry.isStaged || entry.isProtected) {
            { DecisionBadges(entry, Modifier.align(Alignment.TopEnd).padding(4.dp)) }
        } else {
            null
        },
        modifier = modifier,
    )
}

@Composable
private fun ListRow(entry: BrowseEntry.Item, selecting: Boolean, selected: Boolean, modifier: Modifier = Modifier) {
    val item = entry.item
    val date = remember(item.effectiveDateMillis) {
        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(item.effectiveDateMillis))
    }
    Row(
        modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) {
            SelectionMark(selected, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
        }
        Box(Modifier.size(56.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
            AsyncImage(model = MediaThumbnail(item.uri), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (item.type == MediaType.VIDEO) {
                Icon(
                    painterResource(R.drawable.ic_play),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.align(Alignment.Center).size(20.dp).background(Color.Black.copy(alpha = 0.4f), CircleShape),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val details = listOfNotNull(
                formatSize(item.sizeBytes),
                item.durationMillis?.takeIf { item.type == MediaType.VIDEO }?.let(DurationFormat::format),
                date,
            ).joinToString(" · ")
            Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(
                item.bucketName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.home_folder_unknown),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DecisionBadges(entry, Modifier.padding(start = 8.dp))
    }
}

/** Small marks for protected items (shield), items already kept (green check) or staged for deletion (red bin). */
@Composable
private fun DecisionBadges(entry: BrowseEntry.Item, modifier: Modifier = Modifier) {
    if (!entry.isKept && !entry.isStaged && !entry.isProtected) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (entry.isProtected) ProtectedBadge()
        if (entry.isStaged) TileBadge(R.drawable.ic_delete, stringResource(R.string.browse_badge_staged), SwipeDeleteColor)
        if (entry.isKept) TileBadge(R.drawable.ic_check, stringResource(R.string.browse_badge_kept), SwipeKeepColor)
    }
}

private val AUTO_SCROLL_EDGE = 64.dp
private const val AUTO_SCROLL_FRAME_MILLIS = 16L

/** How far fingers spread or close (as a factor) per layout step. */
private const val PINCH_STEP = 1.35f
private const val HEADER = 0
private const val CELL = 1
private const val ROW = 2
