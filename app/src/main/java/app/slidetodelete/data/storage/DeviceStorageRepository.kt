package app.slidetodelete.data.storage

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class DeviceStorage(val totalBytes: Long, val freeBytes: Long) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0L)
}

/** Internal shared storage totals. Needs no permission. */
@Singleton
class DeviceStorageRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    suspend fun read(): DeviceStorage = withContext(Dispatchers.IO) {
        try {
            // Matches the numbers the system Settings > Storage page shows (includes system partitions).
            val stats = context.getSystemService(StorageStatsManager::class.java)
            DeviceStorage(
                totalBytes = stats.getTotalBytes(StorageManager.UUID_DEFAULT),
                freeBytes = stats.getFreeBytes(StorageManager.UUID_DEFAULT),
            )
        } catch (_: IOException) {
            val fs = StatFs(Environment.getDataDirectory().path)
            DeviceStorage(totalBytes = fs.totalBytes, freeBytes = fs.availableBytes)
        }
    }
}
