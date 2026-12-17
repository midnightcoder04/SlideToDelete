package app.slidetodelete.data.browse

/**
 * The browser's multi-selection. It never lists every selected item: "select all" flips to [AllExcept], which
 * means "whatever currently matches the filter, minus these", and is resolved against the database only when
 * an action runs. Both forms carry the size of each listed item (known from the row the user touched), so
 * counts and totals can be shown without a query per change.
 *
 * Changing the filter must reset the selection (the browser does), because [AllExcept] is relative to it.
 */
sealed interface Selection {

    /** Exactly these items (id to size in bytes). */
    data class Only(val items: Map<Long, Long>) : Selection

    /** Every item matching the current filter except these (id to size in bytes). */
    data class AllExcept(val excluded: Map<Long, Long>) : Selection

    fun isSelected(id: Long): Boolean = when (this) {
        is Only -> id in items
        is AllExcept -> id !in excluded
    }

    /** True while the browser should show its selection UI. */
    val active: Boolean get() = this is AllExcept || (this is Only && items.isNotEmpty())

    /** Marks every item in [rows] (id to size) as selected or not. */
    fun with(rows: Map<Long, Long>, selected: Boolean): Selection = when (this) {
        is Only -> Only(if (selected) items + rows else items - rows.keys)
        is AllExcept -> AllExcept(if (selected) excluded - rows.keys else excluded + rows)
    }

    fun toggle(id: Long, sizeBytes: Long): Selection = with(mapOf(id to sizeBytes), !isSelected(id))

    /** Selected becomes unselected and vice versa, over everything matching the filter. */
    fun invert(): Selection = when (this) {
        is Only -> AllExcept(items)
        is AllExcept -> Only(excluded)
    }

    /** Number of selected items, given how many items match the filter. */
    fun count(matchingCount: Int): Int = when (this) {
        is Only -> items.size
        is AllExcept -> (matchingCount - excluded.size).coerceAtLeast(0)
    }

    /** Bytes of the selected items, given the total size of everything matching the filter. */
    fun bytes(matchingBytes: Long): Long = when (this) {
        is Only -> items.values.sum()
        is AllExcept -> (matchingBytes - excluded.values.sum()).coerceAtLeast(0L)
    }

    /**
     * The selected ids, given [matchingIds] (everything the filter matches now, in display order). Explicit
     * selections are returned as they are; the caller drops ids that left the index.
     */
    fun resolve(matchingIds: List<Long>): List<Long> = when (this) {
        is Only -> items.keys.toList()
        is AllExcept -> matchingIds.filter { it !in excluded }
    }

    companion object {
        val None: Selection = Only(emptyMap())
        val All: Selection = AllExcept(emptyMap())
    }
}
