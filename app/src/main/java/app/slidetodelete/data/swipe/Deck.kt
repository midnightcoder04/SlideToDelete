package app.slidetodelete.data.swipe

import app.slidetodelete.data.media.MediaType
import java.time.YearMonth
import java.time.ZoneId

/** What a swipe does to an item. */
enum class SwipeDecision { DELETE, KEEP, LATER }

/** Order in which a deck presents its items. Every order has a deterministic tie-break on id. */
enum class DeckOrder { NEWEST, OLDEST, LARGEST, RANDOM }

/**
 * Which indexed items a deck contains. Empty sets mean "no restriction". Dates are compared against the
 * item's effective date (date taken, else modified, else added) as epoch millis, [dateFromMillis] inclusive
 * and [dateToMillis] exclusive.
 *
 * Phase 3's browser builds one of these from its filter UI and feeds it in as a [DeckId.Custom] deck.
 */
data class MediaFilter(
    val types: Set<MediaType> = emptySet(),
    val bucketIds: Set<Long> = emptySet(),
    val dateFromMillis: Long? = null,
    val dateToMillis: Long? = null,
    val screenshotsOnly: Boolean = false,
)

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
     * An arbitrary filter with an explicit order, for Phase 3's "swipe this filter". [name] is a caller-chosen
     * stable identifier (e.g. a saved filter's id); the definition itself is supplied by the caller, see
     * [DeckId.definition]. Not produced by any Phase 2 screen.
     */
    data class Custom(val name: String) : DeckId {
        override val key get() = "$CUSTOM_PREFIX$name"
    }

    companion object {
        private const val FOLDER_PREFIX = "folder:"
        private const val MONTH_PREFIX = "month:"
        private const val CUSTOM_PREFIX = "custom:"
        private val MONTH_PATTERN = Regex("""(\d{4})-(\d{2})""")

        /** Fixed decks in the order the picker shows them. */
        val builtIns: List<DeckId> = listOf(All, Screenshots, Videos, Largest, Random)

        /** Parses a persisted [key]; null for unknown or malformed keys. */
        fun parse(key: String): DeckId? = when {
            key == All.key -> All
            key == Screenshots.key -> Screenshots
            key == Videos.key -> Videos
            key == Largest.key -> Largest
            key == Random.key -> Random
            key.startsWith(FOLDER_PREFIX) -> key.removePrefix(FOLDER_PREFIX).toLongOrNull()?.let(::Folder)
            key.startsWith(MONTH_PREFIX) -> MONTH_PATTERN.matchEntire(key.removePrefix(MONTH_PREFIX))?.let { m ->
                val (y, mo) = m.destructured
                mo.toInt().takeIf { it in 1..12 }?.let { Month(y.toInt(), it) }
            }
            key.startsWith(CUSTOM_PREFIX) && key.length > CUSTOM_PREFIX.length -> Custom(key.removePrefix(CUSTOM_PREFIX))
            else -> null
        }
    }
}

/**
 * Resolves the filter and order for a built-in deck. Month boundaries use [zone] so they match the month
 * labels the picker groups by. [Custom] decks have no built-in definition and return null; their owner
 * (Phase 3) supplies one.
 */
fun DeckId.definition(zone: ZoneId): DeckDefinition? = when (this) {
    DeckId.All -> DeckDefinition(this, MediaFilter(), DeckOrder.NEWEST)
    // Oldest screenshots first: they are the most likely to be stale.
    DeckId.Screenshots -> DeckDefinition(this, MediaFilter(screenshotsOnly = true), DeckOrder.OLDEST)
    DeckId.Videos -> DeckDefinition(this, MediaFilter(types = setOf(MediaType.VIDEO)), DeckOrder.LARGEST)
    DeckId.Largest -> DeckDefinition(this, MediaFilter(), DeckOrder.LARGEST)
    DeckId.Random -> DeckDefinition(this, MediaFilter(), DeckOrder.RANDOM)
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
    is DeckId.Custom -> null
}
