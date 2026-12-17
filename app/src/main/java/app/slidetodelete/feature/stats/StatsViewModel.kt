package app.slidetodelete.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.prefs.CleanupTotals
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.stats.SourceBreakdown
import app.slidetodelete.data.stats.StatsRepository
import app.slidetodelete.data.stats.WeekBucket
import app.slidetodelete.data.stats.WeeklyHistory
import app.slidetodelete.data.swipe.SwipeRepository
import dagger.hilt.android.lifecycle.HiltViewModel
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
)

@HiltViewModel
class StatsViewModel @Inject constructor(
    preferences: UserPreferencesRepository,
    stats: StatsRepository,
    swipeRepository: SwipeRepository,
    clock: Clock,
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
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsUiState())

    companion object {
        const val WEEKS = 12
    }
}
