package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A deck defined by a browser filter (schema v3). [deckKey] is the full `DeckId.Custom` key: `custom:saved:<uuid>`
 * for a filter the user saved under [name], `custom:filter:<hash>` for an unsaved "swipe this filter" deck
 * ([name] null). [specJson] is a serialised `BrowseQuery` (filter + sort); it is decoded leniently so older or
 * newer app versions can read each other's rows.
 */
@Entity(tableName = "custom_deck")
data class CustomDeckEntity(
    @PrimaryKey @ColumnInfo(name = "deck_key") val deckKey: String,
    val name: String?,
    @ColumnInfo(name = "spec_json") val specJson: String,
    @ColumnInfo(name = "created_at_millis") val createdAtMillis: Long,
)
