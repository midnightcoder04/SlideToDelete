package app.slidetodelete.feature.swipe

import app.slidetodelete.ui.components.TileBounds
import app.slidetodelete.ui.components.tileBounds
import app.slidetodelete.ui.components.TopBarAction
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import app.slidetodelete.feature.audio.audioTitle
import app.slidetodelete.feature.audio.audioKindIcon
import app.slidetodelete.ui.components.ThumbnailRow
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.delete.RemovalMode
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.BottomActionBar
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.EmptyState
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.MessageSnackbarEffect
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.SelectableMediaTile
import app.slidetodelete.ui.components.SelectionTone
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.delete.MediaRequestEffect
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors
import java.text.NumberFormat

@Composable
fun ReviewRoute(
    onBack: () -> Unit,
    onOpenTrash: () -> Unit,
    onMove: (Int) -> Unit = {},
    viewModel: ReviewViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val move by rememberUpdatedState(onMove)
    LaunchedEffect(viewModel) { viewModel.moveEvents.collect { move(it) } }
    MediaRequestEffect(state.request, viewModel::onRequestLaunched, viewModel::onRequestResult)
    val pending by viewModel.pendingActions.collectAsStateWithLifecycle()
    val applying by viewModel.applying.collectAsStateWithLifecycle()
    val applyRequest by viewModel.applyRequest.collectAsStateWithLifecycle()
    val applied by viewModel.applied.collectAsStateWithLifecycle()
    MediaRequestEffect(applyRequest, viewModel::onApplyLaunched, viewModel::onApplyResult)
    applied?.let { summary ->
        if (summary.isEmpty) {
            LaunchedEffect(summary) { viewModel.onAppliedShown() }
        } else {
            AlertDialog(
                onDismissRequest = viewModel::onAppliedShown,
                text = { Text(applySummaryText(summary)) },
                confirmButton = { TextButton(onClick = viewModel::onAppliedShown) { Text(stringResource(R.string.action_close)) } },
            )
        }
    }
    ReviewScreen(
        state = state,
        onBack = onBack,
        onOpenTrash = onOpenTrash,
        onToggle = viewModel::toggle,
        onToggleFile = viewModel::toggleFile,
        onSelectAll = viewModel::selectAll,
        onSelectNone = viewModel::selectNone,
        onCommit = viewModel::onCommitClick,
        onDeletePermanently = viewModel::onDeletePermanentlyClick,
        onMoveInstead = viewModel::moveInstead,
        onConfirm = viewModel::onConfirm,
        onDismissConfirm = viewModel::onDismissConfirm,
        onMessageShown = viewModel::onMessageShown,
        onRestore = viewModel::restoreJustTrashed,
        onSort = viewModel::setSort,
        pendingCard = if (pending.isEmpty) {
            null
        } else {
            { modifier -> PendingActionsCard(pending, applying, viewModel::applyPending, modifier) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    state: ReviewUiState,
    onBack: () -> Unit,
    onOpenTrash: () -> Unit,
    onToggle: (ReviewItem) -> Unit,
    onToggleFile: (ReviewFile) -> Unit,
    onSelectAll: () -> Unit,
    onSelectNone: () -> Unit,
    onCommit: () -> Unit,
    onConfirm: () -> Unit,
    onDeletePermanently: () -> Unit = {},
    onMoveInstead: () -> Unit = {},
    onDismissConfirm: () -> Unit,
    onMessageShown: () -> Unit,
    onRestore: () -> Unit = {},
    onSort: (ReviewSort) -> Unit = {},
    pendingCard: (@Composable (Modifier) -> Unit)? = null,
) {
    val snackbar = remember { SnackbarHostState() }
    val messageText = state.message?.let { reviewMessageText(it) }
    MessageSnackbarEffect(messageText, snackbar, onMessageShown)
    val haptics = LocalHapticFeedback.current
    val bounds = remember { TileBounds() }
    // The photo or video shown large.
    var viewing by remember { mutableStateOf<Long?>(null) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = AppInsets.content,
        topBar = {
            AppTopBar(
                title = stringResource(R.string.review_title),
                onBack = onBack,
                actions = {
                    if (!state.isEmpty && state.completed == null) {
                        ReviewMenu(state, onSort, onKeepAll = onSelectNone, onDeleteAll = onSelectAll, onMoveInstead = onMoveInstead)
                    }
                },
            )
        },
        bottomBar = {
            AnimatedVisibility(
                visible = !state.isEmpty && state.completed == null && !state.loading,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                CommitBar(state, onCommit = {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    onCommit()
                }, onDeletePermanently = onDeletePermanently, onPutBack = onSelectAll, onDone = onBack)
            }
        },
    ) { padding ->
        val completed = state.completed
        val phase = when {
            completed != null -> ReviewPhase.DONE
            state.loading -> ReviewPhase.LOADING
            state.isEmpty -> ReviewPhase.EMPTY
            else -> ReviewPhase.CONTENT
        }
        AnimatedContent(
            targetState = phase,
            transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(120)) },
            label = "review",
        ) { p ->
            when (p) {
                ReviewPhase.DONE -> completed?.let {
                    CommitDone(it, state.restoring, onDone = onBack, onRestore = onRestore, onOpenTrash = onOpenTrash, modifier = Modifier.fillMaxSize().padding(padding))
                }
                ReviewPhase.LOADING -> LoadingState(Modifier.padding(padding))
                ReviewPhase.EMPTY -> Column(Modifier.fillMaxSize().padding(padding)) {
                    pendingCard?.invoke(Modifier.padding(horizontal = Spacing.m, vertical = Spacing.s))
                    EmptyState(
                        title = stringResource(R.string.review_empty_title),
                        body = stringResource(R.string.review_empty),
                        icon = R.drawable.ic_check_circle,
                        actionLabel = stringResource(R.string.action_back),
                        onAction = onBack,
                        modifier = Modifier.weight(1f),
                    )
                }
                ReviewPhase.CONTENT -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    contentPadding = listPadding(padding, horizontal = Spacing.m, bottom = Spacing.l),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (pendingCard != null) {
                        item(key = "pending", span = { GridItemSpan(maxLineSpan) }) { pendingCard(Modifier.padding(bottom = Spacing.s)) }
                    }
                    item(key = "hint", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            stringResource(R.string.review_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Spacing.xs, vertical = Spacing.xs),
                        )
                    }
                    // Audio has no picture to tile: it gets rows of its own under the photos and videos.
                    val (audioItems, visualItems) = state.items.partition { it.item.type == MediaType.AUDIO }
                    if ((state.files.isNotEmpty() || audioItems.isNotEmpty()) && visualItems.isNotEmpty()) {
                        item(key = "media-header", span = { GridItemSpan(maxLineSpan) }) {
                            SectionHeader(stringResource(R.string.review_media_header), Modifier.padding(horizontal = Spacing.xs))
                        }
                    }
                    items(visualItems, key = { it.item.id }) { item ->
                        val toggle = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onToggle(item)
                        }
                        SelectableMediaTile(
                            thumbnailUri = item.item.uri,
                            contentDescription = item.item.displayName,
                            selected = item.selected,
                            tone = SelectionTone.DESTRUCTIVE,
                            dimUnselected = true,
                            caption = formatSize(item.item.sizeBytes),
                            isVideo = item.item.type == MediaType.VIDEO,
                            extra = if (item.selected) null else { { KeptPill(Modifier.align(Alignment.Center)) } },
                            onToggle = toggle,
                            toggleEnabled = !state.busy,
                            toggleLabel = stringResource(R.string.review_mark_named, item.item.displayName),
                            modifier = Modifier
                                .animateItem()
                                .tileBounds(bounds, item.item.id)
                                .clip(MaterialTheme.shapes.small)
                                .combinedClickable(
                                    onClickLabel = stringResource(R.string.tile_open),
                                    onLongClickLabel = stringResource(R.string.browse_select_item),
                                    onLongClick = { if (!state.busy) toggle() },
                                    onClick = { viewing = item.item.id },
                                ),
                        )
                    }
                    if (audioItems.isNotEmpty()) {
                        item(key = "audio-header", span = { GridItemSpan(maxLineSpan) }) {
                            SectionHeader(stringResource(R.string.review_audio_header), Modifier.padding(horizontal = Spacing.xs))
                        }
                        items(audioItems, key = { it.item.id }, span = { GridItemSpan(maxLineSpan) }) { item ->
                            ReviewAudioRow(item.item, item.selected, enabled = !state.busy, onClick = { onToggle(item) }, Modifier.animateItem())
                        }
                    }
                    if (state.files.isNotEmpty()) {
                        item(key = "files-header", span = { GridItemSpan(maxLineSpan) }) {
                            SectionHeader(
                                stringResource(R.string.review_files_header),
                                supporting = stringResource(
                                    if (state.mode == RemovalMode.DELETE_PERMANENTLY) R.string.review_files_note_permanent else R.string.review_files_note,
                                ),
                                modifier = Modifier.padding(horizontal = Spacing.xs),
                            )
                        }
                        items(state.files, key = { "file:" + it.row.location }, span = { GridItemSpan(maxLineSpan) }) { file ->
                            ReviewFileRow(file, enabled = !state.busy, onClick = { onToggleFile(file) }, Modifier.animateItem())
                        }
                    }
                }
            }
        }
    }

    viewing?.let { startId ->
        val visual = remember(state.items) { state.items.filter { it.item.type != MediaType.AUDIO } }
        val byId = remember(visual) { visual.associateBy { it.item.id } }
        // Keep and delete are each other's opposite here, so both buttons switch the item like a tap on its tile.
        val toggle = { item: MediaItem -> byId[item.id]?.let(onToggle); Unit }
        FullScreenViewer(
            items = remember(visual) { visual.map { it.item } },
            startId = startId,
            onDismiss = { viewing = null },
            decisions = ViewerDecisions(
                markOf = { item -> (byId[item.id]?.selected == true).let { ViewerMark(onDeleteList = it, kept = !it) } },
                onDelete = toggle,
                onKeep = toggle,
            ),
            bounds = bounds,
        )
    }

    (state.phase as? CommitPhase.Confirming)?.let { ConfirmCommitDialog(it, onConfirm, onDismissConfirm) }
}

