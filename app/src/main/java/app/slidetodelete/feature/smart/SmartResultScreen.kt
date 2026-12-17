package app.slidetodelete.feature.smart

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.smart.AgePreset
import app.slidetodelete.data.smart.ChatDirection
import app.slidetodelete.data.smart.ChatMediaType
import app.slidetodelete.data.smart.DuplicateGroup
import app.slidetodelete.data.smart.SimilarGroup
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.util.DurationFormat
import coil3.compose.AsyncImage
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
                        resources.getQuantityString(R.plurals.smart_staged_done, event.count, nf.format(event.count)),
                        actionLabel = resources.getString(R.string.smart_go_review),
                    )
                    if (result == SnackbarResult.ActionPerformed) navigate(AppRoute.Review)
                }
                is SmartEvent.Kept -> snackbar.showSnackbar(resources.getQuantityString(R.plurals.smart_kept_done, event.count, nf.format(event.count)))
                SmartEvent.NothingSelected -> snackbar.showSnackbar(resources.getString(R.string.smart_nothing_selected))
            }
        }
    }
    SmartResultScreen(state, snackbar, onBack, viewModel)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SmartResultScreen(
    state: SmartResultUiState,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    vm: SmartResultViewModel,
) {
    var compareKey by rememberSaveable { mutableStateOf<Long?>(null) }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(state.card.titleRes())) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (!state.isEmpty && !state.loading) {
                        val all = state.selected.size >= state.selectableCount
                        TextButton(onClick = if (all) vm::clearSelection else vm::selectAll, enabled = !state.busy) {
                            Text(stringResource(if (all) R.string.review_select_none else R.string.review_select_all))
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!state.isEmpty && !state.loading) {
                SmartActionBar(
                    selectedCount = state.selected.size,
                    selectedBytes = state.selectedBytes,
                    busy = state.busy,
                    onStage = vm::stageSelected,
                    onKeep = vm::keepSelected,
                    onBrowse = vm::openInBrowse,
                    onSwipe = vm::swipeThese,
                )
            }
        },
    ) { padding ->
        if (state.loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 104.dp),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 12.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            header("progress") { AnalysisNote(state) }
            header("controls") { Controls(state, vm) }
            if (state.isEmpty) {
                header("empty") {
                    Text(
                        stringResource(R.string.smart_empty_result),
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                    )
                }
            }
            when (state.card) {
                SmartCard.DUPLICATES -> state.duplicates.forEach { duplicateGroup(it, state, vm) }
                SmartCard.SIMILAR -> state.similar.forEach { group -> similarGroup(group, state, vm, onCompare = { compareKey = group.key }) }
                else -> items(state.items, key = { it.item.id }) { listed ->
                    val item = listed.item
                    MediaTile(
                        item = item.item,
                        selected = item.id in state.selected,
                        onClick = { vm.toggle(item.id) },
                        enabled = !state.busy,
                        caption = caption(state.card, listed),
                    )
                }
            }
        }
    }
    val compared = compareKey?.let { key -> state.similar.firstOrNull { it.key == key } }
    if (compared != null) {
        CompareDialog(compared, state.selected, onToggle = vm::toggle, onDismiss = { compareKey = null })
    }
    // The group can disappear (all of it staged elsewhere); close the dialog then.
    LaunchedEffect(compared == null, state.loading) {
        if (compared == null && !state.loading) compareKey = null
    }
}

