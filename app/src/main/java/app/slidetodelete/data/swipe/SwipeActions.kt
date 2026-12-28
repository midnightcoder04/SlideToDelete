package app.slidetodelete.data.swipe

import app.slidetodelete.data.media.MediaType

/** The four ways a card can be swiped. Declaration order is the order buttons and settings rows are shown in. */
enum class SwipeDirection { LEFT, UP, DOWN, RIGHT;

    val vertical: Boolean get() = this == UP || this == DOWN

    /** Persisted name in the swipe-actions preference; never change. */
    val key: String get() = name.lowercase()
}

/**
 * What a direction can be set to do. [key] is persisted in the swipe-actions preference; never change it.
 *
 * [SHARE] is the only action that does not advance the card: it opens the share sheet and the card springs back with
 * no decision recorded. Every other action records a [SwipeDecision] (see [decision]) and can be undone.
 */
enum class SwipeAction(val key: String) {
    DELETE("delete"),
    KEEP("keep"),
    LATER("later"),
    SHARE("share"),
    FAVORITE("favorite"),
    MOVE_TO_ALBUM("album"),
    SHRINK("shrink"),
    ;

    /** The decision this action records, or null for [SHARE], which records nothing. */
    val decision: SwipeDecision?
        get() = when (this) {
            DELETE -> SwipeDecision.DELETE
            KEEP -> SwipeDecision.KEEP
            LATER -> SwipeDecision.LATER
            SHARE -> null
            FAVORITE -> SwipeDecision.FAVORITE
            MOVE_TO_ALBUM -> SwipeDecision.MOVE
            SHRINK -> SwipeDecision.SHRINK
        }

    val advances: Boolean get() = decision != null

    /**
     * Why this action cannot be used on an item of [type], or null when it can. Audio files cannot be favourited,
     * filed into a photo album or shrunk here; [albumAccepts] tells whether the current target album can hold [type]
     * (null when no album is chosen yet, which is not a block: the picker opens).
     */
    fun blockFor(type: MediaType, albumAccepts: Boolean? = null): ActionBlock? = when (this) {
        DELETE, KEEP, LATER, SHARE -> null
        FAVORITE, SHRINK -> ActionBlock.NOT_FOR_AUDIO.takeIf { type == MediaType.AUDIO }
        MOVE_TO_ALBUM -> when {
            type == MediaType.AUDIO -> ActionBlock.NOT_FOR_AUDIO
            albumAccepts == false -> ActionBlock.ALBUM_REFUSES_TYPE
            else -> null
        }
    }

    companion object {
        fun fromKey(key: String?): SwipeAction? = entries.firstOrNull { it.key == key }
    }
}

/**
 * How the action buttons are drawn over the swipe card (Settings > Swipe actions > Buttons on the card). [key] is
 * persisted; never change it.
 *
 * [HIDDEN] leaves only Undo (which has no gesture). Accessibility services keep every action through the card's custom
 * actions either way.
 */
enum class SwipeButtons(val key: String) {
    SMALL("small"),
    HIDDEN("hidden"),
    ;

    companion object {
        val DEFAULT = HIDDEN

        /** Null (never set) or an unknown value gives [DEFAULT]. */
        fun fromKey(key: String?): SwipeButtons = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** Why a direction is disabled for one card. */
enum class ActionBlock {
    /** Favourites, albums and shrinking are for photos and videos only. */
    NOT_FOR_AUDIO,

    /** The chosen album's top folder does not take this kind of item (e.g. a photo into Movies/). */
    ALBUM_REFUSES_TYPE,
}

/**
 * Which action each direction does. Every action sits on at most one direction; a direction may do nothing.
 *
 * Assigning an action that is already on another direction **swaps** the two directions' actions (the other direction
 * takes over what this one had, or nothing). Nothing is ever silently lost: the picker says which direction it swaps
 * with before the user confirms.
 */
class SwipeActionMap private constructor(private val byDirection: Map<SwipeDirection, SwipeAction>) {

    fun actionFor(direction: SwipeDirection): SwipeAction? = byDirection[direction]

    fun directionOf(action: SwipeAction): SwipeDirection? = byDirection.entries.firstOrNull { it.value == action }?.key

    /** The direction a recorded [decision] would be swiped now, or null when no direction does it any more. */
    fun directionOf(decision: SwipeDecision): SwipeDirection? = byDirection.entries.firstOrNull { it.value.decision == decision }?.key

    /** Directions that do something, in [SwipeDirection] order. */
    val assigned: List<Pair<SwipeDirection, SwipeAction>>
        get() = SwipeDirection.entries.mapNotNull { d -> byDirection[d]?.let { d to it } }

    val isDefault: Boolean get() = this == DEFAULT

    /**
     * [direction] does [action] from now on (null: nothing). If [action] was on another direction, that direction gets
     * this direction's previous action (a swap), or nothing when this direction had none.
     */
    fun assign(direction: SwipeDirection, action: SwipeAction?): SwipeActionMap {
        val updated = byDirection.toMutableMap()
        val previous = updated[direction]
        if (action == null) {
            updated.remove(direction)
            return SwipeActionMap(updated)
        }
        val otherDirection = directionOf(action)?.takeIf { it != direction }
        updated[direction] = action
        if (otherDirection != null) {
            if (previous != null) updated[otherDirection] = previous else updated.remove(otherDirection)
        }
        return SwipeActionMap(updated)
    }

    /** The direction [action] would be taken from if assigned to [direction] (for the "swaps with" note), or null. */
    fun swapPartner(direction: SwipeDirection, action: SwipeAction): SwipeDirection? = directionOf(action)?.takeIf { it != direction }

    /** "left=delete,up=later,down=share,right=keep"; directions doing nothing are written as "none". */
    fun encode(): String = SwipeDirection.entries.joinToString(",") { d -> "${d.key}=${byDirection[d]?.key ?: NONE}" }

    override fun equals(other: Any?): Boolean = other is SwipeActionMap && other.byDirection == byDirection

    override fun hashCode(): Int = byDirection.hashCode()

    override fun toString(): String = encode()

    companion object {
        private const val NONE = "none"

        /** Left delete, right keep, up later, down share. */
        val DEFAULT = SwipeActionMap(
            mapOf(
                SwipeDirection.LEFT to SwipeAction.DELETE,
                SwipeDirection.RIGHT to SwipeAction.KEEP,
                SwipeDirection.UP to SwipeAction.LATER,
                SwipeDirection.DOWN to SwipeAction.SHARE,
            ),
        )

        fun of(vararg pairs: Pair<SwipeDirection, SwipeAction>): SwipeActionMap =
            pairs.fold(SwipeActionMap(emptyMap())) { map, (d, a) -> map.assign(d, a) }

        /**
         * Reads [encode]'s format. Null or blank (never set) gives [DEFAULT]. Unknown directions and actions are
         * ignored; if a damaged value names one action twice, the first direction keeps it and the later one does nothing.
         */
        fun decode(text: String?): SwipeActionMap {
            if (text.isNullOrBlank()) return DEFAULT
            val map = LinkedHashMap<SwipeDirection, SwipeAction>()
            text.split(',').forEach { part ->
                val (dKey, aKey) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@forEach
                val direction = SwipeDirection.entries.firstOrNull { it.key == dKey.trim() } ?: return@forEach
                val action = SwipeAction.fromKey(aKey.trim()) ?: return@forEach
                if (direction !in map && action !in map.values) map[direction] = action
            }
            return SwipeActionMap(map)
        }
    }
}
