package app.slidetodelete.data.browse

import app.slidetodelete.data.categories.CategoryRegistry
import app.slidetodelete.data.categories.PhotoCategory
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.swipe.CategoryFilter
import app.slidetodelete.data.swipe.DeckDefinition
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.MediaFilter
import app.slidetodelete.data.swipe.MediaKind
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Size presets for the size chip; each sets a lower bound and clears the upper one. */
enum class SizePreset(val minBytes: Long) {
    OVER_10_MB(10_000_000L),
    OVER_100_MB(100_000_000L),
    OVER_1_GB(1_000_000_000L),
}

/** Relative date presets. They stay relative when saved: "last 30 days" always means the 30 days before now. */
enum class DatePreset { LAST_7_DAYS, LAST_30_DAYS, OLDER_THAN_6_MONTHS, OLDER_THAN_1_YEAR, OLDER_THAN_2_YEARS }

/** Video duration presets (lower bound inclusive, upper bound exclusive). */
enum class DurationPreset(val minMillis: Long?, val maxMillis: Long?) {
    UNDER_10_SECONDS(null, 10_000L),
    OVER_1_MINUTE(60_000L, null),
    OVER_5_MINUTES(300_000L, null),
}

/** Resolution presets. Each also restricts the media type. */
enum class ResolutionPreset {
    /** Videos whose longer edge is at least 3840 px. */
    VIDEO_4K,

    /** Photos of 20 megapixels or more. */
    PHOTO_LARGE,

    /** Images under 1 megapixel (stickers, thumbnails, saved web images). */
    IMAGE_SMALL,
}

/**
 * Date restriction. At most one form applies, in this precedence: [preset], then [year] (with optional
 * [month], 1-12), then the custom [fromDay]..[toDay] range (ISO `yyyy-MM-dd`, both inclusive, either may be
 * open). Calendar forms are evaluated in the device time zone when the filter runs.
 */
@Serializable
data class DateRule(
    val preset: DatePreset? = null,
    val year: Int? = null,
    val month: Int? = null,
    val fromDay: String? = null,
    val toDay: String? = null,
) {
    val isEmpty: Boolean get() = preset == null && year == null && fromDay == null && toDay == null

    /** [from, to) in epoch millis; either side null when open. Malformed values are ignored, not thrown. */
    fun bounds(now: Instant, zone: ZoneId): Pair<Long?, Long?> {
        val today = now.atZone(zone)
        preset?.let {
            return when (it) {
                DatePreset.LAST_7_DAYS -> today.minusDays(7).toInstant().toEpochMilli() to null
                DatePreset.LAST_30_DAYS -> today.minusDays(30).toInstant().toEpochMilli() to null
                DatePreset.OLDER_THAN_6_MONTHS -> null to today.minusMonths(6).toInstant().toEpochMilli()
                DatePreset.OLDER_THAN_1_YEAR -> null to today.minusYears(1).toInstant().toEpochMilli()
                DatePreset.OLDER_THAN_2_YEARS -> null to today.minusYears(2).toInstant().toEpochMilli()
            }
        }
        year?.let { y ->
            val m = month
            if (y in 1..9999) {
                return if (m != null && m in 1..12) {
                    val ym = YearMonth.of(y, m)
                    ym.atDay(1).startMillis(zone) to ym.plusMonths(1).atDay(1).startMillis(zone)
                } else {
                    LocalDate.of(y, 1, 1).startMillis(zone) to LocalDate.of(y + 1, 1, 1).startMillis(zone)
                }
            }
        }
        val from = fromDay?.let(::parseDay)?.startMillis(zone)
        val to = toDay?.let(::parseDay)?.plusDays(1)?.startMillis(zone)
        return from to to
    }

    private fun LocalDate.startMillis(zone: ZoneId) = atStartOfDay(zone).toInstant().toEpochMilli()

    private fun parseDay(text: String): LocalDate? = try {
        LocalDate.parse(text)
    } catch (_: DateTimeException) {
        null
    }
}

/**
 * Everything the browser can filter on, in user terms. This is what gets saved (as part of [BrowseQuery]) and
 * is turned into an SQL-level [MediaFilter] by [toMediaFilter] each time it runs, so relative dates stay
 * relative. Upper bounds are exclusive.
 */
