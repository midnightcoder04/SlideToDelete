package app.slidetodelete.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.slidetodelete.data.compress.CompressionSettings
import app.slidetodelete.data.compress.OriginalHandling
import app.slidetodelete.data.compress.PhotoMaxDimension
import app.slidetodelete.data.compress.PhotoPreset
import app.slidetodelete.data.compress.QueueMode
import app.slidetodelete.data.compress.VideoPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Settings that control how staged items are committed. */
data class DeletionSettings(
    /** Delete permanently instead of moving to the system trash. Off by default. */
    val skipTrash: Boolean = false,
    /** Ask "are you sure" before committing to trash. Permanent deletion always asks. */
    val confirmBeforeCommit: Boolean = true,
)

/** Lifetime totals of what the app has removed (moved to trash or deleted). Phase 6 builds goals on it. */
data class CleanupTotals(val bytesFreed: Long = 0L, val itemsRemoved: Long = 0L)

/** App preferences backed by Preferences DataStore. Later phases add their settings here. */
@Singleton
class UserPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val mediaPermissionRequested: Flow<Boolean> =
        dataStore.data.map { it[Keys.MEDIA_PERMISSION_REQUESTED] ?: false }

    suspend fun isMediaPermissionRequested(): Boolean = mediaPermissionRequested.first()

    suspend fun setMediaPermissionRequested() {
        dataStore.edit { it[Keys.MEDIA_PERMISSION_REQUESTED] = true }
    }

    val deletionSettings: Flow<DeletionSettings> = dataStore.data.map {
        DeletionSettings(
            skipTrash = it[Keys.SKIP_TRASH] ?: false,
            confirmBeforeCommit = it[Keys.CONFIRM_BEFORE_COMMIT] ?: true,
        )
    }

    suspend fun setSkipTrash(enabled: Boolean) {
        dataStore.edit { it[Keys.SKIP_TRASH] = enabled }
    }

    suspend fun setConfirmBeforeCommit(enabled: Boolean) {
        dataStore.edit { it[Keys.CONFIRM_BEFORE_COMMIT] = enabled }
    }

    val cleanupTotals: Flow<CleanupTotals> = dataStore.data.map {
        CleanupTotals(bytesFreed = it[Keys.BYTES_FREED] ?: 0L, itemsRemoved = it[Keys.ITEMS_REMOVED] ?: 0L)
    }

    /** Adds to the lifetime totals atomically. */
    suspend fun addFreed(bytes: Long, items: Int) {
        if (bytes <= 0L && items <= 0) return
        dataStore.edit {
            it[Keys.BYTES_FREED] = (it[Keys.BYTES_FREED] ?: 0L) + bytes.coerceAtLeast(0L)
            it[Keys.ITEMS_REMOVED] = (it[Keys.ITEMS_REMOVED] ?: 0L) + items.coerceAtLeast(0)
        }
    }

    /** Browser layout: 0 for the list, otherwise the number of grid columns. */
    val browseColumns: Flow<Int> = dataStore.data.map { it[Keys.BROWSE_COLUMNS] ?: DEFAULT_BROWSE_COLUMNS }

    suspend fun setBrowseColumns(columns: Int) {
        dataStore.edit { it[Keys.BROWSE_COLUMNS] = columns }
    }

    /** Set once the user opened smart cleanup; from then on analysis also catches up in the background. */
    val smartAnalysisEnabled: Flow<Boolean> = dataStore.data.map { it[Keys.SMART_ANALYSIS_ENABLED] ?: false }

    suspend fun setSmartAnalysisEnabled() {
        dataStore.edit { it[Keys.SMART_ANALYSIS_ENABLED] = true }
    }

    // --- Compression ----------------------------------------------------------------------------------

    val compressionSettings: Flow<CompressionSettings> = dataStore.data.map {
        CompressionSettings(
            videoPreset = VideoPreset.fromKey(it[Keys.COMPRESS_VIDEO_PRESET]),
            photoPreset = PhotoPreset.fromKey(it[Keys.COMPRESS_PHOTO_PRESET]),
            photoMaxDimension = PhotoMaxDimension.fromKey(it[Keys.COMPRESS_PHOTO_MAX]),
            originals = OriginalHandling.fromKey(it[Keys.COMPRESS_ORIGINALS]),
        )
    }

    suspend fun setCompressionSettings(settings: CompressionSettings) {
        dataStore.edit {
            it[Keys.COMPRESS_VIDEO_PRESET] = settings.videoPreset.key
            it[Keys.COMPRESS_PHOTO_PRESET] = settings.photoPreset.key
            it[Keys.COMPRESS_PHOTO_MAX] = settings.photoMaxDimension.key
            it[Keys.COMPRESS_ORIGINALS] = settings.originals.key
        }
    }

    /** The compression queue's control mode (pause, low space, cancel). */
    val compressQueueMode: Flow<QueueMode> = dataStore.data.map { prefs ->
        QueueMode.entries.firstOrNull { it.name == prefs[Keys.COMPRESS_QUEUE_MODE] } ?: QueueMode.ACTIVE
    }

    suspend fun setCompressQueueMode(mode: QueueMode) {
        dataStore.edit { it[Keys.COMPRESS_QUEUE_MODE] = mode.name }
    }

    private object Keys {
        val MEDIA_PERMISSION_REQUESTED = booleanPreferencesKey("media_permission_requested")
        val SKIP_TRASH = booleanPreferencesKey("skip_trash")
        val CONFIRM_BEFORE_COMMIT = booleanPreferencesKey("confirm_before_commit")
        val BYTES_FREED = longPreferencesKey("lifetime_bytes_freed")
        val ITEMS_REMOVED = longPreferencesKey("lifetime_items_removed")
        val BROWSE_COLUMNS = intPreferencesKey("browse_columns")
        val SMART_ANALYSIS_ENABLED = booleanPreferencesKey("smart_analysis_enabled")
        val COMPRESS_VIDEO_PRESET = stringPreferencesKey("compress_video_preset")
        val COMPRESS_PHOTO_PRESET = stringPreferencesKey("compress_photo_preset")
        val COMPRESS_PHOTO_MAX = stringPreferencesKey("compress_photo_max_dimension")
        val COMPRESS_ORIGINALS = stringPreferencesKey("compress_originals")
        val COMPRESS_QUEUE_MODE = stringPreferencesKey("compress_queue_mode")
    }

    companion object {
        const val DEFAULT_BROWSE_COLUMNS = 4
    }
}
