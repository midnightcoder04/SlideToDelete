package app.slidetodelete.feature.home

import androidx.annotation.StringRes
import app.slidetodelete.R
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.navigation.AppRoute

/**
 * Cleanup entry points shown on the home screen. Each declares the tier it needs (asked for when the
 * feature opens, not up front) and whether it is built yet. Flip [available] as phases land.
 */
enum class CleanupFeature(
    @param:StringRes val title: Int,
    @param:StringRes val body: Int,
    val route: AppRoute,
    val requiredTier: AccessTier?,
    val available: Boolean,
) {
    SWIPE(R.string.feature_swipe_title, R.string.feature_swipe_body, AppRoute.Swipe, AccessTier.MEDIA, available = false),
    BROWSE(R.string.feature_browse_title, R.string.feature_browse_body, AppRoute.Browse, AccessTier.MEDIA, available = false),
    SMART(R.string.feature_smart_title, R.string.feature_smart_body, AppRoute.SmartCleanup, AccessTier.MEDIA, available = false),
    COMPRESS(R.string.feature_compress_title, R.string.feature_compress_body, AppRoute.Compress, AccessTier.MEDIA, available = false),
    UNUSED_APPS(R.string.feature_apps_title, R.string.feature_apps_body, AppRoute.UnusedApps, AccessTier.USAGE_ACCESS, available = false),
    STORAGE_MAP(R.string.feature_map_title, R.string.feature_map_body, AppRoute.StorageMap, AccessTier.MEDIA, available = false),
    TRASH(R.string.feature_trash_title, R.string.feature_trash_body, AppRoute.Trash, AccessTier.MEDIA, available = false),
}