/** Says in words that an unticked photo stays; the dimmed tile alone does not. */
@Composable
private fun KeptPill(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.review_kept_badge),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onPrimary,
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = Spacing.s, vertical = Spacing.xs),
    )
}

private enum class ReviewPhase { LOADING, EMPTY, CONTENT, DONE }

/** Shown after a commit removed something, instead of the grid and an empty commit button. */
@Composable
private fun CommitDone(
    done: ReviewMessage.Done,
    restoring: Boolean,
    onDone: () -> Unit,
    onRestore: () -> Unit,
    onOpenTrash: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val toTrash = done.mode == RemovalMode.TRASH
    val body = reviewMessageText(done) + if (toTrash) "\n\n" + stringResource(R.string.review_done_restore_hint) else ""
    EmptyState(
        title = stringResource(R.string.review_done_title),
        body = body,
        icon = R.drawable.ic_check_circle,
        actionLabel = stringResource(R.string.action_done),
        onAction = onDone,
        secondaryLabel = if (toTrash) stringResource(if (restoring) R.string.review_restoring else R.string.review_restore_these) else null,
        onSecondary = onRestore,
        tertiaryLabel = if (toTrash) stringResource(R.string.review_open_trash) else null,
        onTertiary = onOpenTrash,
        modifier = modifier,
    )
}

