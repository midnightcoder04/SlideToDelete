package app.slidetodelete.data.apps

import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import app.slidetodelete.data.access.AccessRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Installed apps with a launcher icon (package visibility through the launcher-intent `<queries>` entry, never
 * QUERY_ALL_PACKAGES), their sizes (StorageStatsManager) and last use (UsageStatsManager). Both need usage access;
 * without it sizes and last use are null. Read-only: uninstalling is the system's ACTION_DELETE screen.
 */
@Singleton
class AppsRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val access: AccessRepository,
    private val clock: Clock,
) {
    private val pm: PackageManager get() = context.packageManager

    private val _lastLoaded = MutableStateFlow<List<AppEntry>?>(null)

    /**
     * The list from the latest [load] in this process (the unused-apps screen loads it), or null. Home's suggestion
     * reads only this: rendering Home never queries every app's storage stats.
     */
    val lastLoaded: StateFlow<List<AppEntry>?> = _lastLoaded.asStateFlow()

    suspend fun load(): List<AppEntry> = loadAll().also { _lastLoaded.value = it }

    private suspend fun loadAll(): List<AppEntry> = withContext(Dispatchers.IO) {
        val now = clock.millis()
        val usage = if (access.hasUsageAccess()) lastUsed(now) else emptyMap()
        val stats = context.getSystemService(StorageStatsManager::class.java)
        launcherPackages().mapNotNull { info ->
            currentCoroutineContext().ensureActive()
            val pkg = info.packageName
            val sizes = if (access.hasUsageAccess() && stats != null) {
                try {
                    stats.queryStatsForPackage(info.storageUuid, pkg, Process.myUserHandle())
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            } else {
                null
            }
            AppEntry(
                packageName = pkg,
                label = info.loadLabel(pm).toString(),
                isSystem = info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0,
                isSelf = AppRanking.isOwnPackage(pkg, context.packageName),
                appBytes = sizes?.appBytes,
                dataBytes = sizes?.dataBytes,
                cacheBytes = sizes?.cacheBytes,
                lastUsedMillis = usage[pkg]?.takeIf { it > 0 },
                installedMillis = installTime(pkg),
            )
        }
    }

    /**
     * Code and data of the launchable apps on internal storage, one row per distinct UID (packages sharing a UID are
     * queried once, as that UID). Null without usage access or when Android would not say.
     */
    suspend fun appStorageByUid(): List<UidStorage>? = withContext(Dispatchers.IO) {
        if (!access.hasUsageAccess()) return@withContext null
        val stats = context.getSystemService(StorageStatsManager::class.java) ?: return@withContext null
        val uids = launcherPackages().filter { it.storageUuid == StorageManager.UUID_DEFAULT }.map { it.uid }.distinct()
        try {
            uids.mapNotNull { uid ->
                try {
                    stats.queryStatsForUid(StorageManager.UUID_DEFAULT, uid).let { UidStorage(uid, it.appBytes, it.dataBytes) }
                } catch (_: IOException) {
                    null
                }
            }
        } catch (_: SecurityException) {
            null
        }
    }

    /** The app's icon at [sizePx], or null. */
    suspend fun icon(packageName: String, sizePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        try {
            pm.getApplicationIcon(packageName).toBitmap(sizePx, sizePx)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    /** The system uninstall confirmation for [packageName]. */
    fun uninstallIntent(packageName: String): Intent =
        Intent(Intent.ACTION_DELETE, "package:$packageName".toUri())

    /**
     * The app's info page. Android has no public link straight to another app's storage page; "Storage & cache" is
     * one tap from here, and that page is the only place another app's cache or data can be cleared.
     */
    fun appInfoIntent(packageName: String): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())

    private fun launcherPackages(): List<ApplicationInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return resolved.mapNotNull { it.activityInfo?.applicationInfo }.distinctBy { it.packageName }
    }

    private fun installTime(packageName: String): Long = try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        }
        info.firstInstallTime
    } catch (_: PackageManager.NameNotFoundException) {
        0L
    }

    /** Last use per package over the retained history (the system keeps roughly two years of yearly buckets). */
    private fun lastUsed(now: Long): Map<String, Long> {
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        return try {
            usm.queryAndAggregateUsageStats(now - HISTORY_MILLIS, now).mapValues { (_, s) -> maxOf(s.lastTimeUsed, s.lastTimeVisible) }
        } catch (_: SecurityException) {
            emptyMap()
        }
    }

    private companion object {
        const val HISTORY_MILLIS = 2L * 365 * 86_400_000L
    }
}
