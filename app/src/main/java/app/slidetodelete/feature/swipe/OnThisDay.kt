package app.slidetodelete.feature.swipe

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.data.swipe.definition
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.ui.theme.Spacing
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.text.NumberFormat
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

/** The "On this day" deck while it has something to sort, else null. "Today" is read each time collection starts. */
class OnThisDay @Inject constructor(repository: SwipeRepository, clock: Clock) {
    val entry: Flow<DeckEntry?> = flow {
        val deck = requireNotNull(DeckId.OnThisDay.definition(clock.zone, LocalDate.now(clock)))
        emitAll(
            combine(repository.observeStats(deck), repository.observeQueue(deck, randomSeed = 0, limit = 1)) { stats, first ->
                DeckEntry(DeckId.OnThisDay, stats.itemCount, stats.totalBytes, stats.undecidedCount, coverUri = first.firstOrNull()?.uri)
                    .takeUnless { it.finished }
            },
        )
    }
}

/** Opens the "On this day" deck; shown on the Swipe tab and on Home. */
@Composable
fun OnThisDayCard(entry: DeckEntry, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Row(Modifier.padding(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.size(64.dp)) {
                if (entry.coverUri != null) {
                    AsyncImage(
                        model = MediaThumbnail(entry.coverUri),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        painterResource(R.drawable.ic_schedule),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(Spacing.l),
                    )
                }
            }
            Spacer(Modifier.width(Spacing.l))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.deck_on_this_day), style = MaterialTheme.typography.titleMedium)
                Text(
                    pluralStringResource(
                        R.plurals.deck_on_this_day_body,
                        entry.undecidedCount,
                        NumberFormat.getIntegerInstance().format(entry.undecidedCount),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
        }
    }
}
