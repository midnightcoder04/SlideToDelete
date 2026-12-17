package app.slidetodelete.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Schema history (exported to app/schemas):
 * - v1: media_item, staged_deletion, keep_decision.
 * - v2: adds swipe_action (persisted undo history) and swipe_session (per-deck session state).
 */
@Database(
    entities = [
        MediaEntity::class,
        StagedDeletionEntity::class,
        KeepDecisionEntity::class,
        SwipeActionEntity::class,
        SwipeSessionEntity::class,
    ],
    version = 2,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao
    abstract fun swipeDao(): SwipeDao

    companion object {
        const val NAME = "slidetodelete.db"
    }
}
