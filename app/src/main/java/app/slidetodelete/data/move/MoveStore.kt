package app.slidetodelete.data.move

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** The chosen destination: a persisted tree grant on an SD card or USB drive. */
data class SavedDestination(val treeUri: String, val volume: String)

data class MoveQueueStatus(val mode: MoveQueueMode = MoveQueueMode.PAUSED, val pauseReason: MovePauseReason? = null)

/**
 * The move destination and the queue mode. Kept in plain SharedPreferences (excluded from backups) because the
 * folder-grant list must exclude the destination synchronously, before any coroutine runs. "Reset all app data" keeps
 * the destination: it mirrors a folder permission granted in the system picker, like the folder grants.
 */
@Singleton
class MoveStore @Inject constructor(
    @param:ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private val _destination = MutableStateFlow(readDestination())
    val destination: StateFlow<SavedDestination?> = _destination.asStateFlow()

    private val _status = MutableStateFlow(readStatus())
    val status: StateFlow<MoveQueueStatus> = _status.asStateFlow()

    fun setDestination(destination: SavedDestination?) {
        prefs.edit {
            if (destination == null) {
                remove(KEY_TREE)
                remove(KEY_VOLUME)
            } else {
                putString(KEY_TREE, destination.treeUri)
                putString(KEY_VOLUME, destination.volume)
            }
        }
        _destination.value = destination
    }

    fun setStatus(status: MoveQueueStatus) {
        prefs.edit {
            putString(KEY_MODE, status.mode.name)
            if (status.pauseReason == null) remove(KEY_REASON) else putString(KEY_REASON, status.pauseReason.name)
        }
        _status.value = status
    }

    private fun readDestination(): SavedDestination? {
        val tree = prefs.getString(KEY_TREE, null) ?: return null
        val volume = prefs.getString(KEY_VOLUME, null) ?: return null
        return SavedDestination(tree, volume)
    }

    private fun readStatus() = MoveQueueStatus(
        mode = prefs.getString(KEY_MODE, null)?.let { runCatching { MoveQueueMode.valueOf(it) }.getOrNull() } ?: MoveQueueMode.PAUSED,
        pauseReason = prefs.getString(KEY_REASON, null)?.let { runCatching { MovePauseReason.valueOf(it) }.getOrNull() },
    )

    companion object {
        const val FILE = "move_destination"
        private const val KEY_TREE = "tree_uri"
        private const val KEY_VOLUME = "volume"
        private const val KEY_MODE = "queue_mode"
        private const val KEY_REASON = "pause_reason"
    }
}
