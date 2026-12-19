package app.slidetodelete.feature.trash

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.delete.TrashExpiry
import app.slidetodelete.ui.components.AnimatedSizeText
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.BottomActionBar
import app.slidetodelete.ui.components.ContentPhase
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.EmptyState
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.MessageSnackbarEffect
import app.slidetodelete.ui.components.PhaseContent
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.ThumbnailRow
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.delete.MediaRequestEffect
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors
import app.slidetodelete.ui.theme.numberLarge
import java.text.NumberFormat

@Composable
fun TrashRoute(
    onBack: () -> Unit,
    viewModel: TrashViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.load()
        onPauseOrDispose { }
    }
    MediaRequestEffect(state.request, viewModel::onRequestLaunched, viewModel::onRequestResult)
    TrashScreen(
        state = state,
        onBack = onBack,
        onToggle = viewModel::toggle,
        onToggleFile = viewModel::toggleFile,
        onFileMessageShown = viewModel::onFileMessageShown,
        onSelectAll = viewModel::selectAll,
        onSelectNone = viewModel::selectNone,
        onRestore = viewModel::restoreSelected,
        onDelete = viewModel::requestDeleteSelected,
        onEmpty = viewModel::requestEmptyTrash,
        onConfirm = viewModel::onConfirm,
        onDismissConfirm = viewModel::onDismissConfirm,
        onMessageShown = viewModel::onMessageShown,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    state: TrashUiState,
    onBack: () -> Unit,
    onToggle: (Long) -> Unit,
    onToggleFile: (Long) -> Unit,
    onFileMessageShown: () -> Unit,
    onSelectAll: () -> Unit,
    onSelectNone: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
    onEmpty: () -> Unit,
    onConfirm: () -> Unit,
    onDismissConfirm: () -> Unit,
    onMessageShown: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    val messageText = state.message?.let { trashMessageText(it) }
    MessageSnackbarEffect(messageText, snackbar, onMessageShown)
    val fileMessageText = state.fileMessage?.let { fileMessageText(it) }
    MessageSnackbarEffect(fileMessageText, snackbar, onFileMessageShown)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = AppInsets.content,
        topBar = {
            AppTopBar(
                title = stringResource(R.string.feature_trash_title),
                onBack = onBack,
                actions = {
                    if (!state.isEmpty) {
                        val all = state.selectedCount == state.totalCount
                        TextButton(onClick = if (all) onSelectNone else onSelectAll, enabled = !state.busy) {
                            Text(stringResource(if (all) R.string.review_select_none else R.string.review_select_all))
                        }
                    }
                },
            )
        },
        bottomBar = {
            AnimatedVisibility(!state.isEmpty && !state.loading, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                TrashActions(state, onRestore, onDelete, onEmpty)
            }
        },
    ) { padding ->
        PhaseContent(
            phase = when {
                state.loading -> ContentPhase.LOADING
                state.isEmpty -> ContentPhase.EMPTY
                else -> ContentPhase.CONTENT
            },
            modifier = Modifier.fillMaxSize(),
            loading = { LoadingState(Modifier.padding(padding)) },
            empty = {
                EmptyState(
                    title = stringResource(R.string.trash_empty_title),
                    body = stringResource(R.string.trash_empty_body),
                    icon = R.drawable.ic_delete,
                    modifier = Modifier.padding(padding),
                )
            },
        ) {
            LazyColumn(
                contentPadding = listPadding(padding, horizontal = Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.xxs),
            ) {
                item(key = "summary") {
                    Column(Modifier.padding(horizontal = Spacing.s, vertical = Spacing.s)) {
                        AnimatedSizeText(
                            state.totalBytes,
                            style = MaterialTheme.typography.numberLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            stringResource(R.string.trash_reclaimable_label),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(R.string.trash_summary, formatItemCount(state.rows.size)) +
                                if (state.fileRows.isNotEmpty()) " · " + stringResource(R.string.trash_file_label) + ": " + formatItemCount(state.fileRows.size) else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (state.fileRows.isNotEmpty() && state.rows.isNotEmpty()) {
                    item(key = "media-header") {
                        SectionHeader(stringResource(R.string.trash_media_header), Modifier.padding(horizontal = Spacing.s))
                    }
                }
                items(state.rows, key = { it.item.id }) { row ->
                    TrashRowItem(row, selected = row.item.id in state.selectedIds, enabled = !state.busy, Modifier.animateItem()) {
                        onToggle(row.item.id)
                    }
                }
                if (state.fileRows.isNotEmpty()) {
                    item(key = "files-header") {
                        SectionHeader(stringResource(R.string.trash_files_header), Modifier.padding(horizontal = Spacing.s))
                    }
                    items(state.fileRows, key = { "file:" + it.record.id }) { row ->
                        FileTrashRowItem(row, selected = row.record.id in state.selectedFileIds, enabled = !state.busy, Modifier.animateItem()) {
                            onToggleFile(row.record.id)
                        }
                    }
                }
            }
        }
    }

    state.confirm?.let { confirm ->
        val (count, bytes, title) = when (confirm) {
            is TrashConfirm.DeleteSelected -> Triple(confirm.count, confirm.bytes, R.plurals.trash_confirm_delete_title)
            is TrashConfirm.EmptyTrash -> Triple(confirm.count, confirm.bytes, R.plurals.trash_confirm_empty_title)
        }
        AlertDialog(
            onDismissRequest = onDismissConfirm,
            title = { Text(pluralStringResource(title, count, NumberFormat.getIntegerInstance().format(count))) },
            text = { Text(stringResource(R.string.trash_confirm_delete_body, formatSize(bytes))) },
            confirmButton = {
                TextButton(onClick = onConfirm) {
                    Text(stringResource(R.string.action_delete_permanently), color = MaterialTheme.appColors.destructive)
                }
            },
            dismissButton = { TextButton(onClick = onDismissConfirm) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** A selectable trash row; selection (for restore or delete) is the neutral tint plus a checkbox. */
@Composable
private fun SelectableRow(selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .toggleable(value = selected, enabled = enabled, role = Role.Checkbox, onValueChange = { onClick() }),
    ) { content() }
}

@Composable
private fun TrashRowItem(row: TrashRow, selected: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    SelectableRow(selected, enabled, onClick, modifier) {
        val audio = row.item.type == MediaType.AUDIO
        ThumbnailRow(
            title = row.item.displayName,
            // Audio has no picture of its own: MediaStore's album-art thumbnail when there is one, else a note icon.
            model = if (audio) MediaThumbnail(row.item.uri) else row.item.uri,
            placeholderIcon = if (audio) R.drawable.ic_music_note else R.drawable.ic_folder,
            placeholderUnderModel = audio,
            subtitle = stringResource(R.string.home_folder_details, formatSize(row.item.sizeBytes), expiryText(row.expiry)),
            trailingContent = { Checkbox(checked = selected, onCheckedChange = null, enabled = enabled) },
        )
    }
}

/** A file in the app-managed trash, labelled so it is not mistaken for a system-trash item. */
@Composable
private fun FileTrashRowItem(row: FileTrashRow, selected: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    SelectableRow(selected, enabled, onClick, modifier) {
        ThumbnailRow(
            title = row.record.originalName,
            placeholderIcon = R.drawable.ic_folder,
            subtitle = stringResource(
                R.string.trash_file_details,
                stringResource(R.string.trash_file_label),
                formatSize(row.record.sizeBytes),
                expiryText(row.expiry, appTrash = true),
            ),
            trailingContent = { Checkbox(checked = selected, onCheckedChange = null, enabled = enabled) },
        )
    }
}

@Composable
private fun fileMessageText(message: FileTrashMessage): String {
    val nf = NumberFormat.getIntegerInstance()
    val o = message.outcome
    val parts = mutableListOf<String>()
    if (o.doneCount > 0) {
        parts += when (message.operation) {
            TrashOperation.RESTORE -> pluralStringResource(R.plurals.trash_files_restored, o.doneCount, nf.format(o.doneCount))
            TrashOperation.DELETE -> pluralStringResource(R.plurals.trash_deleted, o.doneCount, nf.format(o.doneCount), formatSize(o.doneBytes))
        }
    }
    if (o.renamedCount > 0) parts += pluralStringResource(R.plurals.trash_files_restored_renamed, o.renamedCount, nf.format(o.renamedCount))
    if (o.failedCount > 0) parts += pluralStringResource(R.plurals.trash_files_failed, o.failedCount, nf.format(o.failedCount))
    return parts.joinToString(". ")
}

/** Restore or permanently delete the selection, or empty the whole trash. Deleting always says it is permanent. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrashActions(state: TrashUiState, onRestore: () -> Unit, onDelete: () -> Unit, onEmpty: () -> Unit) {
    BottomActionBar {
        if (state.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@BottomActionBar
        }
        val hasSelection = state.selectedCount > 0
        Text(
            if (hasSelection) {
                stringResource(R.string.home_folder_details, formatItemCount(state.selectedCount), formatSize(state.selectedBytes))
            } else {
                stringResource(R.string.trash_select_hint)
            },
            style = MaterialTheme.typography.titleSmall,
        )
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            OutlinedButton(onClick = onRestore, enabled = hasSelection) { Text(stringResource(R.string.trash_restore)) }
            TextButton(onClick = onEmpty) {
                Text(stringResource(R.string.trash_empty_action, formatSize(state.totalBytes)), color = MaterialTheme.appColors.destructive)
            }
        }
        DestructiveButton(
            text = stringResource(R.string.trash_delete_forever, formatSize(state.selectedBytes)),
            onClick = onDelete,
            enabled = hasSelection,
        )
    }
}

/**
 * When an item leaves the trash for good. System-trash media is removed by Android; files in the app's own trash
 * are deleted by this app's purge job, so [appTrash] rows say so.
 */
@Composable
private fun expiryText(expiry: TrashExpiry, appTrash: Boolean = false): String = when (expiry) {
    TrashExpiry.Today -> stringResource(if (appTrash) R.string.trash_file_expires_today else R.string.trash_expires_today)
    is TrashExpiry.InDays -> pluralStringResource(
        if (appTrash) R.plurals.trash_file_expires_in_days else R.plurals.trash_expires_in_days,
        expiry.days,
        NumberFormat.getIntegerInstance().format(expiry.days),
    )
    TrashExpiry.Unknown -> stringResource(R.string.trash_expires_unknown)
}

@Composable
private fun trashMessageText(message: TrashMessage): String = when (message) {
    is TrashMessage.Restored -> pluralStringResource(
        R.plurals.trash_restored,
        message.count,
        NumberFormat.getIntegerInstance().format(message.count),
    )
    is TrashMessage.Deleted -> pluralStringResource(
        R.plurals.trash_deleted,
        message.count,
        NumberFormat.getIntegerInstance().format(message.count),
        formatSize(message.bytes),
    )
    TrashMessage.Cancelled -> stringResource(R.string.trash_cancelled)
    TrashMessage.Failed -> stringResource(R.string.trash_failed)
}
