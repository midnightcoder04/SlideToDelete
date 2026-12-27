package app.slidetodelete.data.smart

/**
 * One group of the "one group at a time" view: identical copies ([exact]) or similar shots. [suggestedId] is the one that
 * stays unless the user chooses otherwise. "Marked" means it goes on the delete list with the group's main button.
 */
data class CleanupGroup(
    val key: String,
    val items: List<SmartItem>,
    val suggestedId: Long,
    val exact: Boolean,
    val sharpness: Map<Long, Double?> = emptyMap(),
) {
    val ids: Set<Long> get() = items.mapTo(LinkedHashSet()) { it.id }

    /** What is marked when the group appears: everything but the suggested one and what is kept or protected. */
    val defaultMarks: Set<Long> get() = items.filter { it.id != suggestedId && !it.isSpared }.mapTo(LinkedHashSet()) { it.id }

    /** What the group frees as suggested. */
    val defaultBytes: Long get() = defaultMarks.let { marks -> items.filter { it.id in marks }.sumOf { it.item.sizeBytes } }

    /**
     * [marks] without anything that has to stay: kept and protected items never go on the delete list, and of identical
     * copies one always stays.
     */
    fun safeMarks(marks: Set<Long>): Set<Long> {
        val allowed = items.filter { it.id in marks && !it.isSpared }.mapTo(LinkedHashSet()) { it.id }
        if (exact && allowed.size == items.size) allowed -= if (suggestedId in allowed) suggestedId else allowed.first()
        return allowed
    }

    /** [marks] with [id] switched, or null when it has to stay (see [safeMarks]). */
    fun toggled(marks: Set<Long>, id: Long): Set<Long>? {
        if (id in marks) return marks - id
        val item = items.firstOrNull { it.id == id } ?: return null
        if (item.isSpared || (exact && items.all { it.id == id || it.id in marks })) return null
        return marks + id
    }

    companion object {
        fun of(group: DuplicateGroup, keeperId: Long = group.defaultKeeperId) =
            CleanupGroup(group.hash, group.items, keeperId, exact = true)

        fun of(group: SimilarGroup) = CleanupGroup(group.key.toString(), group.items, group.bestId, exact = false, group.sharpness)
    }
}

/** What was done with a group. [ids] are the items this step put on the delete list or marked as kept, so undo is exact. */
data class GroupStep(val group: CleanupGroup, val kind: Kind, val ids: List<Long> = emptyList()) {
    enum class Kind { DELETED, KEPT, SKIPPED }
}

/**
 * The groups still to look at, in a stable order, and the steps already taken. Results keep arriving while photos are being
 * analysed and change after every step, so [updated] fits a new list in without moving the group on screen.
 */
data class GroupQueue(
    val waiting: List<CleanupGroup> = emptyList(),
    val steps: List<GroupStep> = emptyList(),
    /** Marks the user changed, by group key. */
    val marks: Map<String, Set<Long>> = emptyMap(),
    /** Brought back by [undone]; the results may not contain it again yet. */
    private val restored: CleanupGroup? = null,
) {
    val current: CleanupGroup? get() = waiting.firstOrNull()
    val next: CleanupGroup? get() = waiting.getOrNull(1)
    val position: Int get() = steps.size + 1
    val total: Int get() = steps.size + waiting.size
    val skipped: Int get() = steps.count { it.kind == GroupStep.Kind.SKIPPED }

    fun marksOf(group: CleanupGroup): Set<Long> = group.safeMarks(marks[group.key] ?: group.defaultMarks)

    fun withMarks(group: CleanupGroup, value: Set<Long>): GroupQueue = copy(marks = marks + (group.key to group.safeMarks(value)))

    /** Takes over new results, leaving out groups with nothing to remove and what is left of groups already dealt with. */
    fun updated(groups: List<CleanupGroup>): GroupQueue {
        val handled = steps.map { it.group.ids }
        val open = groups.filter { group ->
            group.defaultMarks.isNotEmpty() && handled.none { it.containsAll(group.ids) }
        }
        val place = HashMap<Long, Int>()
        waiting.forEachIndexed { index, group -> group.ids.forEach { place.putIfAbsent(it, index) } }
        val sorted = open.sortedBy { group -> group.ids.minOf { place[it] ?: Int.MAX_VALUE } }
        val back = restored?.takeIf { r -> sorted.none { it.ids.containsAll(r.ids) } }
        val rest = if (back == null) sorted else listOf(back) + sorted.filter { group -> group.ids.none { it in back.ids } }
        return copy(waiting = rest, restored = back)
    }

    fun stepped(step: GroupStep): GroupQueue = copy(
        waiting = waiting.filter { it.key != step.group.key },
        steps = steps + step,
        restored = restored?.takeIf { it.key != step.group.key },
    )

    /** Takes the last step back: its group is on screen again, with its marks. */
    fun undone(): GroupQueue {
        val step = steps.lastOrNull() ?: return this
        return copy(
            waiting = listOf(step.group) + waiting.filter { it.key != step.group.key },
            steps = steps.dropLast(1),
            restored = step.group.takeIf { step.kind != GroupStep.Kind.SKIPPED },
        )
    }

    /** Puts the skipped groups back in line. */
    fun withSkippedAgain(): GroupQueue {
        val (again, done) = steps.partition { it.kind == GroupStep.Kind.SKIPPED }
        return copy(waiting = waiting + again.map { it.group }, steps = done)
    }
}

/**
 * Comparing two at a time: the one that is kept meets the next until none is left. The winner stays on its side, so the
 * eye only has to follow the other one.
 */
data class CompareRun(
    val left: SmartItem,
    val right: SmartItem,
    val waiting: List<SmartItem>,
    val losers: Set<Long> = emptySet(),
    private val previous: CompareRun? = null,
) {
    val round: Int get() = generateSequence(this) { it.previous }.count()
    val rounds: Int get() = round + waiting.size
    val canUndo: Boolean get() = previous != null

    fun undone(): CompareRun = previous ?: this

    /** The outcome of keeping [winnerId]; a kept or protected photo can lose the round but never goes on the list. */
    fun choose(winnerId: Long): Outcome {
        val loser = if (winnerId == left.id) right else left
        return advance(winnerId, if (loser.isSpared) losers else losers + loser.id)
    }

    /** Neither goes; the left one stays to meet the next. */
    fun keepBoth(): Outcome = advance(left.id, losers)

    private fun advance(stayingId: Long, losers: Set<Long>): Outcome {
        val next = waiting.firstOrNull() ?: return Outcome.Done(losers)
        val rest = waiting.drop(1)
        return Outcome.Next(
            if (stayingId == left.id) {
                copy(right = next, waiting = rest, losers = losers, previous = this)
            } else {
                copy(left = next, waiting = rest, losers = losers, previous = this)
            },
        )
    }

    sealed interface Outcome {
        data class Next(val run: CompareRun) : Outcome
        data class Done(val losers: Set<Long>) : Outcome
    }

    companion object {
        /** Starts with the suggested one on the left. Null when there is nothing to compare. */
        fun of(group: CleanupGroup): CompareRun? {
            if (group.items.size < 2) return null
            val ordered = group.items.sortedByDescending { it.id == group.suggestedId }
            return CompareRun(ordered[0], ordered[1], ordered.drop(2))
        }
    }
}
