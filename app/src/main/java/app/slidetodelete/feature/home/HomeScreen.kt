package app.slidetodelete.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.media.FolderSummary
import app.slidetodelete.data.media.IndexProgress
import app.slidetodelete.data.media.IndexingState
import app.slidetodelete.data.media.MediaBreakdown
import app.slidetodelete.data.media.TypeSummary
import app.slidetodelete.data.storage.DeviceStorage
import app.slidetodelete.feature.swipe.StagedBanner
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.access.rememberAccessRequester
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.SlideToDeleteTheme
import app.slidetodelete.util.ByteFormat
import coil3.compose.AsyncImage
import app.slidetodelete.ui.components.MediaThumbnail
import java.text.NumberFormat

@Composable
fun HomeRoute(
    onNavigate: (AppRoute) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val requestFullAccess = rememberAccessRequester(viewModel.mediaPermissions, viewModel::onPermissionResult)

    LifecycleResumeEffect(Unit) {
        viewModel.refreshStorage()
        onPauseOrDispose { }
    }

    HomeScreen(
        state = state,
        onNavigate = onNavigate,
        onRequestFullAccess = requestFullAccess,
        onOpenSettings = { context.startActivity(viewModel.appSettingsIntent()) },
        onSetGoal = viewModel::setGoal,
        onClearGoal = viewModel::clearGoal,
        onGoalCelebrated = viewModel::onGoalCelebrated,
        onDismissSuggestionPrompt = viewModel::dismissSuggestionPrompt,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    onNavigate: (AppRoute) -> Unit,
    onRequestFullAccess: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onSetGoal: (Long) -> Unit = {},
    onClearGoal: () -> Unit = {},
    onGoalCelebrated: () -> Unit = {},
    onDismissSuggestionPrompt: () -> Unit = {},
) {
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    var goalDialog by rememberSaveable { mutableStateOf(false) }
    if (goalDialog) {
        GoalDialog(
            current = state.goal?.goal?.targetBytes,
            onDismiss = { goalDialog = false },
            onSet = {
                goalDialog = false
                onSetGoal(it)
            },
        )
    }
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { onNavigate(AppRoute.Stats) }) {
                        Icon(painterResource(R.drawable.ic_stats), contentDescription = stringResource(R.string.stats_title))
                    }
                    IconButton(onClick = { onNavigate(AppRoute.Settings) }) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.action_settings))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.mediaAccess == AccessStatus.PARTIAL) {
                item(key = "partial") { PartialAccessCard(onRequestFullAccess, onOpenSettings) }
            }
            if (state.staged.itemCount > 0) {
                item(key = "staged") { StagedBanner(state.staged, onReview = { onNavigate(AppRoute.Review) }) }
            }
            if (state.indexing.running) {
                item(key = "indexing") { IndexingCard(state.indexing) }
            }
            item(key = "goal") {
                val goal = state.goal
                if (goal == null) {
                    SetGoalCard(onSetGoal = { goalDialog = true })
                } else {
                    GoalCard(goal, onNewGoal = { goalDialog = true }, onClear = onClearGoal, onCelebrated = onGoalCelebrated)
                }
            }
            if (state.suggestions.items.isNotEmpty() || state.suggestions.prompt != null) {
                item(key = "suggestions") { SuggestionsStrip(state.suggestions, onNavigate, onDismissSuggestionPrompt) }
            }
            item(key = "storage") { StorageCard(state.storage) }
            item(key = "media") { MediaCard(state.media) }
            if (state.largestFolders.isNotEmpty()) {
                item(key = "folders") {
                    FoldersCard(
                        folders = state.largestFolders,
                        onOpenFolder = { bucketId -> onNavigate(AppRoute.Browse(bucketId)) },
                        onSeeAll = { onNavigate(AppRoute.Folders) },
                    )
                }
            }
            item(key = "cleanup-header") {
                Text(
                    stringResource(R.string.home_cleanup_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            items(state.features, key = { it.name }) { feature ->
                FeatureCard(feature, onClick = { onNavigate(feature.route) })
            }
        }
    }
}

