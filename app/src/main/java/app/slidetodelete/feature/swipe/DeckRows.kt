package app.slidetodelete.feature.swipe

import androidx.annotation.StringRes
import app.slidetodelete.R

/** The parts of the Swipe tab with a heading; each gets a jump button while it has something in it. */
enum class DeckSection(@param:StringRes val title: Int, @param:StringRes val jump: Int) {
    PINNED(R.string.deck_section_pinned, R.string.deck_section_pinned),
    QUICK(R.string.deck_section_quick, R.string.deck_jump_quick),
    CATEGORIES(R.string.deck_section_categories, R.string.deck_section_categories),
    SAVED(R.string.deck_section_saved, R.string.deck_jump_saved),
    FOLDERS(R.string.deck_section_folders, R.string.deck_section_folders),
    MONTHS(R.string.deck_section_months, R.string.deck_section_months),
}

/** One row of the Swipe tab's list. */
sealed interface DeckListRow {
    val key: String

    /** Back into the last deck. Always there: a row added above the first one later would sit out of view. */
    data object Continue : DeckListRow { override val key = "continue" }
    data object Round : DeckListRow { override val key = "round" }
    data class Today(val entry: DeckEntry) : DeckListRow { override val key get() = entry.id.key }

    /** Nothing matches the search, or everything is hidden. */
    data object Nothing : DeckListRow { override val key = "nothing" }
    data class Header(val section: DeckSection) : DeckListRow { override val key get() = "header-$section" }
    data class Tiles(val section: DeckSection, val decks: List<DeckEntry>) : DeckListRow {
        override val key get() = "tiles-$section-${decks.first().id.key}"
    }
    data class Wide(val deck: DeckEntry) : DeckListRow { override val key get() = deck.id.key }
    data class Year(val year: Int, val done: Int, val total: Int) : DeckListRow { override val key get() = "year-$year" }
    data class Months(val months: List<DeckEntry>, val underYear: Boolean) : DeckListRow { override val key get() = "row-${months.first().id.key}" }
}

object DeckRows {
    /** The list from top to bottom. While [searching] only decks are listed. */
    fun of(decks: ArrangedDecks, tileColumns: Int, monthColumns: Int, searching: Boolean, canStartRound: Boolean): List<DeckListRow> = buildList {
        if (!searching) {
            add(DeckListRow.Continue)
            if (canStartRound) add(DeckListRow.Round)
        }
        decks.onThisDay?.let { add(DeckListRow.Today(it)) }
        if (decks.isEmpty) add(DeckListRow.Nothing)

        fun tiles(section: DeckSection, entries: List<DeckEntry>) {
            if (entries.isEmpty()) return
            add(DeckListRow.Header(section))
            entries.chunked(tileColumns).forEach { add(DeckListRow.Tiles(section, it)) }
        }
        tiles(DeckSection.PINNED, decks.pinned)
        tiles(DeckSection.QUICK, decks.builtIns)
        tiles(DeckSection.CATEGORIES, decks.categories)
        tiles(DeckSection.SAVED, decks.saved)
        if (decks.folders.isNotEmpty()) {
            add(DeckListRow.Header(DeckSection.FOLDERS))
            decks.folders.forEach { add(DeckListRow.Wide(it)) }
        }
        if (decks.months.isNotEmpty()) {
            add(DeckListRow.Header(DeckSection.MONTHS))
            decks.months.forEach { group ->
                if (group.year != null) add(DeckListRow.Year(group.year, group.done, group.total))
                group.months.chunked(monthColumns).forEach { add(DeckListRow.Months(it, underYear = group.year != null)) }
            }
        }
    }

    /** Where each section starts in [rows], in order. */
    fun jumps(rows: List<DeckListRow>): List<Pair<DeckSection, Int>> =
        rows.mapIndexedNotNull { index, row -> (row as? DeckListRow.Header)?.let { it.section to index } }

    /** The section the row at [index] belongs to: the last one that starts at or above it. */
    fun sectionAt(jumps: List<Pair<DeckSection, Int>>, index: Int): DeckSection? = jumps.lastOrNull { it.second <= index }?.first
}

/** How many deck tiles fit side by side: two on a phone, one with very large text, more on a wide window. */
internal fun tileColumns(availableDp: Float, fontScale: Float): Int =
    (availableDp / (MIN_DECK_TILE_DP * fontScale.coerceAtLeast(1f))).toInt().coerceIn(1, 5)

private const val MIN_DECK_TILE_DP = 148f
