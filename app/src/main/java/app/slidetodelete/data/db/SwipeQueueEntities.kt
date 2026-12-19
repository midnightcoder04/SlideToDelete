package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import app.slidetodelete.data.media.MediaType
import kotlinx.coroutines.flow.Flow

/** State of a favourite asked for by a swipe. Stored by name; never rename. */
enum class FavoriteRequestState {
    /** Waiting for the batched system request. */
    PENDING,

    /** The user declined the system request; the app still treats the item as a favourite (protected). */
    DECLINED,
}

/**
 * "Add to favourites" from a swipe (schema v12). The app treats the item as a favourite at once (see
 * [MediaSql.IS_PROTECTED]); the system favourite is set later, for every pending row in one
 * `MediaStore.createFavoriteRequest`. Rows are removed once MediaStore reports the item as a favourite (the index's
 * is_favorite is set in the same transaction, so protection never lapses) or when the swipe is undone. Like the other
 * decision tables there is no foreign key to media_item.
 */
@Entity(tableName = "favorite_request", indices = [Index("state")])
data class FavoriteRequestEntity(
    @PrimaryKey @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "deck_key") val deckKey: String,
    val state: FavoriteRequestState,
    @ColumnInfo(name = "queued_at_millis") val queuedAtMillis: Long,
)

/**
 * "Move to an album" from a swipe (schema v12): [relativePath] is the target RELATIVE_PATH, [albumName] what the user
 * saw. Applied in one write request for all rows by `data/move/AlbumMoveEngine`; every row is removed after an apply
 * run, moved or not (an item that was not moved simply stays kept where it was), or when the swipe is undone.
 */
@Entity(tableName = "album_move")
data class AlbumMoveEntity(
    @PrimaryKey @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "deck_key") val deckKey: String,
    @ColumnInfo(name = "relative_path") val relativePath: String,
    @ColumnInfo(name = "album_name") val albumName: String,
    @ColumnInfo(name = "queued_at_millis") val queuedAtMillis: Long,
)

/** A pending favourite with the item's URI from the index. */
data class FavoriteRequestRow(
    @ColumnInfo(name = "media_id") val mediaId: Long,
    val uri: String,
)

/** A queued album move with the item's URI and type from the index. */
data class AlbumMoveRow(
    @ColumnInfo(name = "media_id") val mediaId: Long,
    val uri: String,
    @ColumnInfo(name = "media_type") val mediaType: MediaType,
    @ColumnInfo(name = "relative_path") val relativePath: String,
    @ColumnInfo(name = "album_name") val albumName: String,
)

/** How much waits for the batched system requests. */
data class PendingCounts(
    @ColumnInfo(name = "favorites") val favorites: Int,
    @ColumnInfo(name = "moves") val moves: Int,
) {
    val isEmpty: Boolean get() = favorites == 0 && moves == 0
}

/** An indexed photo/video album, for the "Move to an album" picker. */
data class AlbumChoiceRow(
    @ColumnInfo(name = "bucket_id") val bucketId: Long,
    @ColumnInfo(name = "bucket_name") val bucketName: String?,
    @ColumnInfo(name = "relative_path") val relativePath: String,
    @ColumnInfo(name = "item_count") val itemCount: Int,
)

/** The favourite and album-move queues of the swipe actions. Never touches files. */
@Dao
interface SwipeQueueDao {

    @Upsert
    suspend fun upsertFavorite(row: FavoriteRequestEntity)

    @Query("DELETE FROM favorite_request WHERE media_id IN (:ids)")
    suspend fun deleteFavorites(ids: List<Long>)

    @Query("UPDATE favorite_request SET state = 'DECLINED' WHERE media_id IN (:ids)")
    suspend fun markFavoritesDeclined(ids: List<Long>)

    /** Pending favourites whose item is still indexed. */
    @Query(
        "SELECT f.media_id AS media_id, m.uri AS uri FROM favorite_request f INNER JOIN media_item m ON m.id = f.media_id " +
            "WHERE f.state = 'PENDING' ORDER BY f.queued_at_millis, f.media_id",
    )
    suspend fun pendingFavorites(): List<FavoriteRequestRow>

    /** Mirrors a favourite MediaStore just confirmed, until the next index sync reads it itself. */
    @Query("UPDATE media_item SET is_favorite = 1 WHERE id IN (:ids)")
    suspend fun markIndexedFavorite(ids: List<Long>)

    @Upsert
    suspend fun upsertMove(row: AlbumMoveEntity)

    @Query("DELETE FROM album_move WHERE media_id IN (:ids)")
    suspend fun deleteMoves(ids: List<Long>)

    @Query(
        "SELECT a.media_id AS media_id, m.uri AS uri, m.media_type AS media_type, a.relative_path AS relative_path, " +
            "a.album_name AS album_name FROM album_move a INNER JOIN media_item m ON m.id = a.media_id " +
            "ORDER BY a.queued_at_millis, a.media_id",
    )
    suspend fun pendingMoves(): List<AlbumMoveRow>

    /** Queued rows whose item left the index; dropped by the apply run. */
    @Query("SELECT media_id FROM album_move WHERE media_id NOT IN (SELECT id FROM media_item)")
    suspend fun orphanMoves(): List<Long>

    @Query("SELECT media_id FROM favorite_request WHERE state = 'PENDING' AND media_id NOT IN (SELECT id FROM media_item)")
    suspend fun orphanFavorites(): List<Long>

    @Query(
        "SELECT (SELECT COUNT(*) FROM favorite_request f INNER JOIN media_item m ON m.id = f.media_id WHERE f.state = 'PENDING') AS favorites, " +
            "(SELECT COUNT(*) FROM album_move a INNER JOIN media_item m ON m.id = a.media_id) AS moves",
    )
    fun observePendingCounts(): Flow<PendingCounts>

    @Query(
        """
        SELECT m.bucket_id AS bucket_id, MAX(m.bucket_name) AS bucket_name, MIN(m.relative_path) AS relative_path, COUNT(*) AS item_count
        FROM media_item m WHERE m.bucket_id IS NOT NULL AND m.relative_path IS NOT NULL AND ${MediaSql.IS_VISUAL}
        GROUP BY m.bucket_id ORDER BY bucket_name COLLATE NOCASE ASC, m.bucket_id ASC
        """,
    )
    fun observeAlbumChoices(): Flow<List<AlbumChoiceRow>>
}