/** A staged audio file: artwork or a note icon, title, size and the same selected-means-delete mark as files. */
@Composable
private fun ReviewAudioRow(item: MediaItem, selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.appColors.destructive
    Box(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) MaterialTheme.appColors.destructiveContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceContainerLow)
            .toggleable(value = selected, enabled = enabled, role = Role.Checkbox, onValueChange = { onClick() })
            .alpha(if (selected) 1f else 0.6f),
    ) {
        ThumbnailRow(
            title = item.audioTitle(),
            model = MediaThumbnail(item.uri),
            placeholderIcon = audioKindIcon(item.audioKind),
            placeholderUnderModel = true,
            subtitle = listOfNotNull(item.artist, formatSize(item.sizeBytes)).joinToString(" · "),
            trailingContent = {
                Icon(
                    painterResource(if (selected) R.drawable.ic_check_circle else R.drawable.ic_circle_outline),
                    contentDescription = stringResource(if (selected) R.string.review_cell_selected else R.string.review_cell_unselected),
                    tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            },
        )
    }
}

@Composable
private fun ReviewFileRow(file: ReviewFile, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.appColors.destructive
    Row(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (file.selected) MaterialTheme.appColors.destructiveContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (file.selected) 1f else 0.6f)
            .padding(horizontal = Spacing.m, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(file.row.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(formatSize(file.row.sizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            painterResource(if (file.selected) R.drawable.ic_check_circle else R.drawable.ic_circle_outline),
            contentDescription = stringResource(if (file.selected) R.string.review_cell_selected else R.string.review_cell_unselected),
            tint = if (file.selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun CommitBar(
    state: ReviewUiState,
    onCommit: () -> Unit,
    onDeletePermanently: () -> Unit,
    onPutBack: () -> Unit,
    onDone: () -> Unit,
) {
    BottomActionBar {
        val phase = state.phase
        if (phase is CommitPhase.Working) {
            LinearProgressIndicator(
                progress = { if (phase.total == 0) 0f else phase.done.toFloat() / phase.total },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(stringResource(R.string.review_working), style = MaterialTheme.typography.bodyMedium)
            return@BottomActionBar
        }
        if (state.selectedCount == 0) {
            // Everything was kept: offer a way out and a way back instead of disabled buttons.
            Text(stringResource(R.string.review_all_kept), style = MaterialTheme.typography.titleSmall)
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_done)) }
            OutlinedButton(onClick = onPutBack, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.review_put_back), textAlign = TextAlign.Center)
            }
            return@BottomActionBar
        }
        val permanent = state.mode == RemovalMode.DELETE_PERMANENTLY
        Text(
            stringResource(R.string.home_folder_details, formatItemCount(state.selectedCount), formatSize(state.selectedBytes)),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            stringResource(if (permanent) R.string.review_permanent_note else R.string.review_trash_note),
            style = MaterialTheme.typography.bodySmall,
            color = if (permanent) MaterialTheme.appColors.destructive else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val label = stringResource(
            if (permanent) R.string.review_commit_delete else R.string.review_commit_trash,
            formatSize(state.selectedBytes),
        )
        DestructiveButton(label, onClick = onCommit, modifier = Modifier.heightIn(min = 56.dp))
        if (!permanent) {
            TextButton(onClick = onDeletePermanently, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.review_skip_trash), color = MaterialTheme.appColors.destructive, textAlign = TextAlign.Center)
            }
        }
    }
}

/** The order of the list, and what else can be done with everything on it. */
@Composable
private fun ReviewMenu(
    state: ReviewUiState,
    onSort: (ReviewSort) -> Unit,
    onKeepAll: () -> Unit,
    onDeleteAll: () -> Unit,
    onMoveInstead: () -> Unit,
) {
    var sorting by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    Box {
        TopBarAction(R.drawable.ic_sort, stringResource(R.string.review_sort), onClick = { sorting = true })
        DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
            ReviewSort.entries.forEach { sort ->
                DropdownMenuItem(
                    text = { Text(stringResource(if (sort == ReviewSort.ADDED) R.string.review_sort_added else R.string.review_sort_size)) },
                    onClick = {
                        sorting = false
                        onSort(sort)
                    },
                    trailingIcon = if (sort == state.sort) ({ Icon(painterResource(R.drawable.ic_check), contentDescription = null) }) else null,
                    modifier = Modifier.semantics { selected = sort == state.sort },
                )
            }
        }
    }
    Box {
        TopBarAction(R.drawable.ic_more_vert, stringResource(R.string.action_more), onClick = { more = true }, enabled = !state.busy)
        DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
            val item = @Composable { label: Int, enabled: Boolean, action: () -> Unit ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    enabled = enabled,
                    onClick = {
                        more = false
                        action()
                    },
                )
            }
            item(R.string.group_keep_all, state.selectedCount > 0, onKeepAll)
            item(R.string.review_delete_all, !state.allSelected, onDeleteAll)
            item(R.string.review_move_instead, state.selectedCount > 0, onMoveInstead)
        }
    }
}

