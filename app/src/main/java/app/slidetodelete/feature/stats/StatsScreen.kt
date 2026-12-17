package app.slidetodelete.feature.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.stats.FreedSource
import app.slidetodelete.data.stats.WeekBucket
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.util.ByteFormat
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun StatsRoute(onBack: () -> Unit, viewModel: StatsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    StatsScreen(state, onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(state: StatsUiState, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        if (!state.loaded) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.stats_lifetime), style = MaterialTheme.typography.titleSmall)
                    Text(formatSize(state.totals.bytesFreed), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    StatLine(stringResource(R.string.stats_items_removed), formatItemCount(state.totals.itemsRemoved.toIntClamped()))
                    StatLine(stringResource(R.string.stats_swipes), NumberFormat.getIntegerInstance().format(state.totals.swipes))
                    StatLine(stringResource(R.string.stats_kept), formatItemCount(state.keptCount))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.stats_counts_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.stats_weekly_title), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(12.dp))
                    WeeklyChart(state.weeks)
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.stats_by_source_title), style = MaterialTheme.typography.titleSmall)
                    val rows = state.breakdown.bySource.entries.sortedByDescending { it.value }
                    val max = (rows.map { it.value } + state.breakdown.unattributedBytes).maxOrNull()?.coerceAtLeast(1L) ?: 1L
                    if (rows.isEmpty() && state.breakdown.unattributedBytes == 0L) {
                        Text(stringResource(R.string.stats_nothing_yet), style = MaterialTheme.typography.bodyMedium)
                    }
                    rows.forEach { (source, bytes) -> SourceRow(stringResource(source.label()), bytes, max) }
                    if (state.breakdown.unattributedBytes > 0) {
                        SourceRow(stringResource(R.string.stats_source_before), state.breakdown.unattributedBytes, max)
                    }
                    val since = state.trackingSinceMillis
                    Text(
                        if (since != null) {
                            stringResource(R.string.stats_tracking_since, formatDate(since))
                        } else {
                            stringResource(R.string.stats_tracking_none)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SourceRow(label: String, bytes: Long, max: Long) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(formatSize(bytes), style = MaterialTheme.typography.bodyMedium)
        }
        LinearProgressIndicator(
            progress = { ByteFormat.fraction(bytes, max) },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            drawStopIndicator = {},
        )
    }
}

/** Bars per week, oldest left; drawn with Canvas. The whole chart is one accessible description. */
@Composable
private fun WeeklyChart(weeks: List<WeekBucket>) {
    if (weeks.isEmpty()) return
    val max = weeks.maxOf { it.bytes }
    val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
    val total = weeks.sumOf { it.bytes }
    val description = pluralStringResource(
        R.plurals.stats_weekly_description,
        weeks.size,
        weeks.size,
        formatSize(total),
        formatSize(max),
    )
    val bar = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceVariant
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(120.dp)
            .semantics { contentDescription = description },
    ) {
        val gap = 6.dp.toPx()
        val w = (size.width - gap * (weeks.size - 1)) / weeks.size
        val minBar = 2.dp.toPx()
        weeks.forEachIndexed { i, week ->
            val h = if (max == 0L || week.bytes == 0L) minBar else (size.height * week.bytes / max.toFloat()).coerceAtLeast(minBar)
            drawRoundRect(
                color = if (week.bytes == 0L) empty else bar,
                topLeft = Offset(i * (w + gap), size.height - h),
                size = Size(w, h),
                cornerRadius = CornerRadius(3.dp.toPx()),
            )
        }
    }
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth()) {
        Text(weeks.first().start.format(formatter), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.stats_this_week), style = MaterialTheme.typography.labelSmall)
    }
    if (max > 0) {
        Text(
            stringResource(R.string.stats_weekly_max, formatSize(max)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Text(
            stringResource(R.string.stats_weekly_empty),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun FreedSource.label(): Int = when (this) {
    FreedSource.SWIPE -> R.string.stats_source_swipe
    FreedSource.BROWSER -> R.string.stats_source_browser
    FreedSource.SMART_CLEANUP -> R.string.stats_source_smart
    FreedSource.STORAGE_MAP -> R.string.stats_source_map
    FreedSource.COMPRESSION -> R.string.stats_source_compression
    FreedSource.FILES -> R.string.stats_source_files
}

private fun formatDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

private fun Long.toIntClamped(): Int = coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
