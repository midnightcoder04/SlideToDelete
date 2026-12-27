package app.slidetodelete.feature.smart

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.data.smart.CleanupGroup
import app.slidetodelete.data.smart.GroupQueue
import app.slidetodelete.data.smart.GroupStep
import app.slidetodelete.data.smart.SmartItem
import app.slidetodelete.ui.components.BottomActionBar
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.EmptyState
import app.slidetodelete.ui.components.TileBounds
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing
import java.text.NumberFormat

/** One group of duplicates or similar photos at a time, with large photos; the next one slides in after a decision. */
@Composable
fun GroupReview(
    queue: GroupQueue,
    bounds: TileBounds,
    padding: PaddingValues,
    onOpen: (CleanupGroup, SmartItem) -> Unit,
    onToggle: (CleanupGroup, SmartItem) -> Unit,
    onUndo: () -> Unit,
    onSkippedAgain: () -> Unit,
    onReview: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(padding)) {
        GroupHeader(queue, onUndo)
        AnimatedContent(
            targetState = queue.steps.size to queue.current,
            contentKey = { it.second?.key },
            transitionSpec = {
                // Forward to the next group, backward for Undo.
                val way = if (targetState.first >= initialState.first) 1 else -1
                (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = 380f)) { it * way } + fadeIn(tween(160))) togetherWith
                    (slideOutHorizontally(tween(200)) { -it / 3 * way } + fadeOut(tween(160)))
            },
            modifier = Modifier.weight(1f),
            label = "group",
        ) { (_, group) ->
            if (group == null) {
                GroupsDone(queue, onSkippedAgain, onReview)
            } else {
                GroupPhotos(group, queue.marksOf(group), bounds, onOpen = { onOpen(group, it) }, onToggle = { onToggle(group, it) })
            }
        }
    }
}

