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

/** Which action each direction does. Several directions may do the same; a direction may do nothing. */
class SwipeActionMap private constructor(private val byDirection: Map<SwipeDirection, SwipeAction>) {

    fun actionFor(direction: SwipeDirection): SwipeAction? = byDirection[direction]

    /** The first direction, in [SwipeDirection] order, that does [action]. */
    fun directionOf(action: SwipeAction): SwipeDirection? = assigned.firstOrNull { it.second == action }?.first

    /** The first direction a recorded [decision] would be swiped now, or null when no direction does it any more. */
    fun directionOf(decision: SwipeDecision): SwipeDirection? = assigned.firstOrNull { it.second.decision == decision }?.first

    /** Directions that do something, in [SwipeDirection] order. */
    val assigned: List<Pair<SwipeDirection, SwipeAction>>
        get() = SwipeDirection.entries.mapNotNull { d -> byDirection[d]?.let { d to it } }

    /** [assigned] with every action once, on its first direction: for buttons and accessibility actions. */
    val distinct: List<Pair<SwipeDirection, SwipeAction>> get() = assigned.distinctBy { it.second }

    val isDefault: Boolean get() = this == DEFAULT

    /**
     * Whether favourites take the place of "Decide later" (the switch in Settings). Null when the question makes no
     * sense: no direction does either, or the user put both on directions of their own.
     */
    val favoriteInsteadOfLater: Boolean?
        get() {
            val favorite = directionOf(SwipeAction.FAVORITE) != null
            return favorite.takeIf { favorite != (directionOf(SwipeAction.LATER) != null) }
        }

    /** Every direction with "Decide later" adds to favourites from now on, or the other way round. */
    fun withFavoriteInsteadOfLater(on: Boolean): SwipeActionMap {
        val (from, to) = if (on) SwipeAction.LATER to SwipeAction.FAVORITE else SwipeAction.FAVORITE to SwipeAction.LATER
        return SwipeActionMap(byDirection.mapValues { (_, action) -> if (action == from) to else action })
    }

    /** [direction] does [action] from now on (null: nothing). The other directions stay as they are. */
    fun assign(direction: SwipeDirection, action: SwipeAction?): SwipeActionMap =
        SwipeActionMap(if (action == null) byDirection - direction else byDirection + (direction to action))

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
         * ignored; of a direction named twice the first one counts.
         */
        fun decode(text: String?): SwipeActionMap {
            if (text.isNullOrBlank()) return DEFAULT
            val map = LinkedHashMap<SwipeDirection, SwipeAction>()
            text.split(',').forEach { part ->
                val (dKey, aKey) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@forEach
                val direction = SwipeDirection.entries.firstOrNull { it.key == dKey.trim() } ?: return@forEach
                val action = SwipeAction.fromKey(aKey.trim()) ?: return@forEach
                map.putIfAbsent(direction, action)
            }
            return SwipeActionMap(map)
        }
    }
}
