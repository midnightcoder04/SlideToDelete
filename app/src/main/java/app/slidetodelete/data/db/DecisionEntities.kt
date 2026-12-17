package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.slidetodelete.data.swipe.SwipeDecision

// User decisions made while swiping. No foreign key to media_item on purpose: re-indexing must never
// cascade-delete user decisions. Rows whose media has left the index are ignored by joins and cleared
// when a commit finds the item gone.

/** An item the user swiped left on; nothing is deleted until the review screen commits the batch. */
@Entity(tableName = "staged_deletion", indices = [Index("staged_at_millis")])
data class StagedDeletionEntity(
    @PrimaryKey @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "staged_at_millis") val stagedAtMillis: Long,
    /** Deck the item was staged from, e.g. "folder:123" or "screenshots". */
    @ColumnInfo(name = "deck_key") val deckKey: String,
)

/** An item the user chose to keep. Kept items are left out of every deck until keeps are reset. */
@Entity(tableName = "keep_decision", indices = [Index("deck_key")])
data class KeepDecisionEntity(
    @PrimaryKey @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "decided_at_millis") val decidedAtMillis: Long,
    @ColumnInfo(name = "deck_key") val deckKey: String,
)

/**
 * One swipe in the current session of a deck, oldest first by [id]. This is the persisted undo stack:
 * undo pops the newest row for the deck. LATER rows also hide the item for the rest of the session.
 * Added in schema v2.
 */
@Entity(
    tableName = "swipe_action",
    indices = [Index(value = ["deck_key", "id"]), Index("media_id")],
)
data class SwipeActionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "deck_key") val deckKey: String,
    @ColumnInfo(name = "media_id") val mediaId: Long,
    val decision: SwipeDecision,
    @ColumnInfo(name = "created_at_millis") val createdAtMillis: Long,
)

/**
 * The open session of a deck. A session lasts until the user restarts it (which brings skipped items back
 * and clears its undo history), so it survives leaving the screen and process death. [randomSeed] keeps
 * the random deck's order stable for the whole session. Added in schema v2.
 */
@Entity(tableName = "swipe_session")
data class SwipeSessionEntity(
    @PrimaryKey @ColumnInfo(name = "deck_key") val deckKey: String,
    @ColumnInfo(name = "started_at_millis") val startedAtMillis: Long,
    @ColumnInfo(name = "random_seed") val randomSeed: Long,
)
