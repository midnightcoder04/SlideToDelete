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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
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
    onPickFolder: () -> Unit,
    onAllFiles: () -> Unit,
    onScan: (SmartCard) -> Unit,
) {
    Scaffold(
        contentWindowInsets = AppInsets.content,
        topBar = { AppTopBar(stringResource(R.string.feature_smart_title), onBack = onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = listPadding(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.cardGap),
        ) {
            item(key = "analysis") { AnalysisStatus(state, onPause, onResume, Modifier.animateItem()) }
            items(state.cards, key = { it.card.key }) { card ->
                HubCardView(
                    card = card,
                    analysing = card.card.usesAnalysis && !state.analysisComplete,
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
                    CategoryRowView(row, onOpen = { onOpenCategory(row.category) }, modifier = Modifier.animateItem())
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
        if (!state.categoriesUnavailable && state.loaded && state.photosCategorised < state.photoCount) {
            Spacer(Modifier.height(Spacing.xs))
            val nf = NumberFormat.getIntegerInstance()
            Text(
                stringResource(R.string.smart_categories_progress, nf.format(state.photosCategorised), nf.format(state.photoCount)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LinearProgressIndicator(
                progress = { if (state.photoCount > 0) state.photosCategorised.toFloat() / state.photoCount else 0f },
                modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs),
                strokeCap = StrokeCap.Round,
            )
        }
    }
}

/** One category: what it holds and how much space its photos take at the default confidence. */
@Composable
private fun CategoryRowView(row: CategoryRow, onOpen: () -> Unit, modifier: Modifier = Modifier) {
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
                stringResource(R.string.smart_card_nothing),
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
                    formatItemCount(summary.count),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AnalysisStatus(state: SmartHubUiState, onPause: () -> Unit, onResume: () -> Unit, modifier: Modifier = Modifier) {
    val analysis = state.analysis
    AppCard(modifier.animateContentSize(), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val title = when {
                analysis.running -> when (analysis.phase) {
                    AnalysisProgress.Phase.VISUAL, AnalysisProgress.Phase.MOTION -> stringResource(R.string.smart_analysis_running)
                    AnalysisProgress.Phase.PARTIAL_HASH, AnalysisProgress.Phase.FULL_HASH -> stringResource(R.string.smart_analysis_hashing)
                    AnalysisProgress.Phase.CATEGORIES -> stringResource(R.string.smart_analysis_categorising)
                    AnalysisProgress.Phase.PREPARING, null -> stringResource(R.string.smart_analysis_preparing)
                }
                analysis.waiting -> stringResource(R.string.smart_analysis_waiting)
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
            } else if (state.workPending || analysis.waiting) {
                TextButton(onClick = onResume) { Text(stringResource(R.string.smart_analysis_resume)) }
            }
        }
        if (analysis.running) {
            Spacer(Modifier.height(Spacing.s))
            val fraction = analysis.fraction
            if (fraction != null) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
                Spacer(Modifier.height(Spacing.xs))
                val nf = NumberFormat.getIntegerInstance()
                Text(
                    stringResource(R.string.smart_analysis_progress, nf.format(analysis.processed), nf.format(analysis.total)),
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
    }
}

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
                stringResource(R.string.smart_card_nothing),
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
                    formatItemCount(summary.count),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (analysing && summary != null) {
            Spacer(Modifier.height(Spacing.s))
            val nf = NumberFormat.getIntegerInstance()
            Text(
                stringResource(R.string.smart_analysis_partial, nf.format(state.photosAnalyzed), nf.format(state.photoCount)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.photoCount > 0) {
                LinearProgressIndicator(
                    progress = { state.photosAnalyzed.toFloat() / state.photoCount },
                    modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs),
                    strokeCap = StrokeCap.Round,
                )
            }
        }
    }
}