@Serializable
data class FilterSpec(
    /** OR-ed; empty means every kind. */
    @Serializable(with = MediaKindSetSerializer::class)
    val kinds: Set<MediaKind> = emptySet(),
    val minSizeBytes: Long? = null,
    val maxSizeBytes: Long? = null,
    val date: DateRule = DateRule(),
    val bucketIds: Set<Long> = emptySet(),
    val minDurationMillis: Long? = null,
    val maxDurationMillis: Long? = null,
    val resolution: ResolutionPreset? = null,
    val nameQuery: String = "",
    val hideKept: Boolean = false,
    val hideStaged: Boolean = false,
    /**
     * Restricts to a stored smart-cleanup result (`smart_set_member.set_key`, e.g. "smart:duplicates"). Null for
     * ordinary filters, and then omitted from the JSON, so existing saved filters and deck hashes are unchanged.
     */
    val smartSet: String? = null,
    /**
     * On-device photo category (`PhotoCategory.key`) at its default confidence. Null for no restriction, and then
     * omitted from the JSON like [smartSet]. A category that is unknown or switched off matches nothing.
     */
    val category: String? = null,
) {
    val sizePreset: SizePreset? get() = SizePreset.entries.firstOrNull { it.minBytes == minSizeBytes && maxSizeBytes == null }
    val durationPreset: DurationPreset?
        get() = DurationPreset.entries.firstOrNull { it.minMillis == minDurationMillis && it.maxMillis == maxDurationMillis }

    val hasSize: Boolean get() = minSizeBytes != null || maxSizeBytes != null
    val hasDuration: Boolean get() = minDurationMillis != null || maxDurationMillis != null

    /** Number of active filter dimensions, for the "Filters (3)" badge. */
    val activeCount: Int
        get() = listOf(
            kinds.isNotEmpty(), hasSize, !date.isEmpty, bucketIds.isNotEmpty(), hasDuration, resolution != null,
            nameQuery.isNotBlank(), hideKept || hideStaged, smartSet != null, category != null,
        ).count { it }

    fun toMediaFilter(now: Instant, zone: ZoneId): MediaFilter {
        val (from, to) = date.bounds(now, zone)
        return MediaFilter(
            types = when (resolution) {
                ResolutionPreset.VIDEO_4K -> setOf(MediaType.VIDEO)
                ResolutionPreset.PHOTO_LARGE, ResolutionPreset.IMAGE_SMALL -> setOf(MediaType.IMAGE)
                null -> emptySet()
            },
            bucketIds = bucketIds,
            dateFromMillis = from,
            dateToMillis = to,
            kinds = kinds,
            minSizeBytes = minSizeBytes,
            maxSizeBytes = maxSizeBytes,
            minDurationMillis = minDurationMillis,
            maxDurationMillis = maxDurationMillis,
            minLongEdgePx = if (resolution == ResolutionPreset.VIDEO_4K) UHD_LONG_EDGE else null,
            minPixels = if (resolution == ResolutionPreset.PHOTO_LARGE) LARGE_PHOTO_PIXELS else null,
            maxPixels = if (resolution == ResolutionPreset.IMAGE_SMALL) SMALL_IMAGE_PIXELS else null,
            nameContains = nameQuery.trim().ifEmpty { null },
            smartSetKey = smartSet,
            excludeKept = hideKept,
            excludeStaged = hideStaged,
            category = category?.let { key ->
                // Unknown or disabled: a threshold above every score, so the filter matches nothing.
                val known = PhotoCategory.fromKey(key)?.takeIf(CategoryRegistry::isEnabled)
                CategoryFilter(key, known?.defaultThreshold?.toDouble() ?: NO_CATEGORY_SCORE, CategoryRegistry.version)
            },
        )
    }

    /** Same filter with sets in a fixed order and the name trimmed, so equal filters serialise identically. */
    fun canonical(): FilterSpec = copy(
        kinds = kinds.sortedBy { it.ordinal }.toCollection(LinkedHashSet()),
        bucketIds = bucketIds.sorted().toCollection(LinkedHashSet()),
        nameQuery = nameQuery.trim(),
    )

    companion object {
        const val UHD_LONG_EDGE = 3840
        const val LARGE_PHOTO_PIXELS = 20_000_000L
        const val SMALL_IMAGE_PIXELS = 1_000_000L

        /** Minimum score for a category that does not exist (any more): above every real score. */
        private const val NO_CATEGORY_SCORE = 2.0
    }
}

