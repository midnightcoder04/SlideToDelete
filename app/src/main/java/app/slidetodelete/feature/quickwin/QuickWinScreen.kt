package app.slidetodelete.feature.quickwin

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.media.IndexProgress
import app.slidetodelete.data.quickwin.FreedResult
import app.slidetodelete.data.smart.DuplicateGroup
import app.slidetodelete.feature.share.ShareIntentEffect
import app.slidetodelete.feature.share.shareCardPalette
import app.slidetodelete.feature.smart.MediaTile
import app.slidetodelete.ui.components.AnimatedSizeText
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.BottomActionBar
import app.slidetodelete.ui.components.CenteredMessage
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.EmptyState
import app.slidetodelete.ui.components.IconBadge
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.feature.swipe.FullScreenViewer
import app.slidetodelete.feature.swipe.ViewerSelection
import app.slidetodelete.ui.components.TileBounds
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors
import app.slidetodelete.ui.theme.numberHero
import app.slidetodelete.util.DurationFormat
import java.text.NumberFormat

/**
 * The quick win: choose (largest videos and duplicates) -> the app's Review screen -> result with the share card.
 * Closing at any step before the result (the close button or Back) dismisses it for good; [onClose] leaves the screen.
 */
@Composable
fun QuickWinRoute(
    onClose: () -> Unit,
    onReview: () -> Unit,
    viewModel: QuickWinViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val palette = shareCardPalette()
    val review by rememberUpdatedState(onReview)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is QuickWinEvent.OpenReview -> review()
            }
        }
    }
    ShareIntentEffect(viewModel.shareIntents)
    val finished = state.result != null
    if (finished) {
        LaunchedEffect(palette, state.share) { viewModel.renderPreview(palette) }
    }
    // Leave once only: a second tap during the exit animation must not pop Home off the stack.
    var leaving by rememberSaveable { mutableStateOf(false) }
    val leave: () -> Unit = {
        if (!leaving) {
            leaving = true
            onClose()
        }
    }
    // Leaving with nothing to offer is not a dismissal: the offer may come back once there is something.
    val close: () -> Unit = if (finished || state.nothingToDo) leave else ({ if (!leaving) viewModel.dismiss(leave) })
    BackHandler(onBack = close)
    QuickWinScreen(
        state = state,
        preview = preview,
        onClose = close,
        onToggle = viewModel::toggle,
        onSelectAllVideos = viewModel::selectAllVideos,
        onClearVideos = viewModel::clearVideos,
        onReview = viewModel::review,
        onShare = { viewModel.share(palette) },
        onContinue = leave,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickWinScreen(
    state: QuickWinUiState,
    preview: Bitmap?,
    onClose: () -> Unit,
    onToggle: (Long) -> Unit,
    onSelectAllVideos: () -> Unit,
    onClearVideos: () -> Unit,
    onReview: () -> Unit,
    onShare: () -> Unit,
    onContinue: () -> Unit,
) {
    val result = state.result
    val choosing = result == null && !state.loading && !state.nothingToDo
    Scaffold(
        contentWindowInsets = AppInsets.content,
        topBar = {
            AppTopBar(
                title = stringResource(R.string.quick_win_title),
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.quick_win_close))
                    }
                },
            )
        },
        bottomBar = { if (choosing) ReviewBar(state, onReview) },
    ) { padding ->
        when {
            result != null -> ResultContent(result, state.share != null, preview, onShare, onContinue, Modifier.padding(padding))
            state.loading -> LoadingState(Modifier.padding(padding), text = stringResource(R.string.quick_win_loading))
            state.nothingToDo -> EmptyState(
                title = stringResource(R.string.quick_win_nothing_title),
                body = stringResource(R.string.quick_win_nothing_body),
                icon = R.drawable.ic_check_circle,
                actionLabel = stringResource(R.string.quick_win_continue),
                onAction = onContinue,
                modifier = Modifier.padding(padding),
            )
            else -> ChooseContent(state, padding, onToggle, onSelectAllVideos, onClearVideos)
        }
    }
}

