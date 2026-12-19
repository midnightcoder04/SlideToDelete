package app.slidetodelete.feature.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slidetodelete.R
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import app.slidetodelete.data.protect.ProtectionRepository
import app.slidetodelete.ui.components.ProtectedBadge
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import app.slidetodelete.data.db.FolderDeckRow
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.ContentPhase
import app.slidetodelete.ui.components.EmptyState
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.PhaseContent
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.util.ByteFormat
import coil3.compose.AsyncImage
import app.slidetodelete.ui.components.MediaThumbnail
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.text.NumberFormat
import javax.inject.Inject

data class FoldersUiState(val loading: Boolean = true, val folders: List<FolderDeckRow> = emptyList()) {
    val totalBytes: Long get() = folders.sumOf { it.totalBytes }
}

/** What protecting or unprotecting a folder did, for the snackbar. */
sealed interface FolderProtectionEvent {
    data class Protected(val name: String?, val unstaged: Int) : FolderProtectionEvent
    data class Unprotected(val name: String?) : FolderProtectionEvent
}

/** Every photo and video folder (MediaStore bucket) by total size. Items without a bucket are not listed. */
@HiltViewModel
class FoldersViewModel @Inject constructor(
    repository: SwipeRepository,
    private val protection: ProtectionRepository,
) : ViewModel() {
    val uiState: StateFlow<FoldersUiState> = repository.observeFolderDecks()
        .map { FoldersUiState(loading = false, folders = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FoldersUiState())

    private val _events = Channel<FolderProtectionEvent>(Channel.BUFFERED)
    val events: Flow<FolderProtectionEvent> = _events.receiveAsFlow()

    /** Long-press or the overflow action: protects the album, or stops protecting it. */
    fun toggleProtection(folder: FolderDeckRow) {
        viewModelScope.launch {
            if (folder.isProtected) {
                protection.unprotectBucket(folder.bucketId)
                _events.send(FolderProtectionEvent.Unprotected(folder.bucketName))
            } else {
                val unstaged = protection.protectBucket(folder.bucketId, folder.bucketName)
                _events.send(FolderProtectionEvent.Protected(folder.bucketName, unstaged))
            }
        }
    }
}

@Composable
fun FoldersRoute(
    onBack: () -> Unit,
    onOpenFolder: (Long) -> Unit,
    viewModel: FoldersViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val unknown = resources.getString(R.string.home_folder_unknown)
            val text = when (event) {
                is FolderProtectionEvent.Protected -> {
                    val base = resources.getString(R.string.folders_protected_done, event.name ?: unknown)
                    if (event.unstaged > 0) {
                        base + " " + resources.getQuantityString(
                            R.plurals.protected_unstaged,
                            event.unstaged,
                            NumberFormat.getIntegerInstance().format(event.unstaged),
                        )
                    } else {
                        base
                    }
                }
                is FolderProtectionEvent.Unprotected -> resources.getString(R.string.folders_unprotected_done, event.name ?: unknown)
            }
            snackbar.showSnackbar(text)
        }
    }
    FoldersScreen(state, onBack, onOpenFolder, onToggleProtection = viewModel::toggleProtection, snackbar = snackbar)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoldersScreen(
    state: FoldersUiState,
    onBack: () -> Unit,
    onOpenFolder: (Long) -> Unit,
    onToggleProtection: (FolderDeckRow) -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = AppInsets.content,
        topBar = { AppTopBar(stringResource(R.string.folders_title), onBack = onBack) },
    ) { padding ->
        PhaseContent(
            phase = when {
                state.loading -> ContentPhase.LOADING
                state.folders.isEmpty() -> ContentPhase.EMPTY
                else -> ContentPhase.CONTENT
            },
            modifier = Modifier.fillMaxSize(),
            loading = { LoadingState(Modifier.padding(padding)) },
            empty = {
                EmptyState(
                    title = stringResource(R.string.browse_folders_empty),
                    icon = R.drawable.ic_folder,
                    modifier = Modifier.padding(padding),
                )
            },
        ) {
            LazyColumn(
                contentPadding = listPadding(padding),
                verticalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                item(key = "summary") {
                    Text(
                        pluralStringResource(
                            R.plurals.folders_summary,
                            state.folders.size,
                            NumberFormat.getIntegerInstance().format(state.folders.size),
                            formatSize(state.totalBytes),
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = Spacing.s),
                    )
                }
                val largest = state.folders.maxOfOrNull { it.totalBytes } ?: 0L
                items(state.folders, key = { it.bucketId }) { folder ->
                    FolderOverviewRow(
                        folder,
                        largest,
                        onClick = { onOpenFolder(folder.bucketId) },
                        onToggleProtection = { onToggleProtection(folder) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

/**
 * A folder as a tonal card: cover, name, count, size, and a bar relative to the largest folder. Long-press (or the
 * overflow menu, which TalkBack and switch users reach directly) protects or unprotects the album; protected albums
 * show a shield.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderOverviewRow(
    folder: FolderDeckRow,
    largestBytes: Long,
    onClick: () -> Unit,
    onToggleProtection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    val protectLabel = stringResource(if (folder.isProtected) R.string.folders_unprotect else R.string.folders_protect)
    AppCard(
        modifier
            .clip(MaterialTheme.shapes.large)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggleProtection()
                },
                onLongClickLabel = protectLabel,
            ),
        contentPadding = PaddingValues(Spacing.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = MediaThumbnail(folder.coverUri),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
            Spacer(Modifier.width(Spacing.m))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    if (folder.isProtected) {
                        ProtectedBadge(Modifier.padding(end = Spacing.xs, top = 2.dp))
                    }
                    Text(
                        folder.bucketName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.home_folder_unknown),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(Spacing.s))
                    Text(formatSize(folder.totalBytes), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Box {
                        IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) {
                            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.folders_more, folder.bucketName.orEmpty()))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(protectLabel) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_shield), contentDescription = null) },
                                onClick = {
                                    menu = false
                                    onToggleProtection()
                                },
                            )
                        }
                    }
                }
                Text(
                    formatItemCount(folder.itemCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Spacing.s))
                LinearProgressIndicator(
                    progress = { ByteFormat.fraction(folder.totalBytes, largestBytes) },
                    modifier = Modifier.fillMaxWidth(),
                    strokeCap = StrokeCap.Round,
                    drawStopIndicator = {},
                )
            }
        }
    }
}
