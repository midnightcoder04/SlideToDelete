package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckListOptions
import app.slidetodelete.data.swipe.DeckSort
import java.text.Collator
import java.text.Normalizer
import kotlin.random.Random

/** The months of one [year] that are shown, or of every year when [year] is null. [done] and [total] count hidden ones too. */
data class MonthGroup(val year: Int?, val months: List<DeckEntry>, val done: Int, val total: Int)

/** What the Swipe tab lists after searching, hiding and sorting. */
data class ArrangedDecks(
    val onThisDay: DeckEntry?,
    /** Pinned decks of any kind; they are left out of their own section. */
    val pinned: List<DeckEntry>,
    val builtIns: List<DeckEntry>,
    val categories: List<DeckEntry>,
    val saved: List<DeckEntry>,
    val folders: List<DeckEntry>,
    val months: List<MonthGroup>,
    /** Months with nothing left to sort, out of [monthsTotal]; hidden ones count too. */
    val monthsDone: Int,
    val monthsTotal: Int,
) {
    val isEmpty: Boolean
        get() = onThisDay == null && pinned.isEmpty() && builtIns.isEmpty() && categories.isEmpty() && saved.isEmpty() && folders.isEmpty() && months.isEmpty()
}

val DeckEntry.finished: Boolean get() = undecidedCount == 0

/** How many items are kept, on the delete list or otherwise decided. */
val DeckEntry.sortedCount: Int get() = (itemCount - undecidedCount).coerceAtLeast(0)

object DeckArranger {
    /** [titleOf] gives the name a deck is shown with: searching and sorting by name use it. */
    fun arrange(decks: DeckPickerUiState, query: String, options: DeckListOptions, titleOf: (DeckEntry) -> String): ArrangedDecks {
        val words = fold(query).split(' ').filter { it.isNotEmpty() }
        fun shown(entry: DeckEntry): Boolean {
            if (options.hideFinished && entry.finished) return false
            if (words.isEmpty()) return true
            val title = fold(titleOf(entry))
            return words.all { it in title }
        }
        val every = (decks.builtIns + decks.categories + decks.saved + decks.folders + decks.months).associateBy { it.id.key }
        val pins = options.pinned.toSet()
        val pinned = options.pinned.mapNotNull(every::get)
        fun listed(entry: DeckEntry) = entry.id.key !in pins && shown(entry)
        val folders = decks.folders.filter(::listed).sortedFor(options.sort, titleOf)
        val months = decks.months.filter(::listed).sortedFor(options.sort, titleOf)
        val byYear = options.sort == DeckSort.DEFAULT || options.sort == DeckSort.DATE
        val groups = when {
            months.isEmpty() -> emptyList()
            byYear -> {
                val all = decks.months.groupBy(::yearOf)
                months.groupBy(::yearOf).map { (year, shown) ->
                    val whole = all.getValue(year)
                    MonthGroup(year, shown, whole.count { it.finished }, whole.size)
                }
            }
            else -> listOf(MonthGroup(null, months, decks.months.count { it.finished }, decks.months.size))
        }
        return ArrangedDecks(
            onThisDay = decks.onThisDay?.takeIf(::shown),
            pinned = pinned.filter(::shown),
            builtIns = decks.builtIns.filter(::listed),
            categories = decks.categories.filter(::listed),
            saved = decks.saved.filter(::listed),
            folders = folders,
            months = groups,
            monthsDone = decks.months.count { it.finished },
            monthsTotal = decks.months.size,
        )
    }

    private fun yearOf(entry: DeckEntry): Int? = (entry.id as? DeckId.Month)?.year

    /** Lists arrive in their default order: folders by size, months newest first. Sorting is stable, so ties keep it. */
    private fun List<DeckEntry>.sortedFor(sort: DeckSort, titleOf: (DeckEntry) -> String): List<DeckEntry> = when (sort) {
        DeckSort.DEFAULT -> this
        // Months carry their date in the id and already come newest first.
        DeckSort.DATE -> if (all { it.id is DeckId.Month }) this else sortedByDescending { it.latestAddedSeconds }
        DeckSort.NAME -> {
            val collator = Collator.getInstance()
            map { it to titleOf(it) }.sortedWith { a, b -> collator.compare(a.second, b.second) }.map { it.first }
        }
        DeckSort.SIZE -> sortedByDescending { it.totalBytes }
        DeckSort.LEFT -> sortedByDescending { it.undecidedCount }
    }

    /** Lower case without accents, so "cafe" finds "Café". */
    private fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase()

    private val MARKS = Regex("\\p{Mn}+")
}

/** "Surprise me": any month, folder or category that still has something to sort. */
object SurpriseDeck {
    fun pick(decks: DeckPickerUiState, random: Random = Random): DeckEntry? =
        (decks.months + decks.folders + decks.categories).filterNot { it.finished }.randomOrNull(random)
}