private fun LazyGridScope.header(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

@Composable
private fun caption(card: SmartCard, listed: ListedItem): String? {
    val score = listed.score
    return when {
        card == SmartCard.BLURRY && score != null -> stringResource(R.string.smart_sharpness, score.roundToInt().toString())
        card == SmartCard.LONG_VIDEOS -> listed.item.item.durationMillis?.let { DurationFormat.format(it) + " · " + formatSize(listed.item.item.sizeBytes) }
        else -> null
    }
}

@Composable
private fun AnalysisNote(state: SmartResultUiState) {
    if (!state.card.usesAnalysis || state.analysisComplete) return
    val nf = NumberFormat.getIntegerInstance()
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(
            stringResource(R.string.smart_analysis_partial, nf.format(state.photosAnalyzed), nf.format(state.photoCount)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.photoCount > 0) {
            LinearProgressIndicator(progress = { state.photosAnalyzed.toFloat() / state.photoCount }, modifier = Modifier.fillMaxWidth())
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
    Column(Modifier.fillMaxWidth()) {
        when (state.card) {
            SmartCard.DUPLICATES -> {
                Hint(stringResource(R.string.smart_duplicates_hint))
                if (state.duplicatesUnverifiable > 0) {
                    Text(
                        pluralStringResource(R.plurals.smart_duplicates_unverifiable, state.duplicatesUnverifiable, formatItemCount(state.duplicatesUnverifiable)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
                val extras = state.allDuplicateExtras
                if (extras.isNotEmpty()) {
                    Button(onClick = vm::stageAllDuplicates, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.smart_stage_all_duplicates, formatItemCount(extras.size), formatSize(extras.sumOf { it.item.sizeBytes })))
                    }
                }
            }
            SmartCard.SIMILAR -> {
                Hint(stringResource(R.string.smart_similar_hint))
                if (state.similar.isNotEmpty()) {
                    OutlinedButton(onClick = vm::keepBestOnlyEverywhere, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.smart_keep_best_all))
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
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    Text(stringResource(R.string.smart_sensitivity_more), style = MaterialTheme.typography.labelSmall)
                }
                Text(
                    "${formatItemCount(state.items.size)} · ${formatSize(state.items.sumOf { it.item.item.sizeBytes })}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            SmartCard.SCREENSHOTS, SmartCard.SCREEN_RECORDINGS -> {
                ChipRow(AgePreset.entries, selected = { it == state.agePreset }, label = { stringResource(it.labelRes()) }, onClick = vm::setAgePreset)
                Text(
                    "${formatItemCount(state.items.size)} · ${formatSize(state.items.sumOf { it.item.item.sizeBytes })}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            SmartCard.CHAT_MEDIA -> ChatControls(state, vm)
            SmartCard.LARGE_VIDEOS, SmartCard.LONG_VIDEOS -> {
                Hint(stringResource(R.string.smart_compress_hint))
                OutlinedButton(onClick = vm::compressSelectedOrAll, enabled = !state.busy && state.items.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (state.selected.isEmpty()) {
                            stringResource(R.string.smart_compress_all, formatItemCount(state.items.size))
                        } else {
                            stringResource(R.string.smart_compress_selected, formatItemCount(state.selected.size))
                        },
                    )
                }
            }
            SmartCard.DOWNLOADS, SmartCard.EMPTY_FOLDERS -> Unit
        }
        Hint(stringResource(R.string.smart_review_hint))
    }
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: (T) -> Boolean, label: @Composable (T) -> String, onClick: (T) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options) { option ->
            FilterChip(selected = selected(option), onClick = { onClick(option) }, label = { Text(label(option)) })
        }
    }
}

@Composable
private fun ChatControls(state: SmartResultUiState, vm: SmartResultViewModel) {
    val filter = state.chatFilter
    Column {
        state.chatBreakdown.forEach { row ->
            Text(
                stringResource(R.string.smart_chat_breakdown_row, stringResource(row.app.labelRes()), formatItemCount(row.count), formatSize(row.bytes)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        ChipRow(
            listOf(null) + state.chatBreakdown.map { it.app },
            selected = { it == filter.app },
            label = { app -> if (app == null) stringResource(R.string.smart_chat_all_apps) else stringResource(app.labelRes()) },
            onClick = { vm.setChatFilter(filter.copy(app = it)) },
        )
        ChipRow(
            listOf(null) + ChatMediaType.entries,
            selected = { it == filter.type },
            label = { type -> if (type == null) stringResource(R.string.smart_chat_all_types) else stringResource(type.labelRes()) },
            onClick = { vm.setChatFilter(filter.copy(type = it)) },
        )
        ChipRow(
            listOf(ChatDirection.SENT, ChatDirection.RECEIVED),
            selected = { it == filter.direction },
            label = { d -> stringResource(if (d == ChatDirection.SENT) R.string.smart_chat_sent else R.string.smart_chat_received) },
            onClick = { d -> vm.setChatFilter(filter.copy(direction = if (filter.direction == d) null else d)) },
        )
        Text(
            "${formatItemCount(state.items.size)} · ${formatSize(state.items.sumOf { it.item.item.sizeBytes })}",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private fun LazyGridScope.duplicateGroup(group: DuplicateGroup, state: SmartResultUiState, vm: SmartResultViewModel) {
    val keeper = state.keepers[group.hash] ?: group.defaultKeeperId
    header("dup-h-${group.hash}") {
        Text(
            stringResource(R.string.smart_duplicate_group, formatItemCount(group.items.size), formatSize(group.items.first().item.sizeBytes)),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
        )
    }
    items(group.items, key = { "dup-${group.hash}-${it.id}" }) { member ->
        MediaTile(
            item = member.item,
            selected = member.id in state.selected,
            onClick = { vm.toggle(member.id) },
            enabled = !state.busy,
            badge = when {
                member.id == keeper -> stringResource(R.string.smart_badge_keep)
                member.isKept -> stringResource(R.string.smart_badge_kept)
                else -> null
            },
            caption = member.item.relativePath ?: member.item.displayName,
            onSetKeeper = { vm.setKeeper(group, member.id) },
            isKeeper = member.id == keeper,
        )
    }
}

private fun LazyGridScope.similarGroup(group: SimilarGroup, state: SmartResultUiState, vm: SmartResultViewModel, onCompare: () -> Unit) {
    header("sim-h-${group.key}") {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.smart_similar_group, formatItemCount(group.items.size)),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onCompare) { Text(stringResource(R.string.smart_compare)) }
            TextButton(onClick = { vm.keepBestOnly(group) }, enabled = !state.busy) { Text(stringResource(R.string.smart_keep_best)) }
        }
    }
    items(group.items, key = { "sim-${group.key}-${it.id}" }) { member ->
        MediaTile(
            item = member.item,
            selected = member.id in state.selected,
            onClick = { vm.toggle(member.id) },
            enabled = !state.busy,
            badge = when {
                member.id == group.bestId -> stringResource(R.string.smart_badge_best)
                member.isKept -> stringResource(R.string.smart_badge_kept)
                else -> null
            },
        )
    }
}

/** Full-screen pager over one similar group: swipe between shots and mark each to keep or stage. */
@Composable
private fun CompareDialog(group: SimilarGroup, selected: Set<Long>, onToggle: (Long) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val pager = rememberPagerState { group.items.size }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                AsyncImage(
                    model = group.items[page].item.uri,
                    contentDescription = group.items[page].item.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            val member = group.items[pager.currentPage.coerceIn(0, group.items.lastIndex)]
            val staged = member.id in selected
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_close), tint = Color.White)
                }
                Text(
                    stringResource(R.string.smart_compare_position, pager.currentPage + 1, group.items.size),
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                if (member.id == group.bestId) {
                    Text(stringResource(R.string.smart_badge_best), color = MaterialTheme.colorScheme.primaryContainer)
                }
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.6f))
                    .navigationBarsPadding().padding(16.dp),
            ) {
                val sharpness = group.sharpness[member.id]
                Text(
                    listOfNotNull(
                        formatSize(member.item.sizeBytes),
                        sharpness?.let { stringResource(R.string.smart_sharpness, it.roundToInt().toString()) },
                    ).joinToString(" · "),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(if (staged) R.string.smart_compare_delete else R.string.smart_compare_keep),
                    color = if (staged) MaterialTheme.colorScheme.error else Color.White,
                    style = MaterialTheme.typography.titleMedium,
                )
                Button(
                    onClick = { onToggle(member.id) },
                    enabled = !member.isKept || staged,
                    modifier = Modifier.fillMaxWidth(),
                    colors = if (staged) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(if (staged) R.string.smart_compare_toggle_keep else R.string.smart_compare_toggle_delete))
                }
            }
        }
    }
}
