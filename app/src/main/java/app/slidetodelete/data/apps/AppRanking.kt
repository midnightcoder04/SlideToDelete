package app.slidetodelete.data.apps

/**
 * One installed app with a launcher icon. Sizes are null when Android would not report them (usage access missing).
 * [dataBytes] already includes [cacheBytes], as StorageStats reports it.
 */
data class AppEntry(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val isSelf: Boolean,
    val appBytes: Long?,
    val dataBytes: Long?,
    val cacheBytes: Long?,
    /** Last time the app was used according to usage stats; null when none is recorded. */
    val lastUsedMillis: Long?,
    val installedMillis: Long,
) {
    /** App plus data (cache is part of data). */
    val totalBytes: Long get() = (appBytes ?: 0L) + (dataBytes ?: 0L)

    /** The last moment the app is known to have been in use: last use, or its install if no use is recorded. */
    val lastActivityMillis: Long get() = maxOf(lastUsedMillis ?: 0L, installedMillis)
}

enum class AppSort { SIZE, LAST_USED, SIZE_TIMES_IDLE }

/** "Not used in the last N days". */
enum class IdleFilter(val days: Int?) { ANY(null), DAYS_30(30), DAYS_90(90), DAYS_180(180) }

/** Pure ranking and filtering for the unused-apps view. */
object AppRanking {
    private const val DAY_MILLIS = 86_400_000L

    /** Whole days since [AppEntry.lastActivityMillis], never negative. */
    fun idleDays(app: AppEntry, nowMillis: Long): Long = ((nowMillis - app.lastActivityMillis) / DAY_MILLIS).coerceAtLeast(0L)

    /** Bytes weighted by idleness; at least one day so recently used large apps still rank by size among themselves. */
    fun score(app: AppEntry, nowMillis: Long): Double = app.totalBytes.toDouble() * maxOf(1L, idleDays(app, nowMillis))

    /** This app is always left out; system apps unless [includeSystem]; then the idle filter. */
    fun filter(apps: List<AppEntry>, idle: IdleFilter, includeSystem: Boolean, nowMillis: Long): List<AppEntry> =
        apps.filter { app ->
            !app.isSelf && (includeSystem || !app.isSystem) && (idle.days == null || idleDays(app, nowMillis) >= idle.days)
        }

    /** Largest, least recently used, or largest-and-idle first; ties by label then package. */
    fun sort(apps: List<AppEntry>, sort: AppSort, nowMillis: Long): List<AppEntry> {
        val tie = compareBy<AppEntry>({ it.label.lowercase() }, { it.packageName })
        val order = when (sort) {
            AppSort.SIZE -> compareByDescending<AppEntry> { it.totalBytes }
            AppSort.LAST_USED -> compareBy { it.lastActivityMillis }
            AppSort.SIZE_TIMES_IDLE -> compareByDescending { score(it, nowMillis) }
        }
        return apps.sortedWith(order.then(tie))
    }

    fun rank(apps: List<AppEntry>, sort: AppSort, idle: IdleFilter, includeSystem: Boolean, nowMillis: Long): List<AppEntry> =
        sort(filter(apps, idle, includeSystem, nowMillis), sort, nowMillis)

    /** Suffix of the `full` flavor's application id (app/build.gradle.kts `applicationIdSuffix`). */
    const val FULL_FLAVOR_SUFFIX = ".full"

    /**
     * True for this app in either flavor (`app.slidetodelete` and `app.slidetodelete.full` can be installed side by
     * side), given the running app's [runningPackage].
     */
    fun isOwnPackage(packageName: String, runningPackage: String): Boolean {
        val base = runningPackage.removeSuffix(FULL_FLAVOR_SUFFIX)
        return packageName == base || packageName == base + FULL_FLAVOR_SUFFIX
    }

    /** Cache across [apps] (information only: no app may clear another app's cache). */
    fun totalCache(apps: List<AppEntry>): Long = apps.sumOf { it.cacheBytes ?: 0L }
}
