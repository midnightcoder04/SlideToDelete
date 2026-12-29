package app.slidetodelete.data.swipe

import app.slidetodelete.data.categories.CategoryKeys
import app.slidetodelete.data.categories.CategoryRegistry
import app.slidetodelete.data.categories.PhotoCategory
import app.slidetodelete.data.media.MediaType
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId

/**
 * What a swipe does to an item. Stored by name in `swipe_action.decision`; never rename (only [LATER] is named in SQL,
 * by DeckQueryBuilder). [FAVORITE], [MOVE] and [SHRINK] (configurable swipe actions) also keep the item and queue
 * the favourite request, the album move or the compression job; undo reverts both.
 */
enum class SwipeDecision { DELETE, KEEP, LATER, FAVORITE, MOVE, SHRINK }

/**
 * Order in which a deck (or the browser) presents its items. Every order has a deterministic tie-break on id.
 * Not persisted by ordinal; saved filters store the name, so new orders may be appended.
 */
enum class DeckOrder { NEWEST, OLDEST, LARGEST, RANDOM, SMALLEST, NAME, LONGEST, FOLDER }

/**
 * Content kinds the browser filters on. Selected kinds are OR-ed together. They partition the library:
 * [PHOTO] is every image that is neither a screenshot nor animated, [VIDEO] every video that is not a
 * screen recording. Screenshots and screen recordings are recognised by folder or file name, animated
 * images by MIME type (GIF only; animated WebP/HEIF cannot be told apart from the MIME type).
 */
enum class MediaKind { PHOTO, VIDEO, SCREENSHOT, SCREEN_RECORDING, ANIMATED }

/**
 * Which indexed items a deck (or the browser) contains. Every field is an independent restriction and they
 * are AND-ed; empty sets and nulls mean "no restriction". Lower bounds are inclusive, upper bounds exclusive.
 *
 * Dates are compared against the item's effective date (date taken, else modified, else added) as epoch
 * millis. Duration bounds only match videos and audio (images have no duration). Empty [types] means photos and
 * videos; audio is only included when [types] names it. Pixel and edge bounds only match
 * items whose dimensions are known.
 *
 * The browser builds one of these from its saved-filter spec (`data/browse/FilterSpec`) and feeds it in as a
 * [DeckId.Custom] deck.
 */
data class MediaFilter(
    val types: Set<MediaType> = emptySet(),
    val bucketIds: Set<Long> = emptySet(),
    val dateFromMillis: Long? = null,
    val dateToMillis: Long? = null,
    val screenshotsOnly: Boolean = false,
    /** OR-ed content kinds. */
    val kinds: Set<MediaKind> = emptySet(),
    val minSizeBytes: Long? = null,
    val maxSizeBytes: Long? = null,
    val minDurationMillis: Long? = null,
    val maxDurationMillis: Long? = null,
    /** Longer of width and height, e.g. 3840 for 4K. */
    val minLongEdgePx: Int? = null,
    /** width × height. */
    val minPixels: Long? = null,
    val maxPixels: Long? = null,
    /** Case-insensitive (ASCII) substring of the file name; matched literally, wildcards are escaped. */
    val nameContains: String? = null,
    /** Only members of this stored id-set (`smart_set_member.set_key`), e.g. a smart-cleanup result. */
    val smartSetKey: String? = null,
    /** Leave out items the user chose to keep. Deck queues always do this regardless. */
    val excludeKept: Boolean = false,
    /** Leave out items already staged for deletion. Deck queues always do this regardless. */
    val excludeStaged: Boolean = false,
    /** Only photos sorted into this on-device category (schema v11). */
    val category: CategoryFilter? = null,
    /** OR-ed date ranges on top of [dateFromMillis] and [dateToMillis]; empty means no restriction. */
    val dateRanges: List<DateRange> = emptyList(),
)

/** Epoch millis, [fromMillis] inclusive and [toMillis] exclusive. */
data class DateRange(val fromMillis: Long, val toMillis: Long)

/**
 * Photos whose stored category is [key] with a score of at least [minScore], computed by classifier [version]
 * (normally `CategoryRegistry.version`; results of other versions never match). Only valid while the analysis row's
 * change stamp still matches the item.
 */
data class CategoryFilter(val key: String, val minScore: Double, val version: Int)

