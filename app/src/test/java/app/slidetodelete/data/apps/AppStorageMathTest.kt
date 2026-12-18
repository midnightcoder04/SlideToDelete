package app.slidetodelete.data.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStorageMathTest {

    private val gb = 1_000_000_000L

    @Test fun eachUidCountsOnce() {
        val rows = listOf(
            UidStorage(10_100, appBytes = 1 * gb, dataBytes = 2 * gb),
            // Two packages sharing UID 1000 both report that UID's totals: counted once.
            UidStorage(1_000, appBytes = 3 * gb, dataBytes = 4 * gb),
            UidStorage(1_000, appBytes = 3 * gb, dataBytes = 4 * gb),
            UidStorage(10_200, appBytes = 500, dataBytes = 0),
        )
        assertEquals(3 * gb + 7 * gb + 500, AppStorageMath.appsBytes(rows))
    }

    @Test fun differingReportsForOneUidTakeTheLargestNotTheSum() {
        val rows = listOf(UidStorage(1_000, 1 * gb, 1 * gb), UidStorage(1_000, 1 * gb, 3 * gb))
        assertEquals(4 * gb, AppStorageMath.appsBytes(rows))
        assertEquals(0L, AppStorageMath.appsBytes(emptyList()))
        assertEquals(0L, AppStorageMath.appsBytes(listOf(UidStorage(1, -5, -5))))
    }

    @Test fun appsNeverExceedWhatTheMapLeavesUnexplained() {
        // The device report: 211 GB used, 77 GB of it shown by the map, apps reported as 305 GB.
        val clamped = AppStorageMath.clampedApps(305 * gb, usedBytes = 211 * gb, mappedBytes = 77 * gb)!!
        assertEquals(134 * gb, clamped)
        assertTrue(clamped + 77 * gb <= 211 * gb)
        // A plausible figure passes through unchanged.
        assertEquals(55 * gb, AppStorageMath.clampedApps(55 * gb, 211 * gb, 77 * gb))
        // Unknown stays unknown; a map larger than "used" leaves no room and never goes negative.
        assertNull(AppStorageMath.clampedApps(null, 211 * gb, 77 * gb))
        assertEquals(0L, AppStorageMath.clampedApps(5 * gb, 10 * gb, 12 * gb))
    }

    @Test fun ownPackageInEitherFlavor() {
        for (running in listOf("app.slidetodelete", "app.slidetodelete.full")) {
            assertTrue(AppRanking.isOwnPackage("app.slidetodelete", running))
            assertTrue(AppRanking.isOwnPackage("app.slidetodelete.full", running))
            assertFalse(AppRanking.isOwnPackage("app.slidetodelete.other", running))
            assertFalse(AppRanking.isOwnPackage("com.whatsapp", running))
        }
    }
}
