package app.slidetodelete.feature.swipe

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.delete.RemovalMode
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.delete.MediaRequestEffect
import coil3.compose.AsyncImage
import app.slidetodelete.ui.components.MediaThumbnail
import java.text.NumberFormat

@Composable
fun ReviewRoute(
    onBack: () -> Unit,
    onOpenTrash: () -> Unit,
    viewModel: ReviewViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    MediaRequestEffect(state.request, viewModel::onRequestLaunched, viewModel::onRequestResult)
    ReviewScreen(
        state = state,
        onBack = onBack,
        onOpenTrash = onOpenTrash,
        onToggle = viewModel::toggle,
        onToggleFile = viewModel::toggleFile,
        onSelectAll = viewModel::selectAll,
        onSelectNone = viewModel::selectNone,
        onCommit = viewModel::onCommitClick,
        onConfirm = viewModel::onConfirm,
        onDismissConfirm = viewModel::onDismissConfirm,
        onMessageShown = viewModel::onMessageShown,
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
    onDismissConfirm: () -> Unit,
    onMessageShown: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    val messageText = state.message?.let { reviewMessageText(it) }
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
                title = { Text(stringResource(R.string.review_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (!state.isEmpty && state.completed == null) {
                        val allSelected = state.allSelected
                        TextButton(
                            onClick = if (allSelected) onSelectNone else onSelectAll,
                            enabled = !state.busy,
                        ) {
                            Text(stringResource(if (allSelected) R.string.review_select_none else R.string.review_select_all))
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!state.isEmpty && state.completed == null) CommitBar(state, onCommit)
        },
    ) { padding ->
        val completed = state.completed
        when {
            completed != null -> CommitDone(completed, onDone = onBack, onOpenTrash = onOpenTrash, modifier = Modifier.fillMaxSize().padding(padding))
            state.loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state.isEmpty -> Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.review_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
            }
            else -> Column(Modifier.fillMaxSize().padding(padding)) {
                Text(
                    stringResource(R.string.review_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (state.files.isNotEmpty() && state.items.isNotEmpty()) {
                        item(key = "media-header", span = { GridItemSpan(maxLineSpan) }) {
                            Text(stringResource(R.string.review_media_header), style = MaterialTheme.typography.titleSmall)
                        }
                    }
                    items(state.items, key = { it.item.id }) { item ->
                        ReviewCell(item, enabled = !state.busy, onClick = { onToggle(item) })
                    }
                    if (state.files.isNotEmpty()) {
                        item(key = "files-header", span = { GridItemSpan(maxLineSpan) }) {
                            Column(Modifier.padding(top = 8.dp)) {
                                Text(stringResource(R.string.review_files_header), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    stringResource(
                                        if (state.mode == RemovalMode.DELETE_PERMANENTLY) R.string.review_files_note_permanent else R.string.review_files_note,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        items(state.files, key = { "file:" + it.row.location }, span = { GridItemSpan(maxLineSpan) }) { file ->
                            ReviewFileRow(file, enabled = !state.busy, onClick = { onToggleFile(file) })
                        }
                    }
                }
            }
        }
    }

    (state.phase as? CommitPhase.Confirming)?.let { ConfirmCommitDialog(it, onConfirm, onDismissConfirm) }
}

/** Shown after a commit removed something, instead of the grid and an empty commit button. */
@Composable
private fun CommitDone(done: ReviewMessage.Done, onDone: () -> Unit, onOpenTrash: () -> Unit, modifier: Modifier = Modifier) {
    val toTrash = done.mode == RemovalMode.TRASH
    Column(
        modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painterResource(R.drawable.ic_check_circle),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Text(stringResource(R.string.review_done_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(reviewMessageText(done), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        if (toTrash) {
            Text(
                stringResource(R.string.review_done_restore_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_done)) }
        if (toTrash) {
            OutlinedButton(onClick = onOpenTrash, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.review_open_trash)) }
        }
    }
}

@Composable
private fun ReviewCell(item: ReviewItem, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(shape)
            .clickable(enabled = enabled, onClick = onClick)
            .then(if (item.selected) Modifier.border(3.dp, MaterialTheme.colorScheme.error, shape) else Modifier),
    ) {
        AsyncImage(
            model = MediaThumbnail(item.item.uri),
            contentDescription = item.item.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().alpha(if (item.selected) 1f else 0.4f),
        )
        Icon(
            painterResource(if (item.selected) R.drawable.ic_check_circle else R.drawable.ic_circle_outline),
            contentDescription = stringResource(if (item.selected) R.string.review_cell_selected else R.string.review_cell_unselected),
            tint = if (item.selected) MaterialTheme.colorScheme.error else Color.White,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(24.dp)
                .background(Color.Black.copy(alpha = 0.3f), CircleShape),
        )
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item.item.type == MediaType.VIDEO) {
                Icon(painterResource(R.drawable.ic_play), contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
            }
            Text(formatSize(item.item.sizeBytes), color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ReviewFileRow(file: ReviewFile, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (file.selected) 1f else 0.5f)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(file.row.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(formatSize(file.row.sizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            painterResource(if (file.selected) R.drawable.ic_check_circle else R.drawable.ic_circle_outline),
            contentDescription = stringResource(if (file.selected) R.string.review_cell_selected else R.string.review_cell_unselected),
            tint = if (file.selected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun CommitBar(state: ReviewUiState, onCommit: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
            val phase = state.phase
            if (phase is CommitPhase.Working) {
                LinearProgressIndicator(
                    progress = { if (phase.total == 0) 0f else phase.done.toFloat() / phase.total },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.review_working), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            val permanent = state.mode == RemovalMode.DELETE_PERMANENTLY
            Text(
                stringResource(R.string.home_folder_details, formatItemCount(state.selectedCount), formatSize(state.selectedBytes)),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (permanent) {
                Text(
                    stringResource(R.string.review_permanent_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onCommit,
                enabled = state.selectedCount > 0,
                modifier = Modifier.fillMaxWidth(),
                colors = if (permanent) {
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) {
                Text(
                    stringResource(
                        if (permanent) R.string.review_commit_delete else R.string.review_commit_trash,
                        formatSize(state.selectedBytes),
                    ),
                )
            }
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
                    color = if (permanent) MaterialTheme.colorScheme.error else Color.Unspecified,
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
        ReviewMessage.Failed -> null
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
}
