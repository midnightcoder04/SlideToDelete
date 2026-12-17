package app.slidetodelete.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        MediaEntity::class,
        StagedDeletionEntity::class,
        KeepDecisionEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao

    companion object {
        const val NAME = "slidetodelete.db"
    }
}
