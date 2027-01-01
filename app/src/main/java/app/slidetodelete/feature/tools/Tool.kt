package app.slidetodelete.feature.tools

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.slidetodelete.R
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.components.art.DeckArt
import app.slidetodelete.ui.theme.AccentTone

/**
 * The tiles of the Tools tab, in display order. To add a tool (for example Audio cleanup), add an entry here with
 * its strings, drawing and route; the grid picks it up. [requiredTier] is the access the tool asks for when it opens
 * (never up front). [tone] is the fixed accent of the drawing (each tool has its own; Audio shares the audio category's colour,
 * Unused apps the apps colour).
 */
enum class Tool(
    @param:StringRes val title: Int,
    @param:StringRes val body: Int,
    val art: DeckArt,
    val route: AppRoute,
    val requiredTier: AccessTier?,
) {
    SMART(R.string.feature_smart_title, R.string.feature_smart_body, DeckArt.SMART, AppRoute.SmartCleanup, AccessTier.MEDIA),
    COMPRESS(R.string.feature_compress_title, R.string.feature_compress_body, DeckArt.COMPRESS, AppRoute.Compress(), AccessTier.MEDIA),
    UNUSED_APPS(R.string.feature_apps_title, R.string.feature_apps_body, DeckArt.UNUSED_APPS, AppRoute.UnusedApps, AccessTier.USAGE_ACCESS),
    STORAGE_MAP(R.string.feature_map_title, R.string.feature_map_body, DeckArt.STORAGE_MAP, AppRoute.StorageMap, AccessTier.MEDIA),
    AUDIO(R.string.feature_audio_title, R.string.feature_audio_body, DeckArt.AUDIO, AppRoute.Audio, AccessTier.AUDIO),

    /** Move instead of delete: the destination and the move queue. Needs no access to open. */
    MOVES(R.string.feature_move_title, R.string.feature_move_body, DeckArt.MOVES, AppRoute.Moves(), null),
    ;

    val tone: AccentTone get() = art.tone
}

/** Smaller entries under the grid: places, not tools. */
enum class ToolLink(
    @param:StringRes val title: Int,
    @param:StringRes val body: Int,
    @param:DrawableRes val icon: Int,
    val route: AppRoute,
) {
    FOLDERS(R.string.tools_folders_title, R.string.tools_folders_body, R.drawable.ic_folder, AppRoute.Folders),
    TRASH(R.string.feature_trash_title, R.string.feature_trash_body, R.drawable.ic_delete, AppRoute.Trash()),
    STATS(R.string.stats_title, R.string.tools_stats_body, R.drawable.ic_stats, AppRoute.Stats),
}
