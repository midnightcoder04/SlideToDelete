package app.slidetodelete.feature.browse

import app.slidetodelete.data.categories.CategoryRegistry
import app.slidetodelete.feature.smart.titleRes
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.data.browse.DatePreset
import app.slidetodelete.data.browse.DateRule
import app.slidetodelete.data.browse.DurationPreset
import app.slidetodelete.data.browse.FilterSpec
import app.slidetodelete.data.browse.ResolutionPreset
import app.slidetodelete.data.browse.SizePreset
import app.slidetodelete.data.db.FolderDeckRow
import app.slidetodelete.data.swipe.MediaKind
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.SheetBackHandler
import app.slidetodelete.ui.components.SwitchRow
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.components.formatSize
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

/**
 * Bottom sheet with filter sections. [dimension] limits it to one section (opened from that chip); null shows
 * every section. Every change applies immediately so the summary and grid update live.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterSheet(
    dimension: FilterDimension?,
    spec: FilterSpec,
    folders: List<FolderDeckRow>,
    months: List<YearMonth>,
    onChange: ((FilterSpec) -> FilterSpec) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    var pickingRange by rememberSaveable { mutableStateOf(false) }
    val sections = dimension?.let { listOf(it) } ?: FilterDimension.entries
    // Open or closed, never half open: from there Back would first have to go through another step.
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        SheetBackHandler(sheetState, onDismiss)
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "title") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(dimension?.title ?: R.string.browse_filters),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    if (dimension == null) {
                        TextButton(onClick = onReset, enabled = spec.activeCount > 0) { Text(stringResource(R.string.browse_clear_all)) }
                    } else if (isActive(dimension, spec)) {
                        TextButton(onClick = { onChange { it.cleared(dimension) } }) { Text(stringResource(R.string.browse_clear)) }
                    }
                }
            }
            for (section in sections) {
                if (dimension == null) {
                    item(key = "header-$section") { SectionTitle(stringResource(section.title)) }
                }
                when (section) {
                    FilterDimension.TYPE -> item(key = "type") { TypeSection(spec, onChange) }
                    FilterDimension.SIZE -> item(key = "size") { SizeSection(spec, onChange) }
                    FilterDimension.DATE -> item(key = "date") {
                        DateSection(spec.date, months, onChange = { rule -> onChange { it.copy(date = rule) } }, onPickRange = { pickingRange = true })
                    }
                    FilterDimension.FOLDER -> {
                        if (folders.isEmpty()) {
                            item(key = "folders-empty") { Hint(stringResource(R.string.browse_folders_empty)) }
                        }
                        items(folders, key = { "folder-${it.bucketId}" }) { folder ->
                            FolderRow(folder, checked = folder.bucketId in spec.bucketIds) { checked ->
                                onChange { s -> s.copy(bucketIds = if (checked) s.bucketIds + folder.bucketId else s.bucketIds - folder.bucketId) }
                            }
                        }
                    }
                    FilterDimension.DURATION -> item(key = "duration") { DurationSection(spec, onChange) }
                    FilterDimension.RESOLUTION -> item(key = "resolution") { ResolutionSection(spec, onChange) }
                    FilterDimension.CATEGORY -> item(key = "category") { CategorySection(spec, onChange) }
                    FilterDimension.VISIBILITY -> item(key = "visibility") { VisibilitySection(spec, onChange) }
                }
                if (dimension == null) item(key = "divider-$section") { HorizontalDivider(Modifier.padding(top = 12.dp)) }
            }
        }
    }

    if (pickingRange) {
        DateRangeDialog(
            initial = spec.date,
            onConfirm = { from, to ->
                pickingRange = false
                onChange { it.copy(date = DateRule(fromDay = from?.toString(), toDay = to?.toString())) }
            },
            onDismiss = { pickingRange = false },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    SectionHeader(text, Modifier.padding(horizontal = Spacing.l))
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(content: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) { content() }
}

@Composable
private fun TypeSection(spec: FilterSpec, onChange: ((FilterSpec) -> FilterSpec) -> Unit) {
    Column {
        Chips {
            MediaKind.entries.forEach { kind ->
                val selected = kind in spec.kinds
                FilterChip(
                    selected = selected,
                    onClick = { onChange { s -> s.copy(kinds = if (selected) s.kinds - kind else s.kinds + kind) } },
                    label = { Text(stringResource(kindLabel(kind))) },
                )
            }
        }
        Hint(stringResource(R.string.browse_type_hint))
    }
}

@Composable
private fun SizeSection(spec: FilterSpec, onChange: ((FilterSpec) -> FilterSpec) -> Unit) {
    Column {
        Chips {
            SizePreset.entries.forEach { preset ->
                val selected = spec.sizePreset == preset
                FilterChip(
                    selected = selected,
                    onClick = {
                        onChange { if (selected) it.copy(minSizeBytes = null, maxSizeBytes = null) else it.copy(minSizeBytes = preset.minBytes, maxSizeBytes = null) }
                    },
                    label = { Text(sizePresetLabel(preset)) },
                )
            }
        }
        RangeFields(
            minLabel = stringResource(R.string.browse_size_min_mb),
            maxLabel = stringResource(R.string.browse_size_max_mb),
            min = spec.minSizeBytes?.let { toUnitText(it, BYTES_PER_MB) },
            max = spec.maxSizeBytes?.let { toUnitText(it, BYTES_PER_MB) },
            onMin = { v -> onChange { it.copy(minSizeBytes = v?.let { x -> fromUnit(x, BYTES_PER_MB) }) } },
            onMax = { v -> onChange { it.copy(maxSizeBytes = v?.let { x -> fromUnit(x, BYTES_PER_MB) }) } },
        )
    }
}

@Composable
private fun DurationSection(spec: FilterSpec, onChange: ((FilterSpec) -> FilterSpec) -> Unit) {
    Column {
        Chips {
            DurationPreset.entries.forEach { preset ->
                val selected = spec.durationPreset == preset
                FilterChip(
                    selected = selected,
                    onClick = {
                        onChange {
                            if (selected) {
                                it.copy(minDurationMillis = null, maxDurationMillis = null)
                            } else {
                                it.copy(minDurationMillis = preset.minMillis, maxDurationMillis = preset.maxMillis)
                            }
                        }
                    },
                    label = { Text(stringResource(durationPresetLabel(preset))) },
                )
            }
        }
        RangeFields(
            minLabel = stringResource(R.string.browse_duration_min_s),
            maxLabel = stringResource(R.string.browse_duration_max_s),
            min = spec.minDurationMillis?.let { toUnitText(it, MILLIS_PER_SECOND) },
            max = spec.maxDurationMillis?.let { toUnitText(it, MILLIS_PER_SECOND) },
            onMin = { v -> onChange { it.copy(minDurationMillis = v?.let { x -> fromUnit(x, MILLIS_PER_SECOND) }) } },
            onMax = { v -> onChange { it.copy(maxDurationMillis = v?.let { x -> fromUnit(x, MILLIS_PER_SECOND) }) } },
        )
        Hint(stringResource(R.string.browse_duration_hint))
    }
}

/**
 * Two numeric fields for a custom range. The text is kept locally so partial input ("1.") is not rewritten;
 * a field resets when the bound is changed elsewhere (a preset chip or "clear").
 */
