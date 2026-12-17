package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// Tables reserved for Phase 2 (swipe). Created now so the first shipped schema already has them; Phase 2
// owns their DAOs and may reshape them with a Room auto-migration (schemas are exported to app/schemas).
// No foreign key to media_item on purpose: re-indexing must never cascade-delete user decisions.

/** An item the user swiped left on; nothing is deleted until the review screen commits the batch. */
@Entity(tableName = "staged_deletion", indices = [Index("staged_at_millis")])
data class StagedDeletionEntity(
    @PrimaryKey @ColumnInfo(name = "media_id") val mediaId: Long,
    /** Ordering for the persisted undo stack. */
    @ColumnInfo(name = "staged_at_millis") val stagedAtMillis: Long,
    /** Deck the item was staged from, e.g. "folder:123" or "screenshots". */
    @ColumnInfo(name = "deck_key") val deckKey: String,
)

/** An item the user chose to keep, so it does not resurface in that deck. Resettable per deck. */
@Entity(tableName = "keep_decision", indices = [Index("deck_key")])
data class KeepDecisionEntity(
    @PrimaryKey @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "decided_at_millis") val decidedAtMillis: Long,
    @ColumnInfo(name = "deck_key") val deckKey: String,
)
