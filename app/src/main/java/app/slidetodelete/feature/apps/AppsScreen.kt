package app.slidetodelete.feature.apps

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
import app.slidetodelete.ui.components.AnimatedSizeText
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.CenteredMessage
import app.slidetodelete.ui.components.ChipRow
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.IconBadge
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.SwitchRow
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.numberLarge
import app.slidetodelete.ui.theme.numberMedium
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
        contentWindowInsets = AppInsets.content,
        topBar = { AppTopBar(stringResource(R.string.feature_apps_title), onBack = onBack) },
    ) { padding ->
        val phase = when {
            // The first access check is still running: a loader rather than an empty screen.
            state.usageAccess == null || (state.loading && state.apps.isEmpty()) -> AppsPhase.LOADING
            state.usageAccess != AccessStatus.GRANTED -> AppsPhase.NEEDS_ACCESS
            else -> AppsPhase.CONTENT
        }
        AnimatedContent(
            targetState = phase,
            transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(120)) },
            label = "apps",
        ) { p ->
            when (p) {
                AppsPhase.LOADING -> LoadingState(Modifier.padding(padding))
                AppsPhase.NEEDS_ACCESS -> UsageAccessExplanation(Modifier.padding(padding), onOpenUsageAccess)
                AppsPhase.CONTENT -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = listPadding(padding),
                    verticalArrangement = Arrangement.spacedBy(Spacing.s),
                ) {
                    item(key = "summary") { Summary(state, Modifier.animateItem()) }
                    item(key = "filters") { Filters(state, vm, Modifier.animateItem()) }
                    if (state.apps.isEmpty()) {
                        item(key = "empty") { CenteredMessage(stringResource(R.string.apps_empty), Modifier.animateItem()) }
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
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }
}

private enum class AppsPhase { LOADING, NEEDS_ACCESS, CONTENT }

@Composable
private fun UsageAccessExplanation(modifier: Modifier, onOpen: () -> Unit) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.xl, vertical = Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        IconBadge(painterResource(R.drawable.ic_apps), size = 64.dp)
        Text(
            stringResource(R.string.apps_access_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        listOf(R.string.apps_access_explain_1, R.string.apps_access_explain_2, R.string.apps_access_explain_3)
            .forEach { Text(stringResource(it), style = MaterialTheme.typography.bodyLarge) }
        Spacer(Modifier.height(Spacing.s))
        Button(onClick = onOpen, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.apps_access_open)) }
    }
}

@Composable
private fun Summary(state: AppsUiState, modifier: Modifier = Modifier) {
    AppCard(modifier) {
        AnimatedSizeText(state.totalBytes, style = MaterialTheme.typography.numberLarge, color = MaterialTheme.colorScheme.primary)
        Text(
            pluralStringResource(
                R.plurals.apps_summary,
                state.allCount,
                NumberFormat.getIntegerInstance().format(state.allCount),
                formatSize(state.totalBytes),
            ),
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(Spacing.s))
        Text(stringResource(R.string.apps_cache_total, formatSize(state.totalCacheBytes)), style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(R.string.apps_cache_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Filters(state: AppsUiState, vm: AppsViewModel, modifier: Modifier = Modifier) {
    AppCard(modifier, contentPadding = PaddingValues(top = Spacing.l, bottom = Spacing.xs)) {
        Column(Modifier.padding(horizontal = Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(stringResource(R.string.apps_sort), style = MaterialTheme.typography.labelLarge)
            ChipRow(AppSort.entries, state.sort, vm::setSort, { stringResource(sortLabel(it)) })
            Text(stringResource(R.string.apps_idle), style = MaterialTheme.typography.labelLarge)
            ChipRow(IdleFilter.entries, state.idle, vm::setIdle, { idleLabel(it) })
        }
        SwitchRow(
            title = stringResource(R.string.apps_show_system),
            checked = state.includeSystem,
            onCheckedChange = vm::setIncludeSystem,
        )
    }
}

/**
 * One app; tapping expands its storage breakdown and actions. Android has no public link to another app's
 * storage page, so there is one "App info" button (Storage & cache is one tap from there) plus Uninstall,
 * stacked so both stay readable at large font sizes.
 */
@Composable
private fun AppRow(
    app: AppEntry,
    nowMillis: Long,
    expanded: Boolean,
    onClick: () -> Unit,
    onUninstall: () -> Unit,
    onAppInfo: () -> Unit,
    vm: AppsViewModel,
    modifier: Modifier = Modifier,
) {
    AppCard(modifier.animateContentSize(), onClick = onClick, contentPadding = PaddingValues(Spacing.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app.packageName, vm)
            Spacer(Modifier.width(Spacing.m))
            Column(Modifier.weight(1f)) {
                Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(lastUsedText(app, nowMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(Spacing.s))
            Text(formatSize(app.totalBytes), style = MaterialTheme.typography.numberMedium)
        }
        if (expanded) {
            Spacer(Modifier.height(Spacing.s))
            Text(
                stringResource(R.string.apps_breakdown, formatSize(app.appBytes ?: 0L), formatSize(app.dataBytes ?: 0L), formatSize(app.cacheBytes ?: 0L)),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                stringResource(R.string.apps_storage_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.xs),
            )
            Spacer(Modifier.height(Spacing.s))
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                OutlinedButton(onClick = onAppInfo, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.apps_info), textAlign = TextAlign.Center)
                }
                DestructiveButton(stringResource(R.string.apps_uninstall), onClick = onUninstall)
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
