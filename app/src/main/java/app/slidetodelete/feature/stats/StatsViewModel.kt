package app.slidetodelete.feature.stats

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.prefs.CleanupTotals
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.stats.SourceBreakdown
import app.slidetodelete.data.stats.StatsRepository
import app.slidetodelete.data.stats.WeekBucket
import app.slidetodelete.data.stats.WeeklyHistory
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.feature.share.ShareCardContent
import app.slidetodelete.feature.share.ShareCardFormat
import app.slidetodelete.feature.share.ShareCardMaker
import app.slidetodelete.feature.share.ShareCardPalette
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject

data class StatsUiState(
    val loaded: Boolean = false,
    val totals: CleanupTotals = CleanupTotals(),
    val keptCount: Int = 0,
    val breakdown: SourceBreakdown = SourceBreakdown(emptyMap(), 0L),
    val weeks: List<WeekBucket> = emptyList(),
    /** First per-source record (epoch millis); null when nothing was freed since tracking started. */
    val trackingSinceMillis: Long? = null,
    /** The share card's content; null (and the Share action hidden) while nothing has been freed. */
    val share: ShareCardContent? = null,
)

@HiltViewModel
class StatsViewModel @Inject constructor(
    preferences: UserPreferencesRepository,
    stats: StatsRepository,
    swipeRepository: SwipeRepository,
    clock: Clock,
    private val shareCards: ShareCardMaker,
) : ViewModel() {

    private val zone = clock.zone
    private val firstDay = WeekFields.of(Locale.getDefault()).firstDayOfWeek
    private val now = clock.millis()

    val uiState: StateFlow<StatsUiState> = combine(
        preferences.cleanupTotals,
        stats.observeBySource(),
        stats.observeSince(WeeklyHistory.windowStartMillis(now, zone, firstDay, WEEKS)),
        swipeRepository.observeKeepCount(),
        stats.observeTrackingSince(),
    ) { totals, bySource, events, kept, since ->
        StatsUiState(
            loaded = true,
            totals = totals,
            keptCount = kept,
            breakdown = SourceBreakdown.of(totals.bytesFreed, bySource),
            weeks = WeeklyHistory.buckets(events, clock.millis(), zone, firstDay, WEEKS),
            trackingSinceMillis = since,
            share = ShareCardFormat.content(totals, bySource, since),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsUiState())

    private val _shareIntents = Channel<Intent>(Channel.BUFFERED)

    /** Share choosers to start, one each. */
    val shareIntents: Flow<Intent> = _shareIntents.receiveAsFlow()

    private var sharing = false

    /** Renders the card in the current theme's [palette] and opens the share sheet. */
    fun share(palette: ShareCardPalette) {
        val content = uiState.value.share ?: return
        if (sharing) return
        sharing = true
        viewModelScope.launch {
            try {
                shareCards.shareIntent(content, palette)?.let { _shareIntents.send(it) }
            } finally {
                sharing = false
            }
        }
    }

    companion object {
        const val WEEKS = 12
    }
}
