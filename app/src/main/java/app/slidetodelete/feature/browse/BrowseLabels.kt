package app.slidetodelete.feature.browse

import app.slidetodelete.data.categories.PhotoCategory
import app.slidetodelete.feature.smart.titleRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.slidetodelete.R
import app.slidetodelete.data.browse.DatePreset
import app.slidetodelete.data.browse.DateRule
import app.slidetodelete.data.browse.DurationPreset
import app.slidetodelete.data.browse.FilterSpec
import app.slidetodelete.data.browse.ResolutionPreset
import app.slidetodelete.data.browse.SizePreset
import app.slidetodelete.data.db.FolderDeckRow
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.MediaKind
import app.slidetodelete.feature.swipe.formatMonth
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.util.DurationFormat
import java.text.NumberFormat
import java.time.DateTimeException
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Sort orders the browser offers, in menu order (random is swipe-only). */
val BrowseSorts = listOf(
    DeckOrder.LARGEST, DeckOrder.SMALLEST, DeckOrder.NEWEST, DeckOrder.OLDEST,
    DeckOrder.NAME, DeckOrder.LONGEST, DeckOrder.FOLDER,
)

/** Grid densities; 0 is the list layout. */
val BrowseLayouts = listOf(3, 4, 6, 0)

/** The layout one pinch step away: fewer, bigger items when [zoomIn], more when not. The list has the biggest ones. */
fun pinchedLayout(columns: Int, zoomIn: Boolean): Int {
    val bySize = BrowseLayouts.sorted()
    val at = bySize.indexOf(columns)
    if (at < 0) return columns
    return bySize[(at + if (zoomIn) -1 else 1).coerceIn(bySize.indices)]
}

@StringRes
fun sortLabel(order: DeckOrder): Int = when (order) {
    DeckOrder.LARGEST -> R.string.browse_sort_largest
    DeckOrder.SMALLEST -> R.string.browse_sort_smallest
    DeckOrder.NEWEST -> R.string.browse_sort_newest
    DeckOrder.OLDEST -> R.string.browse_sort_oldest
    DeckOrder.NAME -> R.string.browse_sort_name
    DeckOrder.LONGEST -> R.string.browse_sort_longest
    DeckOrder.FOLDER -> R.string.browse_sort_folder
    DeckOrder.RANDOM -> R.string.deck_random
}

@StringRes
fun kindLabel(kind: MediaKind): Int = when (kind) {
    MediaKind.PHOTO -> R.string.browse_kind_photos
    MediaKind.VIDEO -> R.string.browse_kind_videos
    MediaKind.SCREENSHOT -> R.string.browse_kind_screenshots
    MediaKind.SCREEN_RECORDING -> R.string.browse_kind_screen_recordings
    MediaKind.ANIMATED -> R.string.browse_kind_gifs
}

@StringRes
fun datePresetLabel(preset: DatePreset): Int = when (preset) {
    DatePreset.LAST_7_DAYS -> R.string.browse_date_last_7_days
    DatePreset.LAST_30_DAYS -> R.string.browse_date_last_30_days
    DatePreset.OLDER_THAN_6_MONTHS -> R.string.browse_date_older_6_months
    DatePreset.OLDER_THAN_1_YEAR -> R.string.browse_date_older_1_year
    DatePreset.OLDER_THAN_2_YEARS -> R.string.browse_date_older_2_years
}

@StringRes
fun durationPresetLabel(preset: DurationPreset): Int = when (preset) {
    DurationPreset.UNDER_10_SECONDS -> R.string.browse_duration_under_10s
    DurationPreset.OVER_1_MINUTE -> R.string.browse_duration_over_1m
    DurationPreset.OVER_5_MINUTES -> R.string.browse_duration_over_5m
}

@StringRes
fun resolutionLabel(preset: ResolutionPreset): Int = when (preset) {
    ResolutionPreset.VIDEO_4K -> R.string.browse_resolution_4k
    ResolutionPreset.PHOTO_LARGE -> R.string.browse_resolution_large_photos
    ResolutionPreset.IMAGE_SMALL -> R.string.browse_resolution_small_images
}

@Composable
@ReadOnlyComposable
fun sizePresetLabel(preset: SizePreset): String = stringResource(R.string.browse_over, formatSize(preset.minBytes))

/** "From 10 MB", "Under 50 MB" or "10 MB – 50 MB". Null when unbounded. */
@Composable
@ReadOnlyComposable
fun sizeRangeLabel(min: Long?, max: Long?): String? = when {
    min != null && max != null -> stringResource(R.string.browse_range, formatSize(min), formatSize(max))
    min != null -> stringResource(R.string.browse_over, formatSize(min))
    max != null -> stringResource(R.string.browse_under, formatSize(max))
    else -> null
}

@Composable
@ReadOnlyComposable
fun durationRangeLabel(min: Long?, max: Long?): String? = when {
    min != null && max != null -> stringResource(R.string.browse_range, DurationFormat.format(min), DurationFormat.format(max))
    min != null -> stringResource(R.string.browse_over, DurationFormat.format(min))
    max != null -> stringResource(R.string.browse_under, DurationFormat.format(max))
    else -> null
}

