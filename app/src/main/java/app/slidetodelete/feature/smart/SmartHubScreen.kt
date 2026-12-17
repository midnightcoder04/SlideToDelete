package app.slidetodelete.feature.smart

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.analysis.AnalysisProgress
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.flavor.FlavorUi
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.access.OriginalMediaAccessEffect
import app.slidetodelete.ui.access.rememberFolderPicker
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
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
        onOpen = { card -> onNavigate(if (card.nonMedia) AppRoute.SmartFiles(card.key) else AppRoute.SmartResult(card.key)) },
        onPause = viewModel::pauseAnalysis,
        onResume = viewModel::resumeAnalysis,
        onPickFolder = pickFolder,
        onAllFiles = { FlavorUi.allFilesRoute?.let(onNavigate) },
        onScan = { card -> if (card == SmartCard.EMPTY_FOLDERS) viewModel.scanEmptyFolders() else viewModel.scanDownloads() },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartHubScreen(
    state: SmartHubUiState,
    onBack: () -> Unit,
    onOpen: (SmartCard) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onPickFolder: () -> Unit,
    onAllFiles: () -> Unit,
    onScan: (SmartCard) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feature_smart_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "analysis") { AnalysisStatus(state, onPause, onResume) }
            items(state.cards, key = { it.card.key }) { card ->
                HubCardView(
                    card = card,
                    analysing = card.card.usesAnalysis && !state.analysisComplete,
                    state = state,
                    onOpen = { onOpen(card.card) },
                    onPickFolder = onPickFolder,
                    onAllFiles = onAllFiles,
                    onScan = { onScan(card.card) },
                )
            }
        }
    }
}

@Composable
private fun AnalysisStatus(state: SmartHubUiState, onPause: () -> Unit, onResume: () -> Unit) {
    val analysis = state.analysis
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val title = when {
                analysis.running -> when (analysis.phase) {
                    AnalysisProgress.Phase.VISUAL -> stringResource(R.string.smart_analysis_running)
                    AnalysisProgress.Phase.PARTIAL_HASH, AnalysisProgress.Phase.FULL_HASH -> stringResource(R.string.smart_analysis_hashing)
                    AnalysisProgress.Phase.PREPARING, null -> stringResource(R.string.smart_analysis_preparing)
                }
                analysis.waiting -> stringResource(R.string.smart_analysis_waiting)
                state.loaded && state.analysisComplete -> stringResource(R.string.smart_analysis_done)
                else -> stringResource(R.string.smart_analysis_preparing)
            }
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (analysis.running) {
                TextButton(onClick = onPause) { Text(stringResource(R.string.smart_analysis_pause)) }
            } else if (!state.analysisComplete || analysis.waiting) {
                TextButton(onClick = onResume) { Text(stringResource(R.string.smart_analysis_resume)) }
            }
        }
        if (analysis.running) {
            val fraction = analysis.fraction
            if (fraction != null) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                val nf = NumberFormat.getIntegerInstance()
                Text(
                    stringResource(R.string.smart_analysis_progress, nf.format(analysis.processed), nf.format(analysis.total)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        Text(
            stringResource(R.string.smart_analysis_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HubCardView(
    card: HubCard,
    analysing: Boolean,
    state: SmartHubUiState,
    onOpen: () -> Unit,
    onPickFolder: () -> Unit,
    onAllFiles: () -> Unit,
    onScan: () -> Unit,
) {
    val openable = !card.needsAccess && card.summary != null
    Card(Modifier.fillMaxWidth().clickable(enabled = openable, onClick = onOpen)) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(card.card.titleRes()), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(card.card.bodyRes()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            val summary = card.summary
            when {
                card.needsAccess && card.card == SmartCard.DOWNLOADS -> {
                    Text(stringResource(R.string.smart_card_needs_folder), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(R.string.files_picker_limits),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onPickFolder) { Text(stringResource(R.string.smart_choose_folder)) }
                        if (state.allFilesSupported) FlavorUi.AllFilesPrompt(onAllFiles)
                    }
                }
                // Only reachable where all-files access exists (the card is hidden in `play`).
                card.needsAccess -> FlavorUi.AllFilesPrompt(onAllFiles)
                card.scanning -> {
                    Text(stringResource(R.string.smart_card_scanning), style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                summary == null && card.card.nonMedia -> TextButton(onClick = onScan) { Text(stringResource(R.string.smart_card_scan)) }
                summary == null -> Text(stringResource(R.string.smart_card_loading), style = MaterialTheme.typography.bodyMedium)
                summary.count == 0 -> Text(stringResource(R.string.smart_card_nothing), style = MaterialTheme.typography.bodyMedium)
                else -> Text(
                    stringResource(R.string.smart_card_summary, formatItemCount(summary.count), formatSize(summary.bytes)),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (analysing && summary != null) {
                Spacer(Modifier.height(4.dp))
                val nf = NumberFormat.getIntegerInstance()
                Text(
                    stringResource(R.string.smart_analysis_partial, nf.format(state.photosAnalyzed), nf.format(state.photoCount)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.photoCount > 0) {
                    LinearProgressIndicator(
                        progress = { state.photosAnalyzed.toFloat() / state.photoCount },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }
        }
    }
}
