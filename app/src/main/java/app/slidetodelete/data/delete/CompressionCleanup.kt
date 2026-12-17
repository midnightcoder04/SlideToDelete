package app.slidetodelete.data.delete

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Removes only what compression itself created and never finished: scratch files in the app's private cache and
 * new media items that are still pending (IS_PENDING = 1) and owned by this app. Published items and anything
 * else are refused, so a bug elsewhere can never make this delete a user's file. Lives in `data/delete` with every
 * other deleting code path.
 */
@Singleton
class CompressionCleanup @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val resolver: ContentResolver get() = context.contentResolver

    /** The private scratch folder for encoder output. */
    val scratchDir: File get() = File(context.cacheDir, SCRATCH_DIR).apply { mkdirs() }

    /** Deletes [file] if, and only if, it lies directly in [scratchDir]. */
    fun deleteScratch(file: File): Boolean {
        val dir = scratchDir.canonicalFile
        val target = try {
            file.canonicalFile
        } catch (_: IOException) {
            return false
        }
        if (target.parentFile != dir) return false
        return !target.exists() || target.delete()
    }

    /** Empties [scratchDir]; only called when no item is being processed. */
    fun clearScratch() {
        scratchDir.listFiles().orEmpty().forEach { deleteScratch(it) }
    }

    /**
     * Deletes the media item at [uri] when it is still pending and owned by this app (a partial compression output).
     * Returns true when nothing of ours is left there.
     */
    suspend fun discardPendingOutput(uri: String): Boolean = withContext(Dispatchers.IO) {
        val parsed = uri.toUri()
        val state = pendingState(parsed) ?: return@withContext true // Already gone.
        if (!state.pending || state.owner != context.packageName) return@withContext false
        try {
            resolver.delete(parsed, null, null) > 0 || pendingState(parsed) == null
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private data class PendingState(val pending: Boolean, val owner: String?)

    private fun pendingState(uri: Uri): PendingState? {
        val args = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }
        return try {
            resolver.query(uri, PROJECTION, args, null)?.use { c ->
                if (!c.moveToFirst()) return null
                PendingState(
                    pending = c.getInt(c.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_PENDING)) == 1,
                    owner = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)),
                )
            }
        } catch (_: SecurityException) {
            PendingState(pending = false, owner = null)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private companion object {
        const val SCRATCH_DIR = "compress"
        val PROJECTION = arrayOf(MediaStore.MediaColumns.IS_PENDING, MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
    }
}