@Composable
private fun GroupHeader(queue: GroupQueue, onUndo: () -> Unit) {
    val nf = NumberFormat.getIntegerInstance()
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (queue.current != null) {
                    Text(
                        stringResource(R.string.group_position, nf.format(queue.position), nf.format(queue.total)),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                queue.steps.lastOrNull()?.let { step ->
                    Text(
                        stepText(step),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            if (queue.steps.isNotEmpty()) {
                TextButton(onClick = onUndo) {
                    Icon(painterResource(R.drawable.ic_undo), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.s))
                    Text(stringResource(R.string.group_undo))
                }
            }
        }
        if (queue.total > 0) {
            LinearProgressIndicator(
                progress = { queue.steps.size.toFloat() / queue.total },
                modifier = Modifier.fillMaxWidth(),
                strokeCap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun stepText(step: GroupStep): String = when (step.kind) {
    GroupStep.Kind.DELETED -> pluralStringResource(R.plurals.group_last_deleted, step.ids.size, NumberFormat.getIntegerInstance().format(step.ids.size))
    GroupStep.Kind.KEPT -> stringResource(R.string.group_last_kept)
    GroupStep.Kind.SKIPPED -> stringResource(R.string.group_last_skipped)
}

@Composable
private fun GroupPhotos(
    group: CleanupGroup,
    marks: Set<Long>,
    bounds: TileBounds,
    onOpen: (SmartItem) -> Unit,
    onToggle: (SmartItem) -> Unit,
) {
    // The shape of the first photo as it is shown; the size in the index ignores that a phone photo is stored sideways.
    var landscape by remember(group.key) { mutableStateOf(false) }
    val window = LocalWindowInfo.current.containerSize
    LazyVerticalGrid(
        columns = GridCells.Fixed(groupColumns(group.items.size, landscape, wide = window.width > window.height)),
        contentPadding = PaddingValues(Spacing.m),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.CenterVertically),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(group.items, key = { it.id }) { member ->
            val marked = member.id in marks
            MediaTile(
                item = member.item,
                selected = marked,
                onOpen = { onOpen(member) },
                onToggle = { onToggle(member) },
                bounds = bounds,
                // Kept and protected ones say so below and never go on the list.
                enabled = !member.isSpared,
                badge = when {
                    member.isKept -> stringResource(R.string.smart_badge_kept)
                    marked -> null
                    else -> stringResource(R.string.smart_badge_keep)
                },
                isProtected = member.isProtected,
                caption = if (group.exact) member.item.relativePath ?: member.item.displayName else shotCaption(member),
                aspect = if (landscape) LANDSCAPE else PORTRAIT,
                large = group.items.size <= LARGE_PHOTOS,
                onAspect = if (member.id == group.items.first().id) ({ landscape = it > 1f }) else null,
            )
        }
    }
}

@Composable
private fun shotCaption(shot: SmartItem): String {
    val (width, height) = shot.item.width to shot.item.height
    val resolution = if (width != null && height != null && width > 0 && height > 0) stringResource(R.string.swipe_resolution, width, height) else null
    return listOfNotNull(formatSize(shot.item.sizeBytes), resolution).joinToString(" · ")
}

/** Few photos get as much room as the screen has. [wide] is a screen wider than it is high. */
internal fun groupColumns(count: Int, landscapePhotos: Boolean, wide: Boolean): Int = when {
    // The height is what is short here: narrow tiles, so a photo fits on the screen whole.
    wide -> if (landscapePhotos) 3 else 4
    landscapePhotos && count <= 3 -> 1
    count > 6 -> 3
    else -> 2
}

@Composable
private fun GroupsDone(queue: GroupQueue, onSkippedAgain: () -> Unit, onReview: () -> Unit) {
    val added = queue.steps.filter { it.kind == GroupStep.Kind.DELETED }
    val items = added.flatMap { step -> step.group.items.filter { it.id in step.ids } }
    EmptyState(
        title = stringResource(R.string.group_done_title),
        body = if (items.isEmpty()) {
            stringResource(R.string.group_done_nothing)
        } else {
            stringResource(R.string.group_done_body, formatItemCount(items.size), formatSize(items.sumOf { it.item.sizeBytes }))
        },
        icon = R.drawable.ic_check_circle,
        actionLabel = if (items.isEmpty()) null else stringResource(R.string.smart_go_review),
        onAction = onReview,
        secondaryLabel = if (queue.skipped == 0) null else pluralStringResource(R.plurals.group_show_skipped, queue.skipped, NumberFormat.getIntegerInstance().format(queue.skipped)),
        onSecondary = onSkippedAgain,
    )
}

/** The decisions about the group on screen. The main button says how many go and what they take up. */
@Composable
fun GroupActions(
    group: CleanupGroup,
    marks: Set<Long>,
    onDelete: () -> Unit,
    onKeepAll: () -> Unit,
    onSkip: () -> Unit,
    onCompare: () -> Unit,
) {
    val marked = group.items.filter { it.id in marks }
    val count = NumberFormat.getIntegerInstance().format(marked.size)
    val size = formatSize(marked.sumOf { it.item.sizeBytes })
    val label = when {
        marked.isEmpty() -> stringResource(R.string.group_delete_none)
        marked.size == group.items.size -> stringResource(R.string.group_delete_all, count, size)
        else -> pluralStringResource(R.plurals.group_delete_others, marked.size, count, size)
    }
    val window = LocalWindowInfo.current.containerSize
    val largeText = LocalDensity.current.fontScale > LARGE_TEXT
    val others = @Composable { room: Modifier ->
        OutlinedButton(onClick = onCompare, modifier = room) { Text(stringResource(R.string.smart_compare), maxLines = 1) }
        OutlinedButton(onClick = onKeepAll, modifier = room) { Text(stringResource(R.string.group_keep_all), maxLines = 1) }
        OutlinedButton(onClick = onSkip, modifier = room) { Text(stringResource(R.string.group_skip), maxLines = 1) }
    }
    BottomActionBar {
        if (window.width > window.height && !largeText) {
            // One line, so the photos keep the little height there is.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                DestructiveButton(label, onClick = onDelete, enabled = marked.isNotEmpty(), modifier = Modifier.weight(1f))
                others(Modifier)
            }
            return@BottomActionBar
        }
        DestructiveButton(label, onClick = onDelete, enabled = marked.isNotEmpty())
        // Equal widths; with large text each as wide as its word, on a second line if need be.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.CenterHorizontally)) {
            others(if (largeText) Modifier else Modifier.weight(1f))
        }
        Text(
            stringResource(R.string.group_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Above this font scale three buttons no longer fit side by side. */
private const val LARGE_TEXT = 1.3f
private const val PORTRAIT = 3f / 4f
private const val LANDSCAPE = 4f / 3f

/** Up to this many photos are loaded at full tile size; larger groups show thumbnails, which their smaller tiles suit. */
private const val LARGE_PHOTOS = 6
