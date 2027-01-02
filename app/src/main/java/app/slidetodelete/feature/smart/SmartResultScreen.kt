package app.slidetodelete.feature.smart

import androidx.compose.animation.AnimatedVisibility
import app.slidetodelete.ui.components.stagedMessage
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.smart.AgePreset
import app.slidetodelete.data.smart.ChatDirection
import app.slidetodelete.data.smart.ChatMediaType
import app.slidetodelete.data.smart.CleanupGroup
import app.slidetodelete.data.smart.GroupQueue
import app.slidetodelete.feature.swipe.FullScreenViewer
import app.slidetodelete.feature.swipe.ViewerSelection
import app.slidetodelete.ui.components.TileBounds
import app.slidetodelete.ui.components.TopBarAction
import app.slidetodelete.data.smart.DuplicateGroup
import app.slidetodelete.data.smart.SimilarGroup
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.BottomActionBar
import app.slidetodelete.ui.components.SelectionTone
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.CenteredMessage
import app.slidetodelete.ui.components.ChipRow
import app.slidetodelete.ui.components.ContentPhase
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.PhaseContent
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors
import app.slidetodelete.ui.theme.numberMedium
import app.slidetodelete.util.DurationFormat
import java.text.NumberFormat
import kotlin.math.roundToInt

