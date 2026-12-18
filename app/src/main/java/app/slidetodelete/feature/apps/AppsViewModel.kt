package app.slidetodelete.feature.apps

import android.content.Intent
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.data.apps.AppEntry
import app.slidetodelete.data.apps.AppRanking
import app.slidetodelete.data.apps.AppSort
import app.slidetodelete.data.apps.AppsRepository
import app.slidetodelete.data.apps.IdleFilter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

data class AppsUiState(
    /** Null until the first access check. */
    val usageAccess: AccessStatus? = null,
    val loading: Boolean = false,
    val apps: List<AppEntry> = emptyList(),
    val sort: AppSort = AppSort.SIZE_TIMES_IDLE,
    val idle: IdleFilter = IdleFilter.ANY,
    val includeSystem: Boolean = false,
    val expanded: String? = null,
    val nowMillis: Long = 0L,
    /** Every listed app before the idle filter, for the totals line. */
    val allCount: Int = 0,
    val totalBytes: Long = 0L,
    val totalCacheBytes: Long = 0L,
)

@HiltViewModel
class AppsViewModel @Inject constructor(
    private val repository: AppsRepository,
    private val access: AccessRepository,
    private val clock: Clock,
) : ViewModel() {

    private data class Options(val sort: AppSort, val idle: IdleFilter, val includeSystem: Boolean, val expanded: String?)

    private val loaded = MutableStateFlow<List<AppEntry>?>(null)
    private val loading = MutableStateFlow(false)
    private val options = MutableStateFlow(Options(AppSort.SIZE_TIMES_IDLE, IdleFilter.ANY, includeSystem = false, expanded = null))

    val uiState: StateFlow<AppsUiState> = combine(
        // `resolved` is an input (not read via .value) so the first access check is shown as soon as it completes,
        // even when the status it finds equals the initial one.
        combine(access.state.map { it[AccessTier.USAGE_ACCESS] }.distinctUntilChanged(), access.resolved) { status, resolved -> status to resolved },
        loaded,
        loading,
        options,
    ) { (status, resolved), apps, isLoading, o ->
        val now = clock.millis()
        val all = apps.orEmpty()
        val visibleBase = AppRanking.filter(all, IdleFilter.ANY, o.includeSystem, now)
        AppsUiState(
            usageAccess = if (resolved) status else null,
            loading = isLoading || (status == AccessStatus.GRANTED && apps == null),
            apps = AppRanking.rank(all, o.sort, o.idle, o.includeSystem, now),
            sort = o.sort,
            idle = o.idle,
            includeSystem = o.includeSystem,
            expanded = o.expanded,
            nowMillis = now,
            allCount = visibleBase.size,
            totalBytes = visibleBase.sumOf { it.totalBytes },
            totalCacheBytes = AppRanking.totalCache(visibleBase),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppsUiState())

    init {
        // Live status: MainActivity re-reads access on every resume, so returning from the settings page reloads.
        access.state.map { it[AccessTier.USAGE_ACCESS] }.distinctUntilChanged()
            .onEach { if (it == AccessStatus.GRANTED) reload() }
            .launchIn(viewModelScope)
    }

    /** Called on resume: apps may have been uninstalled or cleared meanwhile. */
    fun reload() {
        if (!access.hasUsageAccess() || loading.value) return
        loading.value = true
        viewModelScope.launch {
            try {
                loaded.value = repository.load()
            } finally {
                loading.value = false
            }
        }
    }

    fun setSort(sort: AppSort) = options.update { it.copy(sort = sort) }
    fun setIdle(idle: IdleFilter) = options.update { it.copy(idle = idle) }
    fun setIncludeSystem(include: Boolean) = options.update { it.copy(includeSystem = include) }
    fun toggleExpanded(packageName: String) = options.update { it.copy(expanded = if (it.expanded == packageName) null else packageName) }

    fun usageAccessIntents(): List<Intent> = access.usageAccessIntents()
    fun uninstallIntent(packageName: String): Intent = repository.uninstallIntent(packageName)
    fun appInfoIntent(packageName: String): Intent = repository.appInfoIntent(packageName)
    suspend fun icon(packageName: String, sizePx: Int): Bitmap? = repository.icon(packageName, sizePx)
}