@Composable
private fun PartialAccessCard(onAllowAll: () -> Unit, onOpenSettings: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.home_partial_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.home_partial_body), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.home_partial_settings)) }
                TextButton(onClick = onAllowAll) { Text(stringResource(R.string.home_partial_action)) }
            }
        }
    }
}

@Composable
private fun IndexingCard(indexing: IndexingState) {
    Card {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.home_indexing_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            val fraction = indexing.fraction
            if (fraction != null && indexing.phase == IndexProgress.Phase.SCANNING) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(8.dp))
            val label = when {
                indexing.phase == IndexProgress.Phase.WRITING -> stringResource(R.string.home_indexing_writing)
                indexing.phase == IndexProgress.Phase.SCANNING && indexing.total > 0 ->
                    pluralStringResource(
                        R.plurals.home_indexing_scanning,
                        indexing.total,
                        NumberFormat.getIntegerInstance().format(indexing.processed),
                        NumberFormat.getIntegerInstance().format(indexing.total),
                    )
                else -> stringResource(R.string.home_indexing_starting)
            }
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun StorageCard(storage: DeviceStorage?) {
    Card {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.home_storage_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            if (storage == null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.home_storage_loading), style = MaterialTheme.typography.bodySmall)
            } else {
                LinearProgressIndicator(
                    progress = { ByteFormat.fraction(storage.usedBytes, storage.totalBytes) },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.home_storage_used, formatSize(storage.usedBytes), formatSize(storage.totalBytes)),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    stringResource(R.string.home_storage_free, formatSize(storage.freeBytes)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MediaCard(media: MediaBreakdown) {
    Card {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.home_media_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            if (media.totalCount == 0) {
                Text(stringResource(R.string.home_media_empty), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            LinearProgressIndicator(
                progress = { ByteFormat.fraction(media.photos.bytes, media.totalBytes) },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.tertiary,
                drawStopIndicator = {},
                gapSize = 0.dp,
            )
            Spacer(Modifier.height(12.dp))
            MediaRow(stringResource(R.string.home_media_photos), media.photos)
            MediaRow(stringResource(R.string.home_media_videos), media.videos)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.home_media_total, formatSize(media.totalBytes)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MediaRow(label: String, summary: TypeSummary) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(
            stringResource(R.string.home_folder_details, formatItemCount(summary.count), formatSize(summary.bytes)),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun FoldersCard(folders: List<FolderSummary>, onOpenFolder: (Long) -> Unit, onSeeAll: () -> Unit) {
    Card {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.home_folders_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onSeeAll) { Text(stringResource(R.string.home_folders_see_all)) }
            }
            folders.forEach { folder ->
                val bucketId = folder.bucketId
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .then(if (bucketId != null) Modifier.clickable { onOpenFolder(bucketId) } else Modifier)
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = MediaThumbnail(folder.coverUri),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            folder.name ?: stringResource(R.string.home_folder_unknown),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            formatItemCount(folder.itemCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(formatSize(folder.totalBytes), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun FeatureCard(feature: CleanupFeature, onClick: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(feature.title), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                Text(
                    stringResource(feature.body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!feature.available) {
                Spacer(Modifier.width(8.dp))
                AssistChip(onClick = onClick, label = { Text(stringResource(R.string.coming_soon)) })
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomePreview() {
    SlideToDeleteTheme {
        HomeScreen(
            state = HomeUiState(
                storage = DeviceStorage(totalBytes = 128_000_000_000, freeBytes = 21_500_000_000),
                media = MediaBreakdown(TypeSummary(4_210, 9_800_000_000), TypeSummary(312, 14_300_000_000)),
                largestFolders = listOf(FolderSummary(1, "Camera", 3_900, 18_000_000_000, "")),
                indexing = IndexingState(true, IndexProgress.Phase.SCANNING, 1_250, 4_522),
                mediaAccess = AccessStatus.PARTIAL,
            ),
            onNavigate = {},
            onRequestFullAccess = {},
            onOpenSettings = {},
        )
    }
}
