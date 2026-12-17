package app.slidetodelete.data.apps

import org.junit.Assert.assertEquals
import org.junit.Test

class AppRankingTest {

    private val day = 86_400_000L
    private val now = 1_000 * day

    private fun app(
        pkg: String,
        bytes: Long,
        lastUsedDaysAgo: Long?,
        installedDaysAgo: Long = 500,
        system: Boolean = false,
        self: Boolean = false,
        cache: Long = 0,
    ) = AppEntry(
        packageName = pkg,
        label = pkg.uppercase(),
        isSystem = system,
        isSelf = self,
        appBytes = bytes / 2,
        dataBytes = bytes - bytes / 2,
        cacheBytes = cache,
        lastUsedMillis = lastUsedDaysAgo?.let { now - it * day },
        installedMillis = now - installedDaysAgo * day,
    )

    private val apps = listOf(
        app("big.recent", 4_000, lastUsedDaysAgo = 1),
        app("small.old", 100, lastUsedDaysAgo = 300, cache = 10),
        app("mid.idle", 1_000, lastUsedDaysAgo = 120, cache = 50),
        app("never.opened", 500, lastUsedDaysAgo = null, installedDaysAgo = 40),
        app("system.app", 9_000, lastUsedDaysAgo = 400, system = true, cache = 1_000),
        app("self", 50_000, lastUsedDaysAgo = 0, self = true),
    )

    @Test fun idleDaysUseLastUseOrInstallWhicheverIsLater() {
        assertEquals(1L, AppRanking.idleDays(apps[0], now))
        assertEquals(40L, AppRanking.idleDays(apps[3], now)) // no use recorded: counts from install
        // Used before a reinstall: the install is the later event.
        assertEquals(10L, AppRanking.idleDays(app("x", 1, lastUsedDaysAgo = 50, installedDaysAgo = 10), now))
        assertEquals(0L, AppRanking.idleDays(app("future", 1, lastUsedDaysAgo = -5), now))
    }

    @Test fun thisAppAndSystemAppsAreExcludedByDefault() {
        val pkgs = AppRanking.filter(apps, IdleFilter.ANY, includeSystem = false, nowMillis = now).map { it.packageName }
        assertEquals(listOf("big.recent", "small.old", "mid.idle", "never.opened"), pkgs)
        val withSystem = AppRanking.filter(apps, IdleFilter.ANY, includeSystem = true, nowMillis = now).map { it.packageName }
        assertEquals(true, "system.app" in withSystem)
        assertEquals(false, "self" in withSystem)
    }

    @Test fun idleFiltersKeepAppsNotUsedForAtLeastThatLong() {
        fun idle(f: IdleFilter) = AppRanking.filter(apps, f, includeSystem = false, nowMillis = now).map { it.packageName }.toSet()
        assertEquals(setOf("small.old", "mid.idle", "never.opened"), idle(IdleFilter.DAYS_30))
        assertEquals(setOf("small.old", "mid.idle"), idle(IdleFilter.DAYS_90))
        assertEquals(setOf("small.old"), idle(IdleFilter.DAYS_180))
    }

    @Test fun sortsBySizeLastUseAndSizeTimesIdleness() {
        val visible = AppRanking.filter(apps, IdleFilter.ANY, includeSystem = false, nowMillis = now)
        assertEquals(listOf("big.recent", "mid.idle", "never.opened", "small.old"), AppRanking.sort(visible, AppSort.SIZE, now).map { it.packageName })
        assertEquals(listOf("small.old", "mid.idle", "never.opened", "big.recent"), AppRanking.sort(visible, AppSort.LAST_USED, now).map { it.packageName })
        // Scores (bytes x idle days): mid.idle 120k, small.old 30k, never.opened 20k, big.recent 4k.
        assertEquals(listOf("mid.idle", "small.old", "never.opened", "big.recent"), AppRanking.sort(visible, AppSort.SIZE_TIMES_IDLE, now).map { it.packageName })
    }

    @Test fun tiesAreBrokenByLabelSoTheOrderIsStable() {
        val a = app("b.pkg", 100, 10)
        val b = app("a.pkg", 100, 10)
        assertEquals(listOf("a.pkg", "b.pkg"), AppRanking.sort(listOf(a, b), AppSort.SIZE, now).map { it.packageName })
    }

    @Test fun rankCombinesFilterAndSortAndCacheIsSummedForInformation() {
        val ranked = AppRanking.rank(apps, AppSort.SIZE, IdleFilter.DAYS_90, includeSystem = true, nowMillis = now)
        assertEquals(listOf("system.app", "mid.idle", "small.old"), ranked.map { it.packageName })
        assertEquals(1_060L, AppRanking.totalCache(ranked))
    }

    @Test fun unknownSizesCountAsZero() {
        val unknown = AppEntry("u", "U", false, false, null, null, null, null, now)
        assertEquals(0L, unknown.totalBytes)
        assertEquals(0L, AppRanking.totalCache(listOf(unknown)))
    }
}
