package app.slidetodelete.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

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

    private object Keys {
        val MEDIA_PERMISSION_REQUESTED = booleanPreferencesKey("media_permission_requested")
    }
}
