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
                    if (state.rows.isNotEmpty()) {
                        val all = state.selectedIds.size == state.rows.size
                        TextButton(onClick = if (all) onSelectNone else onSelectAll, enabled = !state.busy) {
                            Text(stringResource(if (all) R.string.review_select_none else R.string.review_select_all))
                        }
                    }
                },
            )
        },
        bottomBar = { if (state.rows.isNotEmpty()) TrashActions(state, onRestore, onDelete, onEmpty) },
    ) { padding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state.rows.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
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
                            stringResource(R.string.trash_summary, formatItemCount(state.rows.size)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(state.rows, key = { it.item.id }) { row ->
                    TrashRowItem(row, selected = row.item.id in state.selectedIds, enabled = !state.busy) { onToggle(row.item.id) }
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
private fun TrashActions(state: TrashUiState, onRestore: () -> Unit, onDelete: () -> Unit, onEmpty: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
            if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                return@Column
            }
            val hasSelection = state.selectedIds.isNotEmpty()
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

@Composable
private fun expiryText(expiry: TrashExpiry): String = when (expiry) {
    TrashExpiry.Today -> stringResource(R.string.trash_expires_today)
    is TrashExpiry.InDays -> pluralStringResource(
        R.plurals.trash_expires_in_days,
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