@Composable
private fun RangeFields(
    minLabel: String,
    maxLabel: String,
    min: String?,
    max: String?,
    onMin: (BigDecimal?) -> Unit,
    onMax: (BigDecimal?) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        NumberField(minLabel, min, onMin, Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        NumberField(maxLabel, max, onMax, Modifier.weight(1f))
    }
}

@Composable
private fun NumberField(label: String, value: String?, onValue: (BigDecimal?) -> Unit, modifier: Modifier = Modifier) {
    var text by rememberSaveable { mutableStateOf(value.orEmpty()) }
    // Follow changes made elsewhere (preset chips, clear) without rewriting partial input such as "1.".
    LaunchedEffect(value) {
        val external = value?.toBigDecimalOrNull()
        val local = text.toBigDecimalOrNull()
        val same = if (external == null || local == null) external == local else external.compareTo(local) == 0
        if (!same) text = value.orEmpty()
    }
    OutlinedTextField(
        value = text,
        onValueChange = { new ->
            val cleaned = new.replace(',', '.').filter { it.isDigit() || it == '.' }
            text = cleaned
            val parsed = cleaned.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
            if (cleaned.isEmpty() || parsed != null) onValue(parsed)
        },
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

@Composable
private fun DateSection(rule: DateRule, months: List<YearMonth>, onChange: (DateRule) -> Unit, onPickRange: () -> Unit) {
    Column {
        Chips {
            DatePreset.entries.forEach { preset ->
                val selected = rule.preset == preset
                FilterChip(
                    selected = selected,
                    onClick = { onChange(if (selected) DateRule() else DateRule(preset = preset)) },
                    label = { Text(stringResource(datePresetLabel(preset))) },
                )
            }
        }
        val years = months.map { it.year }.distinct()
        if (years.isNotEmpty()) {
            Hint(stringResource(R.string.browse_date_year))
            Chips {
                years.forEach { year ->
                    val selected = rule.preset == null && rule.year == year
                    FilterChip(
                        selected = selected && rule.month == null,
                        onClick = { onChange(if (selected && rule.month == null) DateRule() else DateRule(year = year)) },
                        label = { Text(year.toString()) },
                    )
                }
            }
            val year = rule.year.takeIf { rule.preset == null }
            if (year != null) {
                Hint(stringResource(R.string.browse_date_month))
                Chips {
                    months.filter { it.year == year }.sorted().forEach { ym ->
                        val selected = rule.month == ym.monthValue
                        FilterChip(
                            selected = selected,
                            onClick = { onChange(DateRule(year = year, month = if (selected) null else ym.monthValue)) },
                            label = { Text(shortMonth(ym)) },
                        )
                    }
                }
            }
        }
        FlowRow(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onPickRange) { Text(stringResource(R.string.browse_date_custom)) }
            val custom = rule.takeIf { it.preset == null && it.year == null }?.let { dateRuleLabel(it) }
            if (custom != null) {
                Text(custom, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun shortMonth(month: YearMonth): String =
    month.month.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRangeDialog(initial: DateRule, onConfirm: (LocalDate?, LocalDate?) -> Unit, onDismiss: () -> Unit) {
    // The picker works in UTC midnights; convert to and from plain calendar days.
    fun LocalDate.utcMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun Long.day() = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initial.fromDay?.let(::parseDayOrNull)?.utcMillis(),
        initialSelectedEndDateMillis = initial.toDay?.let(::parseDayOrNull)?.utcMillis(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { onConfirm(state.selectedStartDateMillis?.day(), state.selectedEndDateMillis?.day()) },
                enabled = state.selectedStartDateMillis != null,
            ) { Text(stringResource(R.string.action_apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        DateRangePicker(state = state, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun FolderRow(folder: FolderDeckRow, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(Spacing.m))
        Column(Modifier.weight(1f)) {
            Text(
                folder.bucketName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.home_folder_unknown),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.home_folder_details, formatItemCount(folder.itemCount), formatSize(folder.totalBytes)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ResolutionSection(spec: FilterSpec, onChange: ((FilterSpec) -> FilterSpec) -> Unit) {
    Chips {
        ResolutionPreset.entries.forEach { preset ->
            val selected = spec.resolution == preset
            FilterChip(
                selected = selected,
                onClick = { onChange { it.copy(resolution = if (selected) null else preset) } },
                label = { Text(stringResource(resolutionLabel(preset))) },
            )
        }
    }
}

/** One category at a time (a photo has at most one), at the category's default confidence. */
@Composable
private fun CategorySection(spec: FilterSpec, onChange: ((FilterSpec) -> FilterSpec) -> Unit) {
    Column {
        Chips {
            CategoryRegistry.shown.forEach { category ->
                val selected = spec.category == category.key
                FilterChip(
                    selected = selected,
                    onClick = { onChange { it.copy(category = if (selected) null else category.key) } },
                    label = { Text(stringResource(category.titleRes())) },
                )
            }
        }
        Hint(stringResource(R.string.browse_category_hint))
    }
}

@Composable
private fun VisibilitySection(spec: FilterSpec, onChange: ((FilterSpec) -> FilterSpec) -> Unit) {
    Column {
        SwitchRow(
            title = stringResource(R.string.browse_show_kept),
            checked = !spec.hideKept,
            onCheckedChange = { show -> onChange { it.copy(hideKept = !show) } },
        )
        SwitchRow(
            title = stringResource(R.string.browse_show_staged),
            checked = !spec.hideStaged,
            onCheckedChange = { show -> onChange { it.copy(hideStaged = !show) } },
        )
        Spacer(Modifier.height(4.dp))
        Hint(stringResource(R.string.browse_visibility_hint))
    }
}

private fun toUnitText(value: Long, unit: Long): String =
    BigDecimal.valueOf(value).divide(BigDecimal.valueOf(unit)).stripTrailingZeros().toPlainString()

private fun fromUnit(value: BigDecimal, unit: Long): Long =
    value.multiply(BigDecimal.valueOf(unit)).toLong()

private const val BYTES_PER_MB = 1_000_000L
private const val MILLIS_PER_SECOND = 1_000L