@Composable
private fun ChooseContent(
    state: QuickWinUiState,
    padding: PaddingValues,
    onToggle: (Long) -> Unit,
    onSelectAllVideos: () -> Unit,
    onClearVideos: () -> Unit,
) {
    val c = state.candidates
    val bounds = remember { TileBounds() }
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    val open: (Long) -> Unit = { openId = it }
    openId?.let { id ->
        val removable = remember(c) { (c.duplicateExtras.map { it.id } + c.videoIds).toSet() }
        FullScreenViewer(
            items = remember(c) { (c.duplicates.flatMap { it.items } + c.videos).map { it.item }.distinctBy { it.id } },
            startId = id,
            onDismiss = { openId = null },
            selection = ViewerSelection(isSelected = { it.id in state.selected }, canSelect = { it.id in removable }, onToggle = { onToggle(it.id) }),
            bounds = bounds,
        )
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 104.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = listPadding(padding, horizontal = Spacing.m, top = Spacing.xs, bottom = Spacing.m),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        header("intro") {
            Column(Modifier.padding(horizontal = Spacing.xs, vertical = Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Text(
                    stringResource(R.string.quick_win_headline),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(R.string.quick_win_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        header("progress") { Progress(state) }
        if (c.isEmpty) {
            header("waiting") { CenteredMessage(stringResource(R.string.quick_win_nothing_yet)) }
        }
        if (c.duplicates.isNotEmpty()) {
            header("dup-title") {
                SectionHeader(
                    stringResource(R.string.quick_win_duplicates_title),
                    supporting = stringResource(
                        R.string.quick_win_duplicates_body,
                        formatSize(c.duplicateExtras.sumOf { it.item.sizeBytes }),
                    ),
                    modifier = Modifier.padding(horizontal = Spacing.xs),
                )
            }
            c.duplicates.forEach { duplicateGroup(it, state, bounds, open, onToggle) }
        }
        if (c.videos.isNotEmpty()) {
            header("video-title") {
                val allSelected = c.videoIds.all { it in state.selected }
                SectionHeader(
                    stringResource(R.string.quick_win_videos_title),
                    supporting = stringResource(R.string.quick_win_videos_body, formatSize(c.videos.sumOf { it.item.sizeBytes })),
                    modifier = Modifier.padding(horizontal = Spacing.xs),
                    action = {
                        TextButton(onClick = if (allSelected) onClearVideos else onSelectAllVideos, enabled = !state.busy) {
                            Text(stringResource(if (allSelected) R.string.review_select_none else R.string.review_select_all))
                        }
                    },
                )
            }
            items(c.videos, key = { "video-${it.id}" }) { video ->
                MediaTile(
                    item = video.item,
                    selected = video.id in state.selected,
                    onOpen = { open(video.id) },
                    onToggle = { onToggle(video.id) },
                    bounds = bounds,
                    enabled = !state.busy,
                    caption = video.item.durationMillis?.let { DurationFormat.format(it) + " · " + formatSize(video.item.sizeBytes) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

private fun LazyGridScope.header(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

/** One group: the copy that stays is marked and cannot be selected; the extra copies start selected. */
private fun LazyGridScope.duplicateGroup(
    group: DuplicateGroup,
    state: QuickWinUiState,
    bounds: TileBounds,
    onOpen: (Long) -> Unit,
    onToggle: (Long) -> Unit,
) {
    val removable = group.removable().mapTo(HashSet()) { it.id }
    header("dup-h-${group.hash}") {
        Text(
            stringResource(R.string.smart_duplicate_group, formatItemCount(group.items.size), formatSize(group.items.first().item.sizeBytes)),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.xs, vertical = Spacing.xs),
        )
    }
    items(group.items, key = { "dup-${group.hash}-${it.id}" }) { member ->
        MediaTile(
            item = member.item,
            selected = member.id in state.selected,
            onOpen = { onOpen(member.id) },
            onToggle = { onToggle(member.id) },
            bounds = bounds,
            enabled = !state.busy && member.id in removable,
            badge = when {
                member.id == group.defaultKeeperId -> stringResource(R.string.smart_badge_keep)
                member.isKept -> stringResource(R.string.smart_badge_kept)
                else -> null
            },
            isProtected = member.isProtected,
            caption = member.item.relativePath ?: member.item.displayName,
            modifier = Modifier.animateItem(),
        )
    }
}

/** Index or duplicate check still running: say so and show what is ready instead of blocking. */
@Composable
private fun Progress(state: QuickWinUiState) {
    val p = state.progress
    val nf = NumberFormat.getIntegerInstance()
    val (text, fraction) = when {
        p.indexing -> {
            val idx = state.indexing
            val label = if (idx.phase == IndexProgress.Phase.SCANNING && idx.total > 0) {
                stringResource(R.string.quick_win_progress_index, nf.format(idx.processed), nf.format(idx.total))
            } else {
                stringResource(R.string.home_indexing_title)
            }
            label to idx.fraction
        }
        !p.analysisComplete && p.photoCount > 0 ->
            stringResource(R.string.quick_win_progress_duplicates, nf.format(p.photosAnalysed), nf.format(p.photoCount)) to
                (p.photosAnalysed.toFloat() / p.photoCount).coerceIn(0f, 1f)
        else -> return
    }
    Column(Modifier.padding(horizontal = Spacing.xs, vertical = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (fraction != null) {
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
        }
        if (p.stillLooking) {
            Text(
                stringResource(R.string.quick_win_progress_more),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ReviewBar(state: QuickWinUiState, onReview: () -> Unit) {
    BottomActionBar {
        Text(
            stringResource(R.string.smart_selected_summary, formatItemCount(state.selected.size), formatSize(state.selectedBytes)),
            style = MaterialTheme.typography.titleSmall,
        )
        if (state.staged.itemCount > 0) {
            Text(
                stringResource(R.string.quick_win_already_staged, formatItemCount(state.staged.itemCount), formatSize(state.staged.totalBytes)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            stringResource(R.string.quick_win_review_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DestructiveButton(
            text = stringResource(R.string.quick_win_review, formatSize(state.selectedBytes + state.staged.totalBytes)),
            onClick = onReview,
            enabled = state.canReview,
        )
    }
}

@Composable
private fun ResultContent(
    result: FreedResult,
    canShare: Boolean,
    preview: Bitmap?,
    onShare: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 480.dp).padding(horizontal = Spacing.xl, vertical = Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            IconBadge(
                painterResource(R.drawable.ic_check_circle),
                size = 72.dp,
                containerColor = MaterialTheme.appColors.brand.container,
                contentColor = MaterialTheme.appColors.brand.onContainer,
            )
            Text(
                stringResource(R.string.quick_win_result_title),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            AnimatedSizeText(result.bytes, style = MaterialTheme.typography.numberHero, color = MaterialTheme.appColors.brand.color)
            if (result.items > 0) {
                val n = result.items.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                Text(
                    pluralStringResource(R.plurals.quick_win_result_items, n, NumberFormat.getIntegerInstance().format(n)),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
            }
            Text(
                stringResource(R.string.quick_win_result_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (canShare) {
                if (preview != null) {
                    Image(
                        bitmap = preview.asImageBitmap(),
                        contentDescription = stringResource(R.string.share_card_preview_description, formatSize(result.bytes)),
                        modifier = Modifier.fillMaxWidth().widthIn(max = 320.dp).aspectRatio(1f).clip(MaterialTheme.shapes.large),
                    )
                }
                OutlinedButton(onClick = onShare, modifier = Modifier.fillMaxWidth()) {
                    Icon(painterResource(R.drawable.ic_share), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.s))
                    Text(stringResource(R.string.share_card_action), textAlign = TextAlign.Center)
                }
            }
            Spacer(Modifier.height(Spacing.xs))
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.quick_win_continue), textAlign = TextAlign.Center)
            }
        }
    }
}

/** Home's offer: what the two lists hold so far, "Not now" (never again) and the way in. */
@Composable
fun QuickWinCard(
    bytes: Long,
    count: Int,
    stillLooking: Boolean,
    onStart: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Duplicate photos and large videos: the brand accent, tinted like the tool badges.
    val accent = MaterialTheme.appColors.brand
    val onContainer = accent.onContainer
    AppCard(modifier, containerColor = accent.container) {
        Text(stringResource(R.string.quick_win_card_title), style = MaterialTheme.typography.titleMedium, color = onContainer)
        Spacer(Modifier.height(Spacing.s))
        Text(stringResource(R.string.quick_win_card_label), style = MaterialTheme.typography.labelLarge, color = onContainer)
        AnimatedSizeText(bytes, style = MaterialTheme.typography.numberHero, color = accent.color)
        Spacer(Modifier.height(Spacing.xs))
        Text(
            pluralStringResource(R.plurals.quick_win_card_body, count, NumberFormat.getIntegerInstance().format(count)),
            style = MaterialTheme.typography.bodyMedium,
            color = onContainer,
        )
        if (stillLooking) {
            Spacer(Modifier.height(Spacing.s))
            Text(stringResource(R.string.quick_win_card_looking), style = MaterialTheme.typography.bodySmall, color = onContainer)
            Spacer(Modifier.height(Spacing.xs))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
        }
        Spacer(Modifier.height(Spacing.m))
        // Stacked, full width: both labels stay whole at the largest font sizes.
        Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.quick_win_card_start), textAlign = TextAlign.Center)
        }
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.quick_win_card_dismiss), textAlign = TextAlign.Center, color = onContainer)
        }
    }
}