/** Short description of a date rule, or null when it is empty. */
@Composable
@ReadOnlyComposable
fun dateRuleLabel(rule: DateRule): String? {
    rule.preset?.let { return stringResource(datePresetLabel(it)) }
    rule.year?.let { y ->
        val m = rule.month
        return if (m != null && m in 1..12) formatMonth(YearMonth.of(y, m)) else y.toString()
    }
    val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    val from = rule.fromDay?.let(::parseDayOrNull)?.format(formatter)
    val to = rule.toDay?.let(::parseDayOrNull)?.format(formatter)
    return when {
        from != null && to != null -> stringResource(R.string.browse_range, from, to)
        from != null -> stringResource(R.string.browse_date_since, from)
        to != null -> stringResource(R.string.browse_date_until, to)
        else -> null
    }
}

fun parseDayOrNull(text: String): LocalDate? = try {
    LocalDate.parse(text)
} catch (_: DateTimeException) {
    null
}

/** Filter dimensions, each with its own chip and sheet section. */
enum class FilterDimension(@param:StringRes val title: Int) {
    TYPE(R.string.browse_filter_type),
    SIZE(R.string.browse_filter_size),
    DATE(R.string.browse_filter_date),
    FOLDER(R.string.browse_filter_folder),
    DURATION(R.string.browse_filter_duration),
    RESOLUTION(R.string.browse_filter_resolution),
    CATEGORY(R.string.browse_filter_category),
    VISIBILITY(R.string.browse_filter_visibility),
}

/** Chip text for [dimension] under [spec]; the plain dimension name when it is not restricted. */
@Composable
@ReadOnlyComposable
fun chipLabel(dimension: FilterDimension, spec: FilterSpec, folders: List<FolderDeckRow>): String {
    val active: String? = when (dimension) {
        FilterDimension.TYPE -> when (spec.kinds.size) {
            0 -> null
            1 -> stringResource(kindLabel(spec.kinds.first()))
            else -> pluralStringResource(R.plurals.browse_chip_types, spec.kinds.size, spec.kinds.size)
        }
        FilterDimension.SIZE -> sizeRangeLabel(spec.minSizeBytes, spec.maxSizeBytes)
        FilterDimension.DATE -> dateRuleLabel(spec.date)
        FilterDimension.FOLDER -> when (spec.bucketIds.size) {
            0 -> null
            1 -> folders.firstOrNull { it.bucketId == spec.bucketIds.first() }?.bucketName
                ?: pluralStringResource(R.plurals.browse_chip_folders, 1, NumberFormat.getIntegerInstance().format(1))
            else -> pluralStringResource(
                R.plurals.browse_chip_folders,
                spec.bucketIds.size,
                NumberFormat.getIntegerInstance().format(spec.bucketIds.size),
            )
        }
        FilterDimension.DURATION -> durationRangeLabel(spec.minDurationMillis, spec.maxDurationMillis)
        FilterDimension.RESOLUTION -> spec.resolution?.let { stringResource(resolutionLabel(it)) }
        FilterDimension.CATEGORY -> spec.category?.let { key ->
            PhotoCategory.fromKey(key)?.let { stringResource(it.titleRes()) } ?: stringResource(R.string.browse_filter_category)
        }
        FilterDimension.VISIBILITY -> when {
            spec.hideKept && spec.hideStaged -> stringResource(R.string.browse_chip_hiding_both)
            spec.hideKept -> stringResource(R.string.browse_chip_hiding_kept)
            spec.hideStaged -> stringResource(R.string.browse_chip_hiding_staged)
            else -> null
        }
    }
    return active ?: stringResource(dimension.title)
}

fun isActive(dimension: FilterDimension, spec: FilterSpec): Boolean = when (dimension) {
    FilterDimension.TYPE -> spec.kinds.isNotEmpty()
    FilterDimension.SIZE -> spec.hasSize
    FilterDimension.DATE -> !spec.date.isEmpty
    FilterDimension.FOLDER -> spec.bucketIds.isNotEmpty()
    FilterDimension.DURATION -> spec.hasDuration
    FilterDimension.RESOLUTION -> spec.resolution != null
    FilterDimension.CATEGORY -> spec.category != null
    FilterDimension.VISIBILITY -> spec.hideKept || spec.hideStaged
}

/** Removes the restriction of [dimension] from [spec]. */
fun FilterSpec.cleared(dimension: FilterDimension): FilterSpec = when (dimension) {
    FilterDimension.TYPE -> copy(kinds = emptySet())
    FilterDimension.SIZE -> copy(minSizeBytes = null, maxSizeBytes = null)
    FilterDimension.DATE -> copy(date = DateRule())
    FilterDimension.FOLDER -> copy(bucketIds = emptySet())
    FilterDimension.DURATION -> copy(minDurationMillis = null, maxDurationMillis = null)
    FilterDimension.RESOLUTION -> copy(resolution = null)
    FilterDimension.CATEGORY -> copy(category = null)
    FilterDimension.VISIBILITY -> copy(hideKept = false, hideStaged = false)
}