@Composable
private fun ConfirmCommitDialog(phase: CommitPhase.Confirming, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val permanent = phase.mode == RemovalMode.DELETE_PERMANENTLY
    val count = NumberFormat.getIntegerInstance().format(phase.count)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                pluralStringResource(
                    if (permanent) R.plurals.review_confirm_delete_title else R.plurals.review_confirm_trash_title,
                    phase.count,
                    count,
                ),
            )
        },
        text = {
            Text(
                stringResource(
                    when {
                        permanent -> R.string.review_confirm_delete_body
                        phase.fileCount == 0 -> R.string.review_confirm_trash_body
                        phase.mediaCount == 0 -> R.string.review_confirm_trash_body_files
                        else -> R.string.review_confirm_trash_body_mixed
                    },
                    formatSize(phase.bytes),
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(if (permanent) R.string.action_delete_permanently else R.string.action_move_to_trash),
                    color = if (permanent) MaterialTheme.appColors.destructive else Color.Unspecified,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun reviewMessageText(message: ReviewMessage): String {
    val files = when (message) {
        is ReviewMessage.Done -> message.files
        is ReviewMessage.Cancelled -> message.files
        ReviewMessage.Failed, is ReviewMessage.Restored -> null
    }
    val media = mediaMessageText(message)
    if (files == null) return media
    val nf = NumberFormat.getIntegerInstance()
    val parts = mutableListOf<String>()
    if (message !is ReviewMessage.Done || message.removedCount > 0 || message.vanishedCount > 0) parts += media
    if (files.doneCount > 0) {
        val permanent = (message as? ReviewMessage.Done)?.mode == RemovalMode.DELETE_PERMANENTLY
        parts += pluralStringResource(
            if (permanent) R.plurals.review_files_deleted else R.plurals.review_files_done,
            files.doneCount,
            nf.format(files.doneCount),
            formatSize(files.doneBytes),
        )
    }
    if (files.failed.isNotEmpty()) {
        parts += pluralStringResource(R.plurals.review_files_failed, files.failed.size, nf.format(files.failed.size))
    }
    return parts.ifEmpty { listOf(media) }.joinToString(" ")
}

@Composable
private fun mediaMessageText(message: ReviewMessage): String = when (message) {
    is ReviewMessage.Done -> {
        val count = NumberFormat.getIntegerInstance().format(message.removedCount)
        val base = if (message.removedCount == 0) {
            stringResource(R.string.review_done_nothing)
        } else {
            pluralStringResource(
                if (message.mode == RemovalMode.TRASH) R.plurals.review_done_trash else R.plurals.review_done_delete,
                message.removedCount,
                count,
                formatSize(message.removedBytes),
            )
        }
        if (message.vanishedCount > 0) {
            base + " " + pluralStringResource(
                R.plurals.review_vanished,
                message.vanishedCount,
                NumberFormat.getIntegerInstance().format(message.vanishedCount),
            )
        } else {
            base
        }
    }
    is ReviewMessage.Cancelled -> pluralStringResource(
        R.plurals.review_cancelled,
        message.stillStaged,
        NumberFormat.getIntegerInstance().format(message.stillStaged),
    )
    ReviewMessage.Failed -> stringResource(R.string.review_failed)
    is ReviewMessage.Restored -> {
        val nf = NumberFormat.getIntegerInstance()
        listOfNotNull(
            if (message.restored == 0) {
                stringResource(R.string.review_restored_none)
            } else {
                pluralStringResource(R.plurals.review_restored, message.restored, nf.format(message.restored))
            },
            if (message.stillInTrash > 0) {
                pluralStringResource(R.plurals.review_restore_left, message.stillInTrash, nf.format(message.stillInTrash))
            } else {
                null
            },
        ).joinToString(" ")
    }
}
