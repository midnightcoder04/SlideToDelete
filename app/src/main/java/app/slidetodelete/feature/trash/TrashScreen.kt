package app.slidetodelete.feature.trash

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.delete.TrashExpiry
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.delete.MediaRequestEffect
import coil3.compose.AsyncImage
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
    LaunchedEffect(messageText) {
        if (messageText != null) {
            onMessageShown()
            snackbar.showSnackbar(messageText)
        }
    }
    val fileMessageText = state.fileMessage?.let { fileMessageText(it) }
    LaunchedEffect(fileMessageText) {
        if (fileMessageText != null) {
            onFileMessageShown()
            snackbar.showSnackbar(fileMessageText)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feature_trash_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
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
        bottomBar = { if (!state.isEmpty) TrashActions(state, onRestore, onDelete, onEmpty) },
    ) { padding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state.isEmpty -> Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.trash_empty), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + 8.dp,
                ),
            ) {
                item(key = "summary") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(
                            stringResource(R.string.trash_reclaimable, formatSize(state.totalBytes)),
                            style = MaterialTheme.typography.titleMedium,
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
                    item(key = "media-header") { SectionHeader(stringResource(R.string.trash_media_header)) }
                }
                items(state.rows, key = { it.item.id }) { row ->
                    TrashRowItem(row, selected = row.item.id in state.selectedIds, enabled = !state.busy) { onToggle(row.item.id) }
                }
                if (state.fileRows.isNotEmpty()) {
                    item(key = "files-header") { SectionHeader(stringResource(R.string.trash_files_header)) }
                    items(state.fileRows, key = { "file:" + it.record.id }) { row ->
                        FileTrashRowItem(row, selected = row.record.id in state.selectedFileIds, enabled = !state.busy) {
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
                    Text(stringResource(R.string.action_delete_permanently), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = onDismissConfirm) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun TrashRowItem(row: TrashRow, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = row.item.uri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(row.item.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.home_folder_details, formatSize(row.item.sizeBytes), expiryText(row.expiry)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Checkbox(checked = selected, onCheckedChange = { onClick() }, enabled = enabled)
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

/** A file in the app-managed trash, labelled so it is not mistaken for a system-trash item. */
@Composable
private fun FileTrashRowItem(row: FileTrashRow, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_folder), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(row.record.originalName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(
                    R.string.trash_file_details,
                    stringResource(R.string.trash_file_label),
                    formatSize(row.record.sizeBytes),
                    expiryText(row.expiry, appTrash = true),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Checkbox(checked = selected, onCheckedChange = { onClick() }, enabled = enabled)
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

@Composable
private fun TrashActions(state: TrashUiState, onRestore: () -> Unit, onDelete: () -> Unit, onEmpty: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
            if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                return@Column
            }
            val hasSelection = state.selectedCount > 0
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRestore, enabled = hasSelection, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.trash_restore))
                }
                Button(
                    onClick = onDelete,
                    enabled = hasSelection,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.trash_delete))
                }
            }
            TextButton(onClick = onEmpty, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(R.string.trash_empty_action, formatSize(state.totalBytes)), color = MaterialTheme.colorScheme.error)
            }
        }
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
