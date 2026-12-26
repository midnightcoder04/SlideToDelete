package app.slidetodelete.feature.swipe

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.slidetodelete.R
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.data.swipe.definition
import app.slidetodelete.ui.components.CoverCard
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
    CoverCard(
        title = stringResource(R.string.deck_on_this_day),
        body = pluralStringResource(
            R.plurals.deck_on_this_day_body,
            entry.undecidedCount,
            NumberFormat.getIntegerInstance().format(entry.undecidedCount),
        ),
        coverUri = entry.coverUri,
        icon = R.drawable.ic_schedule,
        onClick = onClick,
        modifier = modifier,
    )
}
