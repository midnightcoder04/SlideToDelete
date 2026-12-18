package app.slidetodelete.data.apps

/** Code ([appBytes]) and data ([dataBytes], cache included) that StorageStatsManager reports for one app UID. */
data class UidStorage(val uid: Int, val appBytes: Long, val dataBytes: Long)

/**
 * The "apps and their data" figure of the storage map, as pure arithmetic.
 *
 * Why not `queryStatsForUser`: for a whole user Android's `dataBytes` also includes the user's entire shared storage
 * (every photo, video and download), which the map already counts as files, so "apps" came out larger than the
 * whole disk. Per-UID stats only cover each app's own code and data. Packages that share a UID report that UID's
 * totals, so a UID is counted once however many packages (or rows) carry it.
 */
object AppStorageMath {

    /** Code plus data over distinct UIDs; repeated rows of one UID count once (the largest report). */
    fun appsBytes(rows: List<UidStorage>): Long =
        rows.groupBy { it.uid }.values.sumOf { sameUid -> sameUid.maxOf { it.appBytes.coerceAtLeast(0L) + it.dataBytes.coerceAtLeast(0L) } }

    /**
     * The apps figure clamped to what the map leaves unexplained: used space minus what the map itself shows. It can
     * therefore never exceed the device's used space together with the map.
     */
    fun clampedApps(rawAppsBytes: Long?, usedBytes: Long, mappedBytes: Long): Long? =
        rawAppsBytes?.coerceIn(0L, (usedBytes - mappedBytes).coerceAtLeast(0L))
}
