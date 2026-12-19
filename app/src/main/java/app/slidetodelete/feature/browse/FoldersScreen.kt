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

/** Every folder (MediaStore bucket) by total size. Items without a bucket are not listed. */
@HiltViewModel
class FoldersViewModel @Inject constructor(repository: SwipeRepository) : ViewModel() {
    val uiState: StateFlow<FoldersUiState> = repository.observeFolderDecks()
        .map { FoldersUiState(loading = false, folders = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FoldersUiState())
}

@Composable
fun FoldersRoute(
    onBack: () -> Unit,
    onOpenFolder: (Long) -> Unit,
    viewModel: FoldersViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    FoldersScreen(state, onBack, onOpenFolder)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoldersScreen(state: FoldersUiState, onBack: () -> Unit, onOpenFolder: (Long) -> Unit) {
    Scaffold(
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
                    FolderOverviewRow(folder, largest, onClick = { onOpenFolder(folder.bucketId) }, Modifier.animateItem())
                }
            }
        }
    }
}

/** A folder as a tonal card: cover, name, count, size, and a bar relative to the largest folder. */
@Composable
private fun FolderOverviewRow(folder: FolderDeckRow, largestBytes: Long, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppCard(modifier, onClick = onClick, contentPadding = PaddingValues(Spacing.m)) {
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
                    Text(
                        folder.bucketName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.home_folder_unknown),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(Spacing.s))
                    Text(formatSize(folder.totalBytes), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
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
