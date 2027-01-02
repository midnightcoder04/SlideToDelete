package app.slidetodelete.feature.smart

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.analysis.AnalysisProgress
import app.slidetodelete.data.categories.PhotoCategory
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.flavor.FlavorUi
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.access.OriginalMediaAccessEffect
import app.slidetodelete.ui.access.rememberFolderPicker
import app.slidetodelete.ui.components.AnimatedSizeText
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.SteadyText
import app.slidetodelete.ui.components.art.ArtTile
import app.slidetodelete.ui.components.art.art
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors
import app.slidetodelete.ui.theme.numberLarge
import app.slidetodelete.ui.theme.numberMedium
import java.text.NumberFormat

@Composable
fun SmartHubRoute(
    onBack: () -> Unit,
    onNavigate: (Any) -> Unit,
    viewModel: SmartHubViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onResume()
        onPauseOrDispose { }
    }
    val pickFolder = rememberFolderPicker(viewModel::onFolderPicked)
    OriginalMediaAccessEffect(needed = viewModel.needsOriginalAccess(), onResult = viewModel::onOriginalAccessResult)
    SmartHubScreen(
        state = state,
        onBack = onBack,
        onOpenCategory = { category -> onNavigate(AppRoute.SmartResult(SmartCard.CATEGORY.key, category.key)) },
        onOpen = { card ->
            onNavigate(
                when {
                    card == SmartCard.DUPLICATE_FILES -> AppRoute.DuplicateFiles
                    card.nonMedia -> AppRoute.SmartFiles(card.key)
                    else -> AppRoute.SmartResult(card.key)
                },
            )
        },
        onPause = viewModel::pauseAnalysis,
        onResume = viewModel::resumeAnalysis,
        onAgain = viewModel::analyseAgain,
        onPickFolder = pickFolder,
        onAllFiles = { FlavorUi.allFilesRoute?.let(onNavigate) },
        onScan = { card ->
            when (card) {
                SmartCard.EMPTY_FOLDERS -> viewModel.scanEmptyFolders()
                SmartCard.DUPLICATE_FILES -> viewModel.scanDuplicateFiles()
                else -> viewModel.scanDownloads()
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartHubScreen(
    state: SmartHubUiState,
    onBack: () -> Unit,
    onOpen: (SmartCard) -> Unit,
    onOpenCategory: (PhotoCategory) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onAgain: (everything: Boolean) -> Unit,
    onPickFolder: () -> Unit,
    onAllFiles: () -> Unit,
    onScan: (SmartCard) -> Unit,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    if (asking) {
        AnalyseAgainDialog(
            onChoose = { everything ->
                asking = false
                onAgain(everything)
            },
            onDismiss = { asking = false },
        )
    }
    Scaffold(
        contentWindowInsets = AppInsets.content,
        topBar = { AppTopBar(stringResource(R.string.feature_smart_title), onBack = onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = listPadding(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.cardGap),
        ) {
            item(key = "analysis") { AnalysisStatus(state, onPause, onResume, onAgain = { asking = true }, Modifier.animateItem()) }
            items(state.cards, key = { it.card.key }) { card ->
                HubCardView(
                    card = card,
                    analysing = if (card.card == SmartCard.DUPLICATES) state.duplicatesPending else card.card.usesAnalysis && !state.analysisComplete,
                    state = state,
                    onOpen = { onOpen(card.card) },
                    onPickFolder = onPickFolder,
                    onAllFiles = onAllFiles,
                    onScan = { onScan(card.card) },
                    modifier = Modifier.animateItem(),
                )
            }
            item(key = "categories-header") {
                CategoriesHeader(state, Modifier.animateItem())
            }
            if (!state.categoriesUnavailable) {
                items(state.categories, key = { "category-${it.category.key}" }) { row ->
                    CategoryRowView(row, sorting = state.photosCategorised < state.photoCount, onOpen = { onOpenCategory(row.category) }, modifier = Modifier.animateItem())
                }
            }
        }
    }
}

/** Title of the Categories section, what it is (on-device guesses), and how far sorting has got. */
@Composable
private fun CategoriesHeader(state: SmartHubUiState, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(top = Spacing.m)) {
        SectionHeader(stringResource(R.string.smart_categories_title))
        Text(
            stringResource(if (state.categoriesUnavailable) R.string.smart_categories_unavailable else R.string.smart_categories_intro),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One category: what it holds and how much space its photos take at the default confidence. */
@Composable
private fun CategoryRowView(row: CategoryRow, sorting: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val summary = row.summary
    val openable = summary != null && summary.count > 0
    AppCard(modifier.animateContentSize(), onClick = if (openable) onOpen else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtTile(row.category.art(), size = 52.dp)
            Spacer(Modifier.width(Spacing.l))
            Column(Modifier.weight(1f)) {
                Text(stringResource(row.category.titleRes()), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(row.category.bodyRes()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (openable) {
                Spacer(Modifier.width(Spacing.s))
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(Spacing.s))
        when {
            summary == null -> Text(
                stringResource(R.string.smart_card_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            summary.count == 0 -> Text(
                stringResource(if (sorting) R.string.smart_card_checking else R.string.smart_card_nothing),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                itemVerticalAlignment = Alignment.Bottom,
            ) {
                AnimatedSizeText(
                    summary.bytes,
                    style = MaterialTheme.typography.numberMedium,
                    color = MaterialTheme.appColors.category(SmartCard.CATEGORY.category()).color,
                )
                Text(
                    foundCount(summary.count, sorting),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AnalyseAgainDialog(onChoose: (everything: Boolean) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.smart_again_title)) },
        text = { Text(stringResource(R.string.smart_again_body)) },
        confirmButton = { TextButton(onClick = { onChoose(false) }) { Text(stringResource(R.string.smart_again_missed)) } },
        dismissButton = { TextButton(onClick = { onChoose(true) }) { Text(stringResource(R.string.smart_again_everything)) } },
    )
}

/** What the analysis is doing. A tap goes on with it, or offers to analyse again once it is done. */
@Composable
private fun AnalysisStatus(state: SmartHubUiState, onPause: () -> Unit, onResume: () -> Unit, onAgain: () -> Unit, modifier: Modifier = Modifier) {
    val analysis = state.analysis
    val unfinished = state.workPending || analysis.waiting
    val onClick = when {
        analysis.running || state.readingLibrary || !state.loaded -> null
        unfinished -> onResume
        else -> onAgain
    }
    AppCard(modifier.animateContentSize(), onClick = onClick, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val title = when {
                state.readingLibrary -> stringResource(R.string.home_indexing_title)
                analysis.running -> when (analysis.phase) {
                    AnalysisProgress.Phase.VISUAL, AnalysisProgress.Phase.MOTION -> stringResource(R.string.smart_analysis_running)
                    AnalysisProgress.Phase.PARTIAL_HASH, AnalysisProgress.Phase.FULL_HASH -> stringResource(R.string.smart_analysis_hashing)
                    AnalysisProgress.Phase.CATEGORIES -> stringResource(R.string.smart_analysis_categorising)
                    AnalysisProgress.Phase.PREPARING, null -> stringResource(R.string.smart_analysis_preparing)
                }
                analysis.waiting -> stringResource(R.string.smart_analysis_waiting)
                state.loaded && state.photoCount == 0 -> stringResource(R.string.home_media_empty)
                state.loaded && !state.workPending -> stringResource(R.string.smart_analysis_done)
                else -> stringResource(R.string.smart_analysis_preparing)
            }
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .padding(vertical = Spacing.s)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (analysis.running) {
                TextButton(onClick = onPause) { Text(stringResource(R.string.smart_analysis_pause)) }
            } else if (onClick != null) {
                TextButton(onClick = onClick) { Text(stringResource(if (unfinished) R.string.smart_analysis_resume else R.string.smart_analysis_again)) }
            }
        }
        if (analysis.running) {
            Spacer(Modifier.height(Spacing.s))
            val fraction = analysis.fraction
            if (fraction != null) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
                Spacer(Modifier.height(Spacing.xs))
                val nf = NumberFormat.getIntegerInstance()
                val total = nf.format(analysis.total)
                SteadyText(
                    stringResource(R.string.smart_analysis_progress, nf.format(analysis.processed), total),
                    widest = listOf(stringResource(R.string.smart_analysis_progress, total, total)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(
            stringResource(R.string.smart_analysis_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Why a photo the user has in mind may be missing below.
        if (state.photosUnreadable > 0) LeftOutNote(R.plurals.smart_analysis_unreadable, state.photosUnreadable)
        if (state.photosSpared > 0) LeftOutNote(R.plurals.smart_analysis_spared, state.photosSpared)
    }
}

@Composable
private fun LeftOutNote(text: Int, count: Int) {
    Text(
        pluralStringResource(text, count, NumberFormat.getIntegerInstance().format(count)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = Spacing.xs),
    )
}

/** "27 items", or "27 items so far" while there is more to check. How far that is, the card at the top says. */
@Composable
private fun foundCount(count: Int, unfinished: Boolean): String =
    formatItemCount(count).let { if (unfinished) stringResource(R.string.smart_card_so_far, it) else it }

/** One cleanup: what it finds, and the size it found as the headline figure. */
@Composable
private fun HubCardView(
    card: HubCard,
    analysing: Boolean,
    state: SmartHubUiState,
    onOpen: () -> Unit,
    onPickFolder: () -> Unit,
    onAllFiles: () -> Unit,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val openable = !card.needsAccess && card.summary != null
    AppCard(modifier.animateContentSize(), onClick = if (openable) onOpen else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtTile(card.card.art(), size = 52.dp)
            Spacer(Modifier.width(Spacing.l))
            Column(Modifier.weight(1f)) {
                Text(stringResource(card.card.titleRes()), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(card.card.bodyRes()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (openable) {
                Spacer(Modifier.width(Spacing.s))
                Icon(
                    painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(Spacing.m))
        val summary = card.summary
        when {
            card.needsAccess && (card.card == SmartCard.DOWNLOADS || card.card == SmartCard.DUPLICATE_FILES) -> {
                Text(stringResource(R.string.smart_card_needs_folder), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(R.string.files_picker_limits),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Spacing.s))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    FilledTonalButton(onClick = onPickFolder) { Text(stringResource(R.string.smart_choose_folder)) }
                    if (state.allFilesSupported) FlavorUi.AllFilesPrompt(onAllFiles)
                }
            }
            // Only reachable where all-files access exists (the card is hidden in `play`).
            card.needsAccess -> FlavorUi.AllFilesPrompt(onAllFiles)
            card.scanning -> {
                Text(stringResource(R.string.smart_card_scanning), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(Spacing.xs))
                LinearProgressIndicator(Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
            }
            summary == null && card.card.nonMedia -> FilledTonalButton(onClick = onScan) { Text(stringResource(R.string.smart_card_scan)) }
            summary == null -> Text(
                stringResource(R.string.smart_card_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            summary.count == 0 -> Text(
                stringResource(if (analysing) R.string.smart_card_checking else R.string.smart_card_nothing),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> Column {
                AnimatedSizeText(
                    summary.bytes,
                    style = MaterialTheme.typography.numberLarge,
                    color = MaterialTheme.appColors.category(card.card.category()).color,
                )
                Text(
                    foundCount(summary.count, analysing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