@Composable
fun SmartResultRoute(
    onBack: () -> Unit,
    onNavigate: (Any) -> Unit,
    viewModel: SmartResultViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val navigate by rememberUpdatedState(onNavigate)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val nf = NumberFormat.getIntegerInstance()
            when (event) {
                is SmartEvent.Navigate -> navigate(event.route)
                is SmartEvent.Staged -> {
                    val result = snackbar.showSnackbar(
                        stagedMessage(resources, R.plurals.smart_staged_done, event.outcome),
                        actionLabel = resources.getString(R.string.smart_go_review).takeIf { event.outcome.staged > 0 },
                    )
                    if (result == SnackbarResult.ActionPerformed) navigate(AppRoute.Review)
                }
                is SmartEvent.Kept -> snackbar.showSnackbar(resources.getQuantityString(R.plurals.smart_kept_done, event.count, nf.format(event.count)))
                SmartEvent.OneCopyStays -> snackbar.showSnackbar(resources.getString(R.string.group_one_stays))
                SmartEvent.NothingSelected -> snackbar.showSnackbar(resources.getString(R.string.smart_nothing_selected))
            }
        }
    }
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    SmartResultScreen(state, queue, snackbar, onBack, onReview = { navigate(AppRoute.Review) }, viewModel)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SmartResultScreen(
    state: SmartResultUiState,
    queue: GroupQueue,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onReview: () -> Unit,
    vm: SmartResultViewModel,
) {
    val grouped = state.card == SmartCard.DUPLICATES || state.card == SmartCard.SIMILAR
    var listed by rememberSaveable { mutableStateOf(false) }
    // With nothing found (yet), the list has the words for it and how far the analysis is.
    val oneByOne = grouped && !listed && queue.total > 0
    var compareKey by rememberSaveable { mutableStateOf<String?>(null) }
    var previewId by rememberSaveable { mutableStateOf<Long?>(null) }
    // The photo shown large, and the group it is in where there are groups.
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    var openGroup by rememberSaveable { mutableStateOf<String?>(null) }
    val open: (Long, String?) -> Unit = { id, group ->
        openGroup = group
        openId = id
    }
    val bounds = remember { TileBounds() }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = AppInsets.content,
        topBar = {
            AppTopBar(
                title = stringResource(state.category?.titleRes() ?: state.card.titleRes()),
                onBack = onBack,
                actions = {
                    if (grouped && queue.total > 0) {
                        TopBarAction(
                            icon = if (listed) R.drawable.ic_view_list else R.drawable.ic_grid_view,
                            label = stringResource(if (listed) R.string.group_view_one else R.string.group_view_all),
                            onClick = { listed = !listed },
                        )
                    }
                    if (!oneByOne && !state.isEmpty && !state.loading) {
                        val all = state.selected.size >= state.selectableCount
                        TextButton(onClick = if (all) vm::clearSelection else vm::selectAll, enabled = !state.busy) {
                            Text(stringResource(if (all) R.string.review_select_none else R.string.review_select_all))
                        }
                    }
                },
            )
        },
        bottomBar = {
            val group = queue.current
            if (oneByOne) {
                if (group != null) {
                    GroupActions(
                        group = group,
                        marks = queue.marksOf(group),
                        onDelete = { vm.deleteMarked(group) },
                        onKeepAll = { vm.keepAll(group) },
                        onSkip = { vm.skip(group) },
                        onCompare = { compareKey = group.key },
                    )
                }
                return@Scaffold
            }
            AnimatedVisibility(
                visible = !state.isEmpty && !state.loading,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                if (state.card == SmartCard.MOTION_PHOTOS) {
                    MotionActionBar(state, vm)
                } else {
                    SmartActionBar(
                        selectedCount = state.selected.size,
                        selectedBytes = state.selectedBytes,
                        busy = state.busy,
                        onStage = vm::stageSelected,
                        onKeep = vm::keepSelected,
                        onBrowse = vm::openInBrowse,
                        onSwipe = vm::swipeThese,
                        onMove = vm::moveSelected,
                    )
                }
            }
        },
    ) { padding ->
        PhaseContent(
            phase = if (state.loading) ContentPhase.LOADING else ContentPhase.CONTENT,
            modifier = Modifier.fillMaxSize(),
            loading = { LoadingState(Modifier.padding(padding)) },
        ) {
            if (oneByOne) {
                GroupReview(
                    queue = queue,
                    bounds = bounds,
                    padding = padding,
                    onOpen = { group, item -> open(item.id, group.key) },
                    onToggle = { group, item -> vm.toggleMark(group, item.id) },
                    onUndo = vm::undoStep,
                    onSkippedAgain = vm::showSkippedAgain,
                    onReview = onReview,
                )
                return@PhaseContent
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 104.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = listPadding(padding, horizontal = Spacing.m, top = Spacing.xs, bottom = Spacing.m),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                header("progress") { AnalysisNote(state) }
                header("controls") { Controls(state, vm) }
                if (state.isEmpty) {
                    header("empty") {
                        // Controls stay above (a filter can empty the list), so this is a message, not a full-screen state.
                        val checking = state.card.usesAnalysis && !state.analysisComplete
                        CenteredMessage(stringResource(if (checking) R.string.smart_empty_checking else R.string.smart_empty_result), Modifier.padding(vertical = Spacing.xl))
                    }
                }
                when (state.card) {
                    SmartCard.DUPLICATES -> state.duplicates.forEach { duplicateGroup(it, state, vm, bounds, open, onCompare = { compareKey = it.hash }) }
                    SmartCard.SIMILAR -> state.similar.forEach { group -> similarGroup(group, state, vm, bounds, open, onCompare = { compareKey = group.key.toString() }) }
                    else -> items(state.items, key = { it.item.id }) { listed ->
                        val item = listed.item
                        val motion = state.card == SmartCard.MOTION_PHOTOS
                        MediaTile(
                            item = item.item,
                            selected = item.id in state.selected,
                            onOpen = { open(item.id, null) },
                            onToggle = { vm.toggle(item.id) },
                            bounds = bounds,
                            enabled = !state.busy,
                            caption = caption(state.card, listed),
                            // Selecting a motion photo means "keep only the photo", not "delete".
                            tone = if (motion) SelectionTone.NEUTRAL else SelectionTone.DESTRUCTIVE,
                            onPreview = if (motion) ({ previewId = item.id }) else null,
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }
    val previewed = previewId?.let { id -> state.items.firstOrNull { it.item.id == id } }
    if (previewed != null) {
        MotionClipDialog(previewed.item.item, previewed.score?.toLong() ?: 0L, onDismiss = { previewId = null })
    }
    val compared = compareKey?.let { groupOf(it, state, queue.current.takeIf { oneByOne }) }
    if (compared != null) {
        CompareScreen(
            group = compared,
            onDone = { losers ->
                compareKey = null
                if (oneByOne) vm.setMarks(compared, losers) else vm.applyComparison(compared, losers)
            },
            onDismiss = { compareKey = null },
        )
    }
    val inGroup = openGroup?.let { groupOf(it, state, queue.current.takeIf { oneByOne }) }
    val shown = if (openGroup != null) inGroup?.items.orEmpty() else state.items.map { it.item }
    openId?.let { id ->
        val motion = state.card == SmartCard.MOTION_PHOTOS
        FullScreenViewer(
            items = remember(shown) { shown.map { it.item } },
            startId = id,
            onDismiss = { openId = null },
            selection = ViewerSelection(
                isSelected = { item -> if (oneByOne && inGroup != null) item.id in queue.marksOf(inGroup) else item.id in state.selected },
                // The copy that stays, and kept or protected ones, can't be marked here either.
                canSelect = { item ->
                    if (oneByOne && inGroup != null) {
                        inGroup.toggled(queue.marksOf(inGroup), item.id) != null
                    } else {
                        item.id !in state.keepers.values && shown.none { it.id == item.id && it.isSpared }
                    }
                },
                onToggle = { item -> if (oneByOne && inGroup != null) vm.toggleMark(inGroup, item.id) else vm.toggle(item.id) },
                selectedLabel = if (motion) R.string.viewer_selected else R.string.viewer_marked_delete,
                unselectedLabel = if (motion) R.string.viewer_select else R.string.viewer_mark_delete,
                tone = if (motion) SelectionTone.NEUTRAL else SelectionTone.DESTRUCTIVE,
            ),
            bounds = bounds,
        )
    }
    // The group can disappear (all of it staged elsewhere); close the dialog then.
    LaunchedEffect(compared == null, state.loading) {
        if (compared == null && !state.loading) compareKey = null
    }
}

/** The group with [key]: the one on screen, or one of the list of all groups. */
private fun groupOf(key: String, state: SmartResultUiState, current: CleanupGroup?): CleanupGroup? =
    current?.takeIf { it.key == key }
        ?: state.duplicates.firstOrNull { it.hash == key }?.let { CleanupGroup.of(it, state.keepers[key] ?: it.defaultKeeperId) }
        ?: state.similar.firstOrNull { it.key.toString() == key }?.let(CleanupGroup::of)

private fun LazyGridScope.header(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

@Composable
private fun caption(card: SmartCard, listed: ListedItem): String? {
    val score = listed.score
    return when {
        card == SmartCard.BLURRY && score != null -> stringResource(R.string.smart_sharpness, score.roundToInt().toString())
        card == SmartCard.LONG_VIDEOS -> listed.item.item.durationMillis?.let { DurationFormat.format(it) + " · " + formatSize(listed.item.item.sizeBytes) }
        card == SmartCard.MOTION_PHOTOS && score != null -> stringResource(R.string.smart_motion_saves, formatSize(score.toLong()))
        else -> null
    }
}

@Composable
private fun AnalysisNote(state: SmartResultUiState) {
    if (!state.card.usesAnalysis || state.analysisComplete || state.card == SmartCard.DUPLICATES) return
    val nf = NumberFormat.getIntegerInstance()
    Column(Modifier.padding(vertical = Spacing.xs)) {
        Text(
            stringResource(R.string.smart_analysis_partial, nf.format(state.photosAnalyzed), nf.format(state.photoCount)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.photoCount > 0) {
            LinearProgressIndicator(
                progress = { state.photosAnalyzed.toFloat() / state.photoCount },
                modifier = Modifier.fillMaxWidth(),
                strokeCap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Controls(state: SmartResultUiState, vm: SmartResultViewModel) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        when (state.card) {
            SmartCard.DUPLICATES -> {
                Hint(stringResource(R.string.smart_duplicates_hint))
                if (state.duplicatesUnverifiable > 0) {
                    Text(
                        pluralStringResource(R.plurals.smart_duplicates_unverifiable, state.duplicatesUnverifiable, formatItemCount(state.duplicatesUnverifiable)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.appColors.destructive,
                        modifier = Modifier.padding(vertical = Spacing.xs),
                    )
                }
                val extras = state.allDuplicateExtras
                if (extras.isNotEmpty()) {
                    DestructiveButton(
                        text = stringResource(R.string.smart_stage_all_duplicates, formatItemCount(extras.size), formatSize(extras.sumOf { it.item.sizeBytes })),
                        onClick = vm::stageAllDuplicates,
                        enabled = !state.busy,
                    )
                }
            }
            SmartCard.SIMILAR -> {
                Hint(stringResource(R.string.smart_similar_hint))
                val extras = state.allSimilarExtras
                if (extras.isNotEmpty()) {
                    DestructiveButton(
                        text = stringResource(R.string.smart_stage_all_similar, formatItemCount(extras.size), formatSize(extras.sumOf { it.item.sizeBytes })),
                        onClick = { vm.stageAllButBest() },
                        enabled = !state.busy,
                    )
                    OutlinedButton(onClick = vm::selectAllButBest, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.smart_select_all_but_best), textAlign = TextAlign.Center)
                    }
                }
            }
            SmartCard.BLURRY, SmartCard.DARK -> {
                Hint(stringResource(if (state.card == SmartCard.BLURRY) R.string.smart_blurry_hint else R.string.smart_dark_hint))
                Text(stringResource(R.string.smart_sensitivity), style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.smart_sensitivity_less), style = MaterialTheme.typography.labelSmall)
                    val sliderState = remember { SliderState(value = state.sensitivity) }
                    Slider(
                        state = sliderState,
                        onValueChange = { value ->
                            sliderState.value = value
                            vm.setSensitivity(value)
                        },
                        modifier = Modifier.weight(1f).padding(horizontal = Spacing.s),
                    )
                    Text(stringResource(R.string.smart_sensitivity_more), style = MaterialTheme.typography.labelSmall)
                }
                ResultTotal(state)
            }
            SmartCard.SCREENSHOTS, SmartCard.SCREEN_RECORDINGS -> {
                ChipRow(AgePreset.entries, selected = state.agePreset, onSelect = vm::setAgePreset, label = { stringResource(it.labelRes()) })
                ResultTotal(state)
            }
            SmartCard.CHAT_MEDIA -> ChatControls(state, vm)
            SmartCard.MOTION_PHOTOS -> {
                Hint(stringResource(R.string.smart_motion_hint))
                if (state.motionUnsupported > 0) {
                    Hint(pluralStringResource(R.plurals.smart_motion_unsupported, state.motionUnsupported, formatItemCount(state.motionUnsupported)))
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        formatSize(state.clipBytes),
                        style = MaterialTheme.typography.numberMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(Spacing.s))
                    Text(
                        formatItemCount(state.items.size),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            SmartCard.LARGE_VIDEOS, SmartCard.LONG_VIDEOS -> {
                OutlinedButton(onClick = vm::trimSelected, enabled = !state.busy && state.selected.size == 1, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.smart_trim_selected), textAlign = TextAlign.Center)
                }
                if (state.selected.size != 1) Hint(stringResource(R.string.smart_trim_select_one))
                Hint(stringResource(R.string.smart_compress_hint))
                OutlinedButton(onClick = vm::compressSelectedOrAll, enabled = !state.busy && state.items.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (state.selected.isEmpty()) {
                            stringResource(R.string.smart_compress_all, formatItemCount(state.items.size))
                        } else {
                            stringResource(R.string.smart_compress_selected, formatItemCount(state.selected.size))
                        },
                        textAlign = TextAlign.Center,
                    )
                }
            }
            SmartCard.CATEGORY -> CategoryControls(state, vm)
            SmartCard.DOWNLOADS, SmartCard.EMPTY_FOLDERS, SmartCard.DUPLICATE_FILES -> Unit
        }
        if (state.card != SmartCard.MOTION_PHOTOS) Hint(stringResource(R.string.smart_review_hint))
    }
}

/**
 * A photo category: an honest note (guesses made on the phone, nothing pre-selected), the confidence slider, the total,
 * and compressing as an alternative to deleting.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryControls(state: SmartResultUiState, vm: SmartResultViewModel) {
    state.category?.let { Hint(stringResource(it.bodyRes())) }
    Hint(stringResource(R.string.smart_category_hint))
    Text(stringResource(R.string.smart_category_confidence), style = MaterialTheme.typography.labelLarge)
    // Labels above the slider rather than beside it, so the track keeps its width at large font sizes.
    Row(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.smart_category_surer), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        Text(
            stringResource(R.string.smart_category_wider),
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
    val sliderState = remember { SliderState(value = state.categoryPosition) }
    Slider(
        state = sliderState,
        onValueChange = { value ->
            sliderState.value = value
            vm.setCategoryPosition(value)
        },
        modifier = Modifier.fillMaxWidth(),
    )
    ResultTotal(state)
    Hint(stringResource(R.string.smart_compress_photos_hint))
    OutlinedButton(onClick = vm::compressSelectedOrAll, enabled = !state.busy && state.items.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
        Text(
            if (state.selected.isEmpty()) {
                stringResource(R.string.smart_compress_all, formatItemCount(state.items.size))
            } else {
                stringResource(R.string.smart_compress_selected, formatItemCount(state.selected.size))
            },
            textAlign = TextAlign.Center,
        )
    }
}

/** Motion photos: one primary action, making stills of the selection (or everything shown). */
@Composable
private fun MotionActionBar(state: SmartResultUiState, vm: SmartResultViewModel) {
    BottomActionBar {
        Button(onClick = vm::makeStills, enabled = !state.busy && state.items.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Text(
                if (state.selected.isEmpty()) {
                    stringResource(R.string.smart_motion_make_all, formatItemCount(state.items.size), formatSize(state.clipBytes))
                } else {
                    stringResource(R.string.smart_motion_make_selected, formatItemCount(state.selected.size), formatSize(state.selectedBytes))
                },
                textAlign = TextAlign.Center,
            )
        }
        TextButton(onClick = vm::openInBrowse, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.smart_open_browse))
        }
    }
}

/** Count and size of what the current filter shows, as the headline of the controls. */
@Composable
private fun ResultTotal(state: SmartResultUiState) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            formatSize(state.items.sumOf { it.item.item.sizeBytes }),
            style = MaterialTheme.typography.numberMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(Spacing.s))
        Text(
            formatItemCount(state.items.size),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChatControls(state: SmartResultUiState, vm: SmartResultViewModel) {
    val filter = state.chatFilter
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        state.chatBreakdown.forEach { row ->
            Text(
                stringResource(R.string.smart_chat_breakdown_row, stringResource(row.app.labelRes()), formatItemCount(row.count), formatSize(row.bytes)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        ChipRow(
            options = listOf(null) + state.chatBreakdown.map { it.app },
            selected = filter.app,
            onSelect = { vm.setChatFilter(filter.copy(app = it)) },
            label = { app -> if (app == null) stringResource(R.string.smart_chat_all_apps) else stringResource(app.labelRes()) },
        )
        ChipRow(
            options = listOf(null) + ChatMediaType.entries,
            selected = filter.type,
            onSelect = { vm.setChatFilter(filter.copy(type = it)) },
            label = { type -> if (type == null) stringResource(R.string.smart_chat_all_types) else stringResource(type.labelRes()) },
        )
        // Tapping the selected direction again clears it (both directions).
        ChipRow(
            options = listOf(ChatDirection.SENT, ChatDirection.RECEIVED),
            selected = filter.direction,
            onSelect = { d -> vm.setChatFilter(filter.copy(direction = if (filter.direction == d) null else d)) },
            label = { d -> stringResource(if (d == ChatDirection.SENT) R.string.smart_chat_sent else R.string.smart_chat_received) },
        )
        ResultTotal(state)
    }
}

private fun LazyGridScope.duplicateGroup(
    group: DuplicateGroup,
    state: SmartResultUiState,
    vm: SmartResultViewModel,
    bounds: TileBounds,
    onOpen: (Long, String?) -> Unit,
    onCompare: () -> Unit,
) {
    val keeper = state.keepers[group.hash] ?: group.defaultKeeperId
    header("dup-h-${group.hash}") {
        SectionHeader(
            stringResource(R.string.smart_duplicate_group, formatItemCount(group.items.size), formatSize(group.items.first().item.sizeBytes)),
            modifier = Modifier.padding(horizontal = Spacing.xs),
            action = { TextButton(onClick = onCompare) { Text(stringResource(R.string.smart_compare)) } },
        )
    }
    items(group.items, key = { "dup-${group.hash}-${it.id}" }) { member ->
        MediaTile(
            item = member.item,
            selected = member.id in state.selected,
            onOpen = { onOpen(member.id, group.hash) },
            onToggle = { vm.toggle(member.id) },
            bounds = bounds,
            enabled = !state.busy,
            badge = when {
                member.id == keeper -> stringResource(R.string.smart_badge_keep)
                member.isKept -> stringResource(R.string.smart_badge_kept)
                else -> null
            },
            isProtected = member.isProtected,
            caption = member.item.relativePath ?: member.item.displayName,
            onSetKeeper = { vm.setKeeper(group, member.id) },
            isKeeper = member.id == keeper,
            modifier = Modifier.animateItem(),
        )
    }
}

private fun LazyGridScope.similarGroup(
    group: SimilarGroup,
    state: SmartResultUiState,
    vm: SmartResultViewModel,
    bounds: TileBounds,
    onOpen: (Long, String?) -> Unit,
    onCompare: () -> Unit,
) {
    header("sim-h-${group.key}") {
        // Title, then the group's actions on their own line so neither squeezes the other at large font sizes.
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.xs)) {
            SectionHeader(stringResource(R.string.smart_similar_group, formatItemCount(group.items.size)))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                TextButton(onClick = onCompare) { Text(stringResource(R.string.smart_compare)) }
                val others = group.allButBest().size
                if (others > 0) {
                    TextButton(
                        onClick = { vm.stageAllButBest(group) },
                        enabled = !state.busy,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.appColors.destructive),
                    ) { Text(pluralStringResource(R.plurals.smart_stage_others, others, NumberFormat.getIntegerInstance().format(others))) }
                }
            }
        }
    }
    items(group.items, key = { "sim-${group.key}-${it.id}" }) { member ->
        MediaTile(
            item = member.item,
            selected = member.id in state.selected,
            onOpen = { onOpen(member.id, group.key.toString()) },
            onToggle = { vm.toggle(member.id) },
            bounds = bounds,
            enabled = !state.busy,
            badge = when {
                member.id == group.bestId -> stringResource(R.string.smart_badge_best)
                member.isKept -> stringResource(R.string.smart_badge_kept)
                else -> null
            },
            isProtected = member.isProtected,
            modifier = Modifier.animateItem(),
        )
    }
}