/** A deck's contents and order, resolved from its [DeckId]. */
data class DeckDefinition(val id: DeckId, val filter: MediaFilter, val order: DeckOrder)

/**
 * Stable identity of a deck. [key] is what gets persisted (staged_deletion.deck_key, keep_decision.deck_key,
 * swipe_action.deck_key, swipe_session.deck_key) and passed through navigation, so existing key formats must
 * never change meaning. New deck kinds add a new prefix.
 */
sealed interface DeckId {
    val key: String

    data object All : DeckId { override val key = "all" }
    data object Screenshots : DeckId { override val key = "screenshots" }
    data object Videos : DeckId { override val key = "videos" }
    data object Largest : DeckId { override val key = "largest" }
    data object Random : DeckId { override val key = "random" }

    /** Every audio file, largest first. Opened from the Audio screen (needs audio access), not from the picker. */
    data object Audio : DeckId { override val key = "audio" }

    /** The current quick round: a few random items, fixed when the round starts (see `SwipeRepository.startRound`). */
    data object Round : DeckId {
        override val key = "round"

        /** `smart_set_member.set_key` of the round's items. */
        const val SET_KEY = "swipe:round"

        /** How many items a round can have. */
        val SIZES = listOf(10, 25, 50)
    }

    /**
     * The "Decide later" pile: everything skipped with "Decide later" in any deck and not decided since. Opening it
     * offers the whole pile again (see `SwipeRepository.openSession`).
     */
    data object Later : DeckId {
        override val key = "later"

        /** `smart_set_member.set_key` of the pile's items. */
        const val SET_KEY = "swipe:later"
    }

    /** Taken on today's day and month in an earlier year. Its session starts over each day. */
    data object OnThisDay : DeckId { override val key = "on_this_day" }

    /**
     * Photos of one on-device category at its default confidence ([categoryKey] is a `PhotoCategory.key`). The key
     * carries the smart-cleanup prefix, so whatever is staged from it counts as smart cleanup in stats.
     */
    data class Category(val categoryKey: String) : DeckId {
        override val key get() = "${CategoryKeys.PREFIX}$categoryKey"
    }

    data class Folder(val bucketId: Long) : DeckId {
        override val key get() = "$FOLDER_PREFIX$bucketId"
    }

    data class Month(val year: Int, val month: Int) : DeckId {
        init {
            require(month in 1..12) { "month out of range: $month" }
        }
        override val key get() = "$MONTH_PREFIX%04d-%02d".format(java.util.Locale.ROOT, year, month)
    }

    /**
     * An arbitrary filter with an explicit order. [name] identifies a row in the `custom_deck` table:
     * `saved:<uuid>` for a named saved filter, `filter:<hash>` for an unsaved "swipe this filter" deck. The
     * definition is looked up by `DeckResolver`, not by [DeckId.definition].
     */
    data class Custom(val name: String) : DeckId {
        override val key get() = "$CUSTOM_PREFIX$name"
    }

    companion object {
        private const val FOLDER_PREFIX = "folder:"
        private const val MONTH_PREFIX = "month:"
        private const val CUSTOM_PREFIX = "custom:"
        private val MONTH_PATTERN = Regex("""(\d{4})-(\d{2})""")

        /** Fixed decks in the order the picker shows them. [Later] joins them while it has items. */
        val builtIns: List<DeckId> = listOf(All, Screenshots, Videos, Largest, Random)

        /** Parses a persisted [key]; null for unknown or malformed keys. */
        fun parse(key: String): DeckId? = when {
            key == All.key -> All
            key == Screenshots.key -> Screenshots
            key == Videos.key -> Videos
            key == Largest.key -> Largest
            key == Random.key -> Random
            key == Audio.key -> Audio
            key == Round.key -> Round
            key == Later.key -> Later
            key == OnThisDay.key -> OnThisDay
            key.startsWith(FOLDER_PREFIX) -> key.removePrefix(FOLDER_PREFIX).toLongOrNull()?.let(::Folder)
            key.startsWith(MONTH_PREFIX) -> MONTH_PATTERN.matchEntire(key.removePrefix(MONTH_PREFIX))?.let { m ->
                val (y, mo) = m.destructured
                mo.toInt().takeIf { it in 1..12 }?.let { Month(y.toInt(), it) }
            }
            key.startsWith(CUSTOM_PREFIX) && key.length > CUSTOM_PREFIX.length -> Custom(key.removePrefix(CUSTOM_PREFIX))
            key.startsWith(CategoryKeys.PREFIX) && key.length > CategoryKeys.PREFIX.length -> Category(key.removePrefix(CategoryKeys.PREFIX))
            else -> null
        }
    }
}

