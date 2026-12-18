package app.slidetodelete.feature.swipe

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.db.StagedTotal
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import coil3.compose.AsyncImage
import app.slidetodelete.ui.components.MediaThumbnail
import java.text.NumberFormat

@Composable
fun DeckPickerRoute(
    onBack: () -> Unit,
    onOpenDeck: (DeckId) -> Unit,
    onReview: () -> Unit,
    viewModel: DeckPickerViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    DeckPickerScreen(state, onBack, onOpenDeck, onReview)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckPickerScreen(
    state: DeckPickerUiState,
    onBack: () -> Unit,
    onOpenDeck: (DeckId) -> Unit,
    onReview: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.deck_picker_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        if (state.loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.staged.itemCount > 0) {
                item(key = "staged") { StagedBanner(state.staged, onReview) }
            }
            item(key = "builtins-header") { SectionHeader(stringResource(R.string.deck_section_quick)) }
            items(state.builtIns, key = { it.id.key }) { entry ->
                DeckRow(entry, deckTitle(entry.id), deckDescription(entry.id), onClick = { onOpenDeck(entry.id) })
            }
            if (state.saved.isNotEmpty()) {
                item(key = "saved-header") { SectionHeader(stringResource(R.string.deck_section_saved)) }
                items(state.saved, key = { it.id.key }) { entry ->
                    DeckRow(entry, deckTitle(entry.id, entry.label), entry.description, onClick = { onOpenDeck(entry.id) })
                }
            }
            if (state.folders.isNotEmpty()) {
                item(key = "folders-header") { SectionHeader(stringResource(R.string.deck_section_folders)) }
                items(state.folders, key = { it.id.key }) { entry ->
                    DeckRow(entry, deckTitle(entry.id, entry.label), null, onClick = { onOpenDeck(entry.id) })
                }
            }
            if (state.months.isNotEmpty()) {
                item(key = "months-header") { SectionHeader(stringResource(R.string.deck_section_months)) }
                items(state.months, key = { it.id.key }) { entry ->
                    DeckRow(entry, deckTitle(entry.id), null, onClick = { onOpenDeck(entry.id) })
                }
            }
        }
    }
}

@Composable
fun StagedBanner(staged: StagedTotal, onReview: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.review_banner_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.home_folder_details, formatItemCount(staged.itemCount), formatSize(staged.totalBytes)),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onReview) { Text(stringResource(R.string.review_banner_action)) }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

@Composable
private fun DeckRow(entry: DeckEntry, title: String, description: String?, onClick: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (entry.coverUri != null) {
                AsyncImage(
                    model = entry.coverUri?.let(::MediaThumbnail),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (description != null) {
                    Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    stringResource(R.string.home_folder_details, formatItemCount(entry.itemCount), formatSize(entry.totalBytes)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                if (entry.undecidedCount == 0) {
                    stringResource(R.string.deck_all_sorted)
                } else {
                    pluralStringResource(
                        R.plurals.deck_undecided,
                        entry.undecidedCount,
                        NumberFormat.getIntegerInstance().format(entry.undecidedCount),
                    )
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
