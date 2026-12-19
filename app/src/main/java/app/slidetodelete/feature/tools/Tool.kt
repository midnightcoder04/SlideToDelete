package app.slidetodelete.feature.tools

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.slidetodelete.R
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.navigation.AppRoute

/**
 * The tiles of the Tools tab, in display order. To add a tool (for example Audio cleanup), add an entry here with
 * its strings, icon and route; the grid picks it up. [requiredTier] is the access the tool asks for when it opens
 * (never up front). [tone] picks the tile's tonal colour so neighbouring tiles differ.
 */
enum class Tool(
    @param:StringRes val title: Int,
    @param:StringRes val body: Int,
    @param:DrawableRes val icon: Int,
    val route: AppRoute,
    val requiredTier: AccessTier?,
    val tone: ToolTone,
) {
    SMART(R.string.feature_smart_title, R.string.feature_smart_body, R.drawable.ic_auto_awesome, AppRoute.SmartCleanup, AccessTier.MEDIA, ToolTone.PRIMARY),
    COMPRESS(R.string.feature_compress_title, R.string.feature_compress_body, R.drawable.ic_compress, AppRoute.Compress(), AccessTier.MEDIA, ToolTone.TERTIARY),
    UNUSED_APPS(R.string.feature_apps_title, R.string.feature_apps_body, R.drawable.ic_apps, AppRoute.UnusedApps, AccessTier.USAGE_ACCESS, ToolTone.SECONDARY),
    STORAGE_MAP(R.string.feature_map_title, R.string.feature_map_body, R.drawable.ic_dashboard, AppRoute.StorageMap, AccessTier.MEDIA, ToolTone.PRIMARY),
    AUDIO(R.string.feature_audio_title, R.string.feature_audio_body, R.drawable.ic_music_note, AppRoute.Audio, AccessTier.AUDIO, ToolTone.TERTIARY),

    /** Move instead of delete: the destination and the move queue. Needs no access to open. */
    MOVES(R.string.feature_move_title, R.string.feature_move_body, R.drawable.ic_drive_file_move, AppRoute.Moves(), null, ToolTone.SECONDARY),
}

enum class ToolTone { PRIMARY, SECONDARY, TERTIARY }

/** Smaller entries under the grid: places, not tools. */
enum class ToolLink(
    @param:StringRes val title: Int,
    @param:StringRes val body: Int,
    @param:DrawableRes val icon: Int,
    val route: AppRoute,
) {
    FOLDERS(R.string.tools_folders_title, R.string.tools_folders_body, R.drawable.ic_folder, AppRoute.Folders),
    TRASH(R.string.feature_trash_title, R.string.feature_trash_body, R.drawable.ic_delete, AppRoute.Trash),
    STATS(R.string.stats_title, R.string.tools_stats_body, R.drawable.ic_stats, AppRoute.Stats),
}