/** A filter plus its sort order: what the browser shows, what a saved filter stores, what a custom deck swipes. */
@Serializable
data class BrowseQuery(
    @SerialName("v") val version: Int = CURRENT_VERSION,
    val filter: FilterSpec = FilterSpec(),
    val sort: DeckOrder = DeckOrder.NEWEST,
) {
    fun toDeckDefinition(id: DeckId, now: Instant, zone: ZoneId) =
        DeckDefinition(id, filter.toMediaFilter(now, zone), sort)

    companion object {
        const val CURRENT_VERSION = 1
    }
}

/**
 * What Browse shows for this deck: the same items in the same order. Null for decks it cannot show (random picks, "On this
 * day", audio) and for [DeckId.Custom], whose query is stored in the database.
 */
fun DeckId.browseQuery(): BrowseQuery? = when (this) {
    DeckId.All -> BrowseQuery()
    DeckId.Screenshots -> BrowseQuery(filter = FilterSpec(kinds = setOf(MediaKind.SCREENSHOT)), sort = DeckOrder.OLDEST)
    DeckId.Videos -> BrowseQuery(filter = FilterSpec(kinds = setOf(MediaKind.VIDEO, MediaKind.SCREEN_RECORDING)), sort = DeckOrder.LARGEST)
    DeckId.Largest -> BrowseQuery(sort = DeckOrder.LARGEST)
    is DeckId.Folder -> BrowseQuery(filter = FilterSpec(bucketIds = setOf(bucketId)))
    is DeckId.Month -> BrowseQuery(filter = FilterSpec(date = DateRule(year = year, month = month)), sort = DeckOrder.OLDEST)
    is DeckId.Category -> BrowseQuery(filter = FilterSpec(category = categoryKey))
    // Browse has no audio, so audio on the pile only shows as cards.
    DeckId.Later -> BrowseQuery(filter = FilterSpec(smartSet = DeckId.Later.SET_KEY, hideKept = true, hideStaged = true))
    DeckId.Random, DeckId.Round, DeckId.OnThisDay, DeckId.Audio, is DeckId.Custom -> null
}

/** Whether "View in Browse" can be offered for this deck. */
val DeckId.browsable: Boolean get() = this is DeckId.Custom || browseQuery() != null

/**
 * JSON form of [BrowseQuery] stored in `custom_deck.spec_json` and the browser's saved state. Decoding is
 * tolerant: unknown fields are ignored, missing fields take their defaults, unknown enum values fall back to
 * the default (or are dropped from sets), so rows written by other app versions still load.
 */
object BrowseQueryCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = false
    }

    fun encode(query: BrowseQuery): String =
        json.encodeToString(BrowseQuery.serializer(), query.copy(version = BrowseQuery.CURRENT_VERSION, filter = query.filter.canonical()))

    /** Null when [text] is not a JSON object of the expected shape. */
    fun decode(text: String): BrowseQuery? = try {
        json.decodeFromString(BrowseQuery.serializer(), text)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /**
     * Stable short id for the deck of [query]: equal filters (in any set order) give the same deck and so share
     * one swipe session. The hide-kept/staged toggles are dropped because a deck always hides both.
     */
    fun deckHash(query: BrowseQuery): String {
        val normalised = query.copy(filter = query.filter.copy(hideKept = false, hideStaged = false))
        val digest = MessageDigest.getInstance("SHA-256").digest(encode(normalised).toByteArray(Charsets.UTF_8))
        return digest.take(HASH_BYTES).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }

    private const val HASH_BYTES = 10
}

/** Serialises a set of [MediaKind] by name; unknown names (from newer versions) are skipped when reading. */
object MediaKindSetSerializer : KSerializer<Set<MediaKind>> {
    private val delegate = ListSerializer(String.serializer())
    override val descriptor = delegate.descriptor

    override fun serialize(encoder: Encoder, value: Set<MediaKind>) =
        delegate.serialize(encoder, value.map { it.name })

    override fun deserialize(decoder: Decoder): Set<MediaKind> =
        delegate.deserialize(decoder).mapNotNullTo(LinkedHashSet()) { name -> MediaKind.entries.firstOrNull { it.name == name } }
}
