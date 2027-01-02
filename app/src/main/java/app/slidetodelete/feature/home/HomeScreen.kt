package app.slidetodelete.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
import app.slidetodelete.data.quickwin.QuickWinOffer
import app.slidetodelete.data.stats.GoalProgress
import app.slidetodelete.data.storage.DeviceStorage
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.feature.quickwin.QuickWinCard
import app.slidetodelete.feature.swipe.DeckEntry
import app.slidetodelete.feature.swipe.OnThisDayCard
import app.slidetodelete.feature.swipe.deckTitle
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.navigation.ScrollToTopEffect
import app.slidetodelete.navigation.glideToTop
import app.slidetodelete.ui.access.rememberAccessRequester
import app.slidetodelete.ui.components.AccessPrompt
import app.slidetodelete.ui.components.AnimatedSizeText
import app.slidetodelete.ui.components.SteadyText
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.LegendDot
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.ui.components.RingSegment
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.StorageRing
import app.slidetodelete.ui.components.ThumbnailRow
import app.slidetodelete.ui.components.TopBarAction
import app.slidetodelete.ui.components.animatedLong
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.SlideToDeleteTheme
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors
import app.slidetodelete.ui.theme.numberHero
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
        viewModel.refresh()
        onPauseOrDispose { }
    }

    HomeScreen(
        state = state,
        onNavigate = onNavigate,
        onRequestFullAccess = requestFullAccess,
        onOpenSettings = { context.startActivity(viewModel.appSettingsIntent()) },
        onStorageDetails = viewModel::setStorageDetailsOpen,
        onDismissSuggestionPrompt = viewModel::dismissSuggestionPrompt,
        onDismissQuickWin = viewModel::dismissQuickWin,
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
    onStorageDetails: (Boolean) -> Unit = {},
    onDismissSuggestionPrompt: () -> Unit = {},
    onDismissQuickWin: () -> Unit = {},
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val listState = rememberLazyListState()
    ScrollToTopEffect(scrollBehavior) { listState.glideToTop() }
    // A list keeps its first card in place, so a card that joins above it would stay out of sight. At the top, show it.
    val topCards = Triple(state.mediaAccess == AccessStatus.PARTIAL, state.quickWin is QuickWinOffer.Show, state.indexing.running)
    val shownTopCards = remember { mutableStateOf(topCards) }
    SideEffect {
        if (shownTopCards.value != topCards) {
            shownTopCards.value = topCards
            if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) listState.requestScrollToItem(0)
        }
    }
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = AppInsets.content,
        topBar = {
            AppTopBar(
                title = stringResource(R.string.app_name),
                large = true,
                scrollBehavior = scrollBehavior,
                actions = {
                    TopBarAction(R.drawable.ic_stats, stringResource(R.string.stats_title), { onNavigate(AppRoute.Stats) })
                    TopBarAction(R.drawable.ic_delete, stringResource(R.string.feature_trash_title), { onNavigate(AppRoute.Trash()) })
                    TopBarAction(R.drawable.ic_settings, stringResource(R.string.action_settings), { onNavigate(AppRoute.Settings) })
                },
            )
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            contentPadding = listPadding(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.cardGap),
        ) {
            if (state.mediaAccess == AccessStatus.PARTIAL) {
                item(key = "partial") {
                    AccessPrompt(
                        title = stringResource(R.string.home_partial_title),
                        body = stringResource(R.string.home_partial_body),
                        actionLabel = stringResource(R.string.home_partial_action),
                        onAction = onRequestFullAccess,
                        secondaryLabel = stringResource(R.string.home_partial_settings),
                        onSecondary = onOpenSettings,
                        modifier = Modifier.animateItem(),
                    )
                }
            }
            val quickWin = state.quickWin
            if (quickWin is QuickWinOffer.Show) {
                // First thing a new user sees once something worth freeing is found (it carries its own progress).
                item(key = "quick_win") {
                    QuickWinCard(
                        bytes = quickWin.bytes,
                        count = quickWin.count,
                        stillLooking = quickWin.stillLooking,
                        onStart = { onNavigate(AppRoute.QuickWin) },
                        onDismiss = onDismissQuickWin,
                        modifier = Modifier.animateItem(),
                    )
                }
            }
            if (state.indexing.running) {
                item(key = "indexing") { IndexingCard(state.indexing, Modifier.animateItem()) }
            }
            item(key = "storage") {
                StorageHero(
                    storage = state.storage,
                    media = state.media,
                    scanning = state.indexing.running,
                    goal = state.goal,
                    lastDeck = state.lastDeck,
                    detailsOpen = state.storageDetailsOpen,
                    onDetails = onStorageDetails,
                    onStart = { onNavigate(AppRoute.SwipeDeck((state.lastDeck?.id ?: DeckId.All).key)) },
                    onChooseDeck = { onNavigate(AppRoute.Swipe) },
                    onGoal = { onNavigate(AppRoute.Stats) },
                    modifier = Modifier.animateItem(),
                )
            }
            state.onThisDay?.let { today ->
                item(key = "on_this_day") {
                    OnThisDayCard(today, onClick = { onNavigate(AppRoute.SwipeDeck(today.id.key)) }, Modifier.animateItem())
                }
            }
            // While the quick win is on offer the app asks for nothing else (no usage-access prompt, no search for similar photos).
            val offering = quickWin is QuickWinOffer.Show
            val freeUp = FreeUpRow.list(state.similar?.takeIf { it.count > 0 || !offering }, state.suggestions.items, state.trashBytes ?: 0L)
            val prompt = state.suggestions.prompt.takeUnless { offering }
            // Not before similar photos are counted and the trash is read: a row that joins the list later moves the others under a finger.
            if (state.similar != null && state.trashBytes != null && (freeUp.isNotEmpty() || prompt != null)) {
                item(key = "free_up") { FreeUpSpace(freeUp, prompt, onNavigate, onDismissSuggestionPrompt, Modifier.animateItem()) }
            }
            if (state.largestFolders.isNotEmpty()) {
                item(key = "folders") {
                    FoldersSection(
                        folders = state.largestFolders,
                        onOpenFolder = { bucketId -> onNavigate(AppRoute.Browse(bucketId)) },
                        onSeeAll = { onNavigate(AppRoute.Folders) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

@Composable
private fun IndexingCard(indexing: IndexingState, modifier: Modifier = Modifier) {
    AppCard(modifier) {
        Text(stringResource(R.string.home_indexing_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(Spacing.m))
        val fraction = indexing.fraction
        if (fraction != null && indexing.phase == IndexProgress.Phase.SCANNING) {
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(Spacing.s))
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
        // The total is not known at first: room for a large library from the start, so the card keeps its height.
        val most = maxOf(indexing.total, ROOMY_TOTAL)
        val mostText = NumberFormat.getIntegerInstance().format(most)
        SteadyText(
            label,
            widest = listOf(
                pluralStringResource(R.plurals.home_indexing_scanning, most, mostText, mostText),
                stringResource(R.string.home_indexing_writing),
                stringResource(R.string.home_indexing_starting),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

private const val ROOMY_TOTAL = 99_999

/**
 * The storage hero: a ring of photos / videos / everything else / free, the free space as a big counting-up figure, and
 * the one primary action of the screen, straight into the cards. Tapping the figures shows what the colours stand for.
 */
@Composable
private fun StorageHero(
    storage: DeviceStorage?,
    media: MediaBreakdown,
    scanning: Boolean,
    goal: GoalProgress?,
    lastDeck: DeckEntry?,
    detailsOpen: Boolean,
    onDetails: (Boolean) -> Unit,
    onStart: () -> Unit,
    onChooseDeck: () -> Unit,
    onGoal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AppCard(modifier, containerColor = MaterialTheme.appColors.heroContainer) {
        if (storage == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Spacer(Modifier.height(Spacing.s))
            Text(stringResource(R.string.home_storage_loading), style = MaterialTheme.typography.bodyMedium)
        } else {
            val shares = StorageShares.of(storage, media)
            val colors = MaterialTheme.colorScheme
            val storageColors = MaterialTheme.appColors.storage
            val ringDescription = stringResource(
                R.string.home_ring_description,
                formatSize(storage.usedBytes),
                formatSize(storage.totalBytes),
                formatSize(storage.freeBytes),
            )
            val ring = @Composable {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(RING_SIZE)) {
                    StorageRing(
                        segments = listOf(
                            RingSegment(shares.photos, storageColors.photos),
                            RingSegment(shares.videos, storageColors.videos),
                            RingSegment(shares.audio, storageColors.audio),
                            RingSegment(shares.other, storageColors.other),
                        ),
                        trackColor = storageColors.free,
                        strokeWidth = 13.dp,
                        description = ringDescription,
                        modifier = Modifier.size(RING_SIZE),
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            stringResource(R.string.home_storage_percent, animatedLong(shares.usedPercent.toLong()).toInt()),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            stringResource(R.string.home_storage_used_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            val figure = @Composable {
                Column {
                    Text(stringResource(R.string.home_storage_free_label), style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    AnimatedSizeText(storage.freeBytes, style = MaterialTheme.typography.numberHero, color = MaterialTheme.appColors.brand.color)
                    Text(
                        stringResource(R.string.home_storage_used, formatSize(storage.usedBytes), formatSize(storage.totalBytes)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            val toggle = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(
                    onClickLabel = stringResource(if (detailsOpen) R.string.home_storage_hide else R.string.home_storage_show),
                    onClick = { onDetails(!detailsOpen) },
                )
            val turn by animateFloatAsState(if (detailsOpen) -90f else 90f, label = "details")
            val arrow = @Composable {
                Icon(
                    painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.graphicsLayer { rotationZ = turn },
                )
            }
            // Side by side normally; stacked when large text would squeeze the figure next to the ring.
            if (LocalDensity.current.fontScale > STACK_FONT_SCALE) {
                Column(toggle, horizontalAlignment = Alignment.CenterHorizontally) {
                    ring()
                    Spacer(Modifier.height(Spacing.l))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { figure() }
                        arrow()
                    }
                }
            } else {
                Row(toggle, verticalAlignment = Alignment.CenterVertically) {
                    ring()
                    Spacer(Modifier.width(Spacing.l))
                    Box(Modifier.weight(1f)) { figure() }
                    arrow()
                }
            }
            AnimatedVisibility(detailsOpen) {
                Column(Modifier.padding(top = Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    // The same colours as the ring, in the ring's order.
                    LegendRow(storageColors.photos, stringResource(R.string.home_media_photos), media.photos.bytes, media.photos.count)
                    LegendRow(storageColors.videos, stringResource(R.string.home_media_videos), media.videos.bytes, media.videos.count)
                    if (media.audio.count > 0) {
                        LegendRow(storageColors.audio, stringResource(R.string.home_media_audio), media.audio.bytes, media.audio.count)
                    }
                    LegendRow(
                        storageColors.other,
                        stringResource(R.string.home_legend_other),
                        (storage.usedBytes - media.totalBytes - media.audio.bytes).coerceAtLeast(0L),
                        null,
                    )
                    LegendRow(storageColors.free, stringResource(R.string.home_legend_free), storage.freeBytes, null)
                }
            }
            if (goal != null) GoalLine(goal, onGoal)
            if (media.totalCount == 0 && !scanning) {
                Spacer(Modifier.height(Spacing.s))
                Text(stringResource(R.string.home_media_empty), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(Spacing.l))
        Button(onClick = onStart, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Icon(painterResource(R.drawable.ic_swipe), contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(Spacing.m))
            if (lastDeck == null) {
                Text(stringResource(R.string.home_start_action), style = MaterialTheme.typography.titleMedium)
            } else {
                Column(Modifier.weight(1f, fill = false)) {
                    Text(
                        stringResource(R.string.home_continue, deckTitle(lastDeck.id, lastDeck.label)),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        pluralStringResource(
                            R.plurals.swipe_remaining,
                            lastDeck.undecidedCount,
                            NumberFormat.getIntegerInstance().format(lastDeck.undecidedCount),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        TextButton(onClick = onChooseDeck, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.home_choose_deck)) }
    }
}

/** The goal in one line with a thin bar; everything else about it is on the Stats screen. */
@Composable
private fun GoalLine(progress: GoalProgress, onClick: () -> Unit) {
    val target = formatSize(progress.goal.targetBytes)
    Spacer(Modifier.height(Spacing.s))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterVertically),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(if (progress.complete) R.string.goal_done_title else R.string.goal_title, target),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            if (!progress.complete) {
                Text(
                    stringResource(R.string.goal_left, formatSize(progress.remainingBytes)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LinearProgressIndicator(
            progress = { progress.fraction },
            modifier = Modifier.fillMaxWidth().height(4.dp),
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

@Composable
private fun LegendRow(color: androidx.compose.ui.graphics.Color, label: String, bytes: Long, count: Int?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LegendDot(color)
        Spacer(Modifier.width(Spacing.m))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(Spacing.s))
        Text(
            if (count != null) stringResource(R.string.home_folder_details, formatItemCount(count), formatSize(bytes)) else formatSize(bytes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun FoldersSection(folders: List<FolderSummary>, onOpenFolder: (Long) -> Unit, onSeeAll: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        SectionHeader(
            stringResource(R.string.home_folders_title),
            action = { TextButton(onClick = onSeeAll) { Text(stringResource(R.string.home_folders_see_all)) } },
        )
        AppCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(Spacing.s)) {
            folders.forEach { folder ->
                val bucketId = folder.bucketId
                ThumbnailRow(
                    title = folder.name ?: stringResource(R.string.home_folder_unknown),
                    model = MediaThumbnail(folder.coverUri),
                    subtitle = formatItemCount(folder.itemCount),
                    trailing = formatSize(folder.totalBytes),
                    onClick = bucketId?.let { { onOpenFolder(it) } },
                )
            }
        }
    }
}

private const val STACK_FONT_SCALE = 1.3f
private val RING_SIZE = 116.dp

@Preview(showBackground = true)
@Composable
private fun HomePreview() {
    SlideToDeleteTheme(dynamicColor = false) {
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
