package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A MediaStore bucket (album/folder) the user protected: nothing in it is ever proposed for deletion or shrinking, and
 * it cannot be staged (see [MediaSql.IS_PROTECTED] and [MediaSql.REFUSE_PROTECTED_STAGING_TRIGGER]). Added in v8.
 */
@Entity(tableName = "protected_bucket")
data class ProtectedBucketEntity(
    @PrimaryKey @ColumnInfo(name = "bucket_id") val bucketId: Long,
    /** Name when it was protected, so the settings list can show the album even after it left the index. */
    @ColumnInfo(name = "bucket_name") val bucketName: String?,
    @ColumnInfo(name = "added_at_millis") val addedAtMillis: Long,
)

/**
 * The protection switches, a single row with [id] = [ROW_ID]. Kept in the database rather than in preferences
 * because the SQL that proposes items reads it ([MediaSql.PROTECT_FAVORITES_ON]): every observed query re-runs by
 * itself when it changes. A missing row means the defaults (favourites protected). Added in v8.
 */
@Entity(tableName = "protection_setting")
data class ProtectionSettingEntity(
    @PrimaryKey val id: Int = ROW_ID,
    @ColumnInfo(name = "protect_favorites") val protectFavorites: Boolean,
) {
    companion object {
        const val ROW_ID = 1
    }
}