/**
 * Resolves the filter and order for a built-in deck. Month boundaries use [zone] so they match the month
 * labels the picker groups by; [today] is only used by [DeckId.OnThisDay]. [DeckId.Custom] decks are stored in the database and return null here; use
 * `DeckResolver`, which handles every kind of deck.
 */
fun DeckId.definition(zone: ZoneId, today: LocalDate = LocalDate.now(zone)): DeckDefinition? = when (this) {
    DeckId.All -> DeckDefinition(this, MediaFilter(), DeckOrder.NEWEST)
    // Oldest screenshots first: they are the most likely to be stale.
    DeckId.Screenshots -> DeckDefinition(this, MediaFilter(screenshotsOnly = true), DeckOrder.OLDEST)
    DeckId.Videos -> DeckDefinition(this, MediaFilter(types = setOf(MediaType.VIDEO)), DeckOrder.LARGEST)
    DeckId.Largest -> DeckDefinition(this, MediaFilter(), DeckOrder.LARGEST)
    DeckId.Random -> DeckDefinition(this, MediaFilter(), DeckOrder.RANDOM)
    DeckId.Audio -> DeckDefinition(this, MediaFilter(types = setOf(MediaType.AUDIO)), DeckOrder.LARGEST)
    DeckId.Round -> DeckDefinition(this, MediaFilter(smartSetKey = DeckId.Round.SET_KEY), DeckOrder.RANDOM)
    // Everything that can be skipped, so audio too.
    DeckId.Later -> DeckDefinition(this, MediaFilter(types = MediaType.entries.toSet(), smartSetKey = DeckId.Later.SET_KEY), DeckOrder.NEWEST)
    DeckId.OnThisDay -> DeckDefinition(this, MediaFilter(dateRanges = onThisDayRanges(today, zone)), DeckOrder.OLDEST)
    is DeckId.Folder -> DeckDefinition(this, MediaFilter(bucketIds = setOf(bucketId)), DeckOrder.NEWEST)
    is DeckId.Month -> {
        val ym = YearMonth.of(year, month)
        DeckDefinition(
            this,
            MediaFilter(
                dateFromMillis = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                dateToMillis = ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
            ),
            DeckOrder.OLDEST,
        )
    }
    // Unknown and switched-off categories have no deck (an old key then resolves to "deck gone").
    is DeckId.Category -> PhotoCategory.fromKey(categoryKey)?.takeIf(CategoryRegistry::isEnabled)?.let { category ->
        DeckDefinition(
            this,
            MediaFilter(
                types = setOf(MediaType.IMAGE),
                category = CategoryFilter(category.key, category.defaultThreshold.toDouble(), CategoryRegistry.version),
            ),
            DeckOrder.NEWEST,
        )
    }
    is DeckId.Custom -> null
}

/**
 * [today]'s day and month in every earlier year since [FIRST_YEAR], as local days in [zone]. 29 February only exists in
 * leap years; in other years its items join 28 February, so they are not left out for four years.
 */
internal fun onThisDayRanges(today: LocalDate, zone: ZoneId): List<DateRange> {
    val withLeapDay = today.monthValue == 2 && today.dayOfMonth == 28 && !today.isLeapYear
    return (FIRST_YEAR until today.year).mapNotNull { year ->
        val leap = Year.isLeap(year.toLong())
        if (today.monthValue == 2 && today.dayOfMonth == 29 && !leap) return@mapNotNull null
        val day = LocalDate.of(year, today.monthValue, today.dayOfMonth)
        DateRange(
            day.atStartOfDay(zone).toInstant().toEpochMilli(),
            day.plusDays(if (withLeapDay && leap) 2 else 1).atStartOfDay(zone).toInstant().toEpochMilli(),
        )
    }
}

private const val FIRST_YEAR = 1970
