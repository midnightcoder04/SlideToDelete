package app.slidetodelete.data.access

import android.content.Intent

/**
 * Tier 3. The only implementation that can grant anything lives in the `full` source set; the `play` source set
 * binds a stub whose [supported] is false, so the `play` build contains no all-files code path at all.
 */
interface AllFilesAccess {
    /** False in the `play` flavor: the tier does not exist there. */
    val supported: Boolean

    /** True when the user has granted the tier in system settings. Always false when not [supported]. */
    fun isGranted(): Boolean

    /** The system page where the user grants the tier, or null when not [supported]. */
    fun requestIntent(): Intent?
}
