package app.slidetodelete.feature.apps

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.apps.AppEntry
import app.slidetodelete.data.apps.AppRanking
import app.slidetodelete.data.apps.AppSort
import app.slidetodelete.data.apps.IdleFilter
import app.slidetodelete.ui.components.formatSize
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

@Composable
fun AppsRoute(onBack: () -> Unit, viewModel: AppsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleResumeEffect(Unit) {
        viewModel.reload()
        onPauseOrDispose { }
    }
    AppsScreen(
        state = state,
        onBack = onBack,
        vm = viewModel,
        onOpenUsageAccess = { context.startFirst(viewModel.usageAccessIntents()) },
        onUninstall = { context.startFirst(listOf(viewModel.uninstallIntent(it))) },
        onAppInfo = { context.startFirst(listOf(viewModel.appInfoIntent(it))) },
    )
}

/** Starts the first intent some activity can handle. */
private fun Context.startFirst(intents: List<Intent>) {
    for (intent in intents) {
        try {
            startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            // Try the next form.
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppsScreen(
    state: AppsUiState,
    onBack: () -> Unit,
    vm: AppsViewModel,
    onOpenUsageAccess: () -> Unit,
    onUninstall: (String) -> Unit,
    onAppInfo: (String) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feature_apps_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        when {
            // The first access check is still running: a loader rather than an empty screen.
            state.usageAccess == null || (state.loading && state.apps.isEmpty()) ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            state.usageAccess != AccessStatus.GRANTED -> UsageAccessExplanation(Modifier.padding(padding), onOpenUsageAccess)
            else -> LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "summary") { Summary(state) }
                item(key = "filters") { Filters(state, vm) }
                if (state.apps.isEmpty()) {
                    item(key = "empty") {
                        Text(stringResource(R.string.apps_empty), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 24.dp))
                    }
                }
                items(state.apps, key = { it.packageName }) { app ->
                    AppRow(
                        app = app,
                        nowMillis = state.nowMillis,
                        expanded = state.expanded == app.packageName,
                        onClick = { vm.toggleExpanded(app.packageName) },
                        onUninstall = { onUninstall(app.packageName) },
                        onAppInfo = { onAppInfo(app.packageName) },
                        vm = vm,
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageAccessExplanation(modifier: Modifier, onOpen: () -> Unit) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.apps_access_title), style = MaterialTheme.typography.titleLarge)
        listOf(R.string.apps_access_explain_1, R.string.apps_access_explain_2, R.string.apps_access_explain_3)
            .forEach { Text(stringResource(it), style = MaterialTheme.typography.bodyLarge) }
        Button(onClick = onOpen, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.apps_access_open)) }
    }
}

@Composable
private fun Summary(state: AppsUiState) {
    Card {
        Column(Modifier.padding(16.dp)) {
            Text(
                pluralStringResource(
                    R.plurals.apps_summary,
                    state.allCount,
                    NumberFormat.getIntegerInstance().format(state.allCount),
                    formatSize(state.totalBytes),
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.apps_cache_total, formatSize(state.totalCacheBytes)), style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.apps_cache_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Filters(state: AppsUiState, vm: AppsViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.apps_sort), style = MaterialTheme.typography.labelLarge)
        ChipRow(AppSort.entries, { it == state.sort }, { stringResource(sortLabel(it)) }, vm::setSort)
        Text(stringResource(R.string.apps_idle), style = MaterialTheme.typography.labelLarge)
        ChipRow(IdleFilter.entries, { it == state.idle }, { idleLabel(it) }, vm::setIdle)
        Row(
            Modifier.fillMaxWidth().toggleable(state.includeSystem, role = Role.Switch, onValueChange = vm::setIncludeSystem).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.apps_show_system), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = state.includeSystem, onCheckedChange = null)
        }
    }
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: (T) -> Boolean, label: @Composable (T) -> String, onClick: (T) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options) { option -> FilterChip(selected = selected(option), onClick = { onClick(option) }, label = { Text(label(option)) }) }
    }
}

@Composable
private fun AppRow(
    app: AppEntry,
    nowMillis: Long,
    expanded: Boolean,
    onClick: () -> Unit,
    onUninstall: () -> Unit,
    onAppInfo: () -> Unit,
    vm: AppsViewModel,
) {
    OutlinedCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.packageName, vm)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(lastUsedText(app, nowMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(formatSize(app.totalBytes), style = MaterialTheme.typography.labelLarge)
            }
            if (expanded) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.apps_breakdown, formatSize(app.appBytes ?: 0L), formatSize(app.dataBytes ?: 0L), formatSize(app.cacheBytes ?: 0L)),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(R.string.apps_storage_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onAppInfo, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.apps_storage), maxLines = 1) }
                    OutlinedButton(onClick = onAppInfo, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.apps_info), maxLines = 1) }
                    Button(onClick = onUninstall, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.apps_uninstall), maxLines = 1) }
                }
            }
        }
    }
}

@Composable
private fun AppIcon(packageName: String, vm: AppsViewModel) {
    val sizePx = with(LocalDensity.current) { 40.dp.roundToPx() }
    val bitmap by produceState<android.graphics.Bitmap?>(null, packageName) { value = vm.icon(packageName, sizePx) }
    val current = bitmap
    if (current != null) {
        Image(current.asImageBitmap(), contentDescription = null, modifier = Modifier.size(40.dp))
    } else {
        Icon(painterResource(R.drawable.ic_apps), contentDescription = null, modifier = Modifier.size(40.dp))
    }
}

@Composable
private fun lastUsedText(app: AppEntry, nowMillis: Long): String {
    val days = AppRanking.idleDays(app, nowMillis)
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(app.lastActivityMillis))
    return when {
        app.lastUsedMillis == null -> stringResource(R.string.apps_no_use_recorded, date)
        days == 0L -> stringResource(R.string.apps_used_today)
        else -> pluralStringResource(R.plurals.apps_last_used, days.toInt(), NumberFormat.getIntegerInstance().format(days), date)
    }
}

private fun sortLabel(sort: AppSort): Int = when (sort) {
    AppSort.SIZE -> R.string.apps_sort_size
    AppSort.LAST_USED -> R.string.apps_sort_last_used
    AppSort.SIZE_TIMES_IDLE -> R.string.apps_sort_score
}

@Composable
private fun idleLabel(idle: IdleFilter): String = idle.days?.let {
    stringResource(R.string.apps_idle_days, NumberFormat.getIntegerInstance().format(it))
} ?: stringResource(R.string.apps_idle_any)
