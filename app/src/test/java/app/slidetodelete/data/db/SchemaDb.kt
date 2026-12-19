package app.slidetodelete.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.swipe.SqlQuery
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * An in-memory SQLite database created from one of the Room schemas exported to app/schemas, so tests run the
 * app's real SQL against the real tables. Unit tests run with the module directory as working directory.
 */
class SchemaDb(version: Int) : AutoCloseable {

    val connection: SQLiteConnection = BundledSQLiteDriver().open(":memory:")

    init {
        create(connection, version)
    }

    override fun close() = connection.close()

    fun exec(sql: String) = connection.execSQL(sql)

    fun media(
        id: Long,
        type: MediaType = MediaType.IMAGE,
        size: Long = 100,
        takenMillis: Long? = 1_000_000L + id,
        name: String = "IMG_$id.jpg",
        bucketId: Long? = 1,
        bucketName: String? = "Camera",
        path: String? = "DCIM/Camera/",
        mime: String? = when (type) {
            MediaType.IMAGE -> "image/jpeg"
            MediaType.VIDEO -> "video/mp4"
            MediaType.AUDIO -> "audio/mpeg"
        },
        width: Int? = 4000,
        height: Int? = 3000,
        durationMillis: Long? = null,
        addedSeconds: Long = 500,
        modifiedSeconds: Long = 0,
        favorite: Boolean = false,
        audioKind: String? = if (type == MediaType.AUDIO) "MUSIC" else null,
    ) {
        // Since v7 the effective date is stored; fill it exactly as MediaEntity does.
        val stored = hasColumn("media_item", "effective_date_millis")
        connection.prepare(
            "INSERT INTO media_item (id, media_type, uri, display_name, size_bytes, date_taken_millis, date_added_seconds, " +
                "date_modified_seconds, bucket_id, bucket_name, relative_path, mime_type, width, height, duration_millis" +
                (if (stored) ", effective_date_millis) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)" else ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"),
        ).use { st ->
            st.bindLong(1, id)
            st.bindText(2, type.name)
            st.bindText(3, "content://media/external/${if (type == MediaType.AUDIO) "audio" else "images"}/media/$id")
            st.bindText(4, name)
            st.bindLong(5, size)
            st.bindNullable(6, takenMillis)
            st.bindLong(7, addedSeconds)
            st.bindLong(8, modifiedSeconds)
            st.bindNullable(9, bucketId)
            st.bindNullable(10, bucketName)
            st.bindNullable(11, path)
            st.bindNullable(12, mime)
            st.bindNullable(13, width?.toLong())
            st.bindNullable(14, height?.toLong())
            st.bindNullable(15, durationMillis)
            if (stored) st.bindLong(16, takenMillis ?: ((if (modifiedSeconds > 0) modifiedSeconds else addedSeconds) * 1000))
            st.step()
        }
        // v8 columns (is_favorite has a default; audio_kind is NULL for photos and videos).
        if (favorite) exec("UPDATE media_item SET is_favorite = 1 WHERE id = $id")
        if (audioKind != null) exec("UPDATE media_item SET audio_kind = '$audioKind' WHERE id = $id")
    }

    /** v8: protects an album. */
    fun protectBucket(bucketId: Long, name: String? = null) =
        exec("INSERT OR REPLACE INTO protected_bucket (bucket_id, bucket_name, added_at_millis) VALUES ($bucketId, ${name?.let { "'$it'" } ?: "NULL"}, 1)")

    /** v8: the "Protect favourites" switch (no row means on). */
    fun setProtectFavorites(enabled: Boolean) =
        exec("INSERT OR REPLACE INTO protection_setting (id, protect_favorites) VALUES (1, ${if (enabled) 1 else 0})")

    /** v8: the staging guard the app creates on every open (triggers are not part of the exported schema). */
    fun installStagingGuard() = exec(MediaSql.REFUSE_PROTECTED_STAGING_TRIGGER)

    fun hasColumn(table: String, column: String): Boolean =
        connection.prepare("PRAGMA table_info(`$table`)").use { st ->
            var found = false
            while (st.step()) if (st.getText(1) == column) found = true
            found
        }

    fun keep(id: Long, deck: String = "all") =
        exec("INSERT INTO keep_decision (media_id, decided_at_millis, deck_key) VALUES ($id, 1, '$deck')")

    fun stage(id: Long, deck: String = "all") =
        exec("INSERT INTO staged_deletion (media_id, staged_at_millis, deck_key) VALUES ($id, 1, '$deck')")

    /** First column of every row as a Long. */
    fun longs(q: SqlQuery): List<Long> = query(q) { getLong(0) }

    fun <T> query(q: SqlQuery, row: SQLiteStatement.() -> T): List<T> = connection.prepare(q.sql).use { st ->
        q.args.forEachIndexed { i, a -> st.bindArg(i + 1, a) }
        buildList { while (st.step()) add(st.row()) }
    }

    fun longs(sql: String): List<Long> = longs(SqlQuery(sql, emptyList()))

    companion object {
        fun schemaFile(version: Int) = File("schemas/app.slidetodelete.data.db.AppDatabase/$version.json")

        /** Creates every table and index of the exported schema [version] in [connection]. */
        fun create(connection: SQLiteConnection, version: Int) {
            val schema = Json.parseToJsonElement(schemaFile(version).readText()).jsonObject.getValue("database").jsonObject
            for (entity in schema.getValue("entities").jsonArray) {
                val e = entity.jsonObject
                val table = e.getValue("tableName").jsonPrimitive.content
                connection.execSQL(e.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                e["indices"]?.jsonArray?.forEach {
                    connection.execSQL(it.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
        }

        fun SQLiteStatement.bindArg(index: Int, arg: Any) = when (arg) {
            is Long -> bindLong(index, arg)
            is Int -> bindLong(index, arg.toLong())
            is Double -> bindDouble(index, arg)
            is String -> bindText(index, arg)
            else -> error("unexpected arg type ${arg::class}")
        }

        private fun SQLiteStatement.bindNullable(index: Int, value: Any?) = when (value) {
            null -> bindNull(index)
            is Long -> bindLong(index, value)
            is String -> bindText(index, value)
            else -> error("unexpected value type ${value::class}")
        }

        /** Tables with their columns and indices, as SQLite reports them. */
        fun describe(db: SQLiteConnection): Map<String, List<String>> {
            val tables = rows(db, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name") { getText(0) }
            return tables.associateWith { table ->
                val columns = rows(db, "PRAGMA table_info(`$table`)") {
                    // name, type, notnull, default, pk position
                    listOf(getText(1), getText(2), getLong(3), if (isNull(4)) null else getText(4), getLong(5)).joinToString("|")
                }
                val indices = rows(db, "PRAGMA index_list(`$table`)") { getText(1) to getLong(2) }
                    .filterNot { (name, _) -> name.startsWith("sqlite_autoindex") }
                    .map { (name, unique) ->
                        val cols = rows(db, "PRAGMA index_info(`$name`)") { getText(2) }
                        "index $name unique=$unique on $cols"
                    }
                    .sorted()
                columns + indices
            }
        }

        private fun <T> rows(db: SQLiteConnection, sql: String, row: androidx.sqlite.SQLiteStatement.() -> T): List<T> =
            db.prepare(sql).use { st -> buildList { while (st.step()) add(st.row()) } }
    }
}
