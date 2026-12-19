package app.slidetodelete.data.access

/**
 * Pure Tier 1 permission logic, kept free of Android types so it can be unit-tested on the JVM.
 * Permission names are spelled out because the `Manifest.permission` constants are not all available
 * on every compile/runtime combination we test with.
 */
object MediaPermissions {
    const val READ_EXTERNAL_STORAGE = "android.permission.READ_EXTERNAL_STORAGE"
    const val READ_MEDIA_IMAGES = "android.permission.READ_MEDIA_IMAGES"
    const val READ_MEDIA_VIDEO = "android.permission.READ_MEDIA_VIDEO"
    const val READ_MEDIA_VISUAL_USER_SELECTED = "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
    const val READ_MEDIA_AUDIO = "android.permission.READ_MEDIA_AUDIO"

    /**
     * Lets the app read media with its location metadata intact (`MediaStore.setRequireOriginal`). Without it
     * Android 10+ hands out location-redacted bytes, which breaks exact-duplicate hashing and drops GPS data from
     * compressed copies. It is granted together with media access but has to be requested explicitly.
     */
    const val ACCESS_MEDIA_LOCATION = "android.permission.ACCESS_MEDIA_LOCATION"

    private const val TIRAMISU = 33
    private const val UPSIDE_DOWN_CAKE = 34

    /** Permissions that together mean "full" media access on [sdkInt]. */
    fun fullAccessPermissions(sdkInt: Int): List<String> =
        if (sdkInt >= TIRAMISU) listOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO) else listOf(READ_EXTERNAL_STORAGE)

    /**
     * Permissions to pass to the system request on [sdkInt]. On 14+ USER_SELECTED is requested too so
     * the system offers "Select photos" natively instead of falling back to compatibility mode; asking again
     * while in the partial state re-opens the dialog where the user can pick "Allow all". ACCESS_MEDIA_LOCATION
     * rides along: it adds no extra dialog and is what makes original (unredacted) bytes readable.
     */
    fun permissionsToRequest(sdkInt: Int): Array<String> =
        (fullAccessPermissions(sdkInt) +
            (if (sdkInt >= UPSIDE_DOWN_CAKE) listOf(READ_MEDIA_VISUAL_USER_SELECTED) else emptyList()) +
            ACCESS_MEDIA_LOCATION)
            .toTypedArray()

    /** The permission that grants audio on [sdkInt]: READ_MEDIA_AUDIO on 13+, READ_EXTERNAL_STORAGE before. */
    fun audioPermissions(sdkInt: Int): Array<String> =
        arrayOf(if (sdkInt >= TIRAMISU) READ_MEDIA_AUDIO else READ_EXTERNAL_STORAGE)

    /**
     * Resolves the audio status: GRANTED, or NOT_REQUESTED / DENIED / PERMANENTLY_DENIED with the same rules as
     * [resolve] (there is no partial audio access). [requestedBefore] is the audio request's own marker.
     */
    fun resolveAudio(
        sdkInt: Int,
        isGranted: (String) -> Boolean,
        requestedBefore: Boolean,
        shouldShowRationale: ((String) -> Boolean)?,
    ): AccessStatus {
        val permissions = audioPermissions(sdkInt)
        if (permissions.all(isGranted)) return AccessStatus.GRANTED
        if (!requestedBefore) return AccessStatus.NOT_REQUESTED
        if (shouldShowRationale == null) return AccessStatus.DENIED
        return if (permissions.any(shouldShowRationale)) AccessStatus.DENIED else AccessStatus.PERMANENTLY_DENIED
    }

    /**
     * Resolves the Tier 1 status.
     *
     * @param isGranted whether a permission is currently granted.
     * @param requestedBefore whether the app has launched the system request at least once (persisted,
     *   because the OS cannot tell "never asked" apart from "don't ask again").
     * @param shouldShowRationale Activity.shouldShowRequestPermissionRationale, or null when no Activity is
     *   available. With null a denial resolves to [AccessStatus.DENIED] because we cannot tell if it is permanent.
     */
    fun resolve(
        sdkInt: Int,
        isGranted: (String) -> Boolean,
        requestedBefore: Boolean,
        shouldShowRationale: ((String) -> Boolean)?,
    ): AccessStatus {
        val full = fullAccessPermissions(sdkInt)
        val grantedCount = full.count(isGranted)
        if (grantedCount == full.size) return AccessStatus.GRANTED

        val userSelected = sdkInt >= UPSIDE_DOWN_CAKE && isGranted(READ_MEDIA_VISUAL_USER_SELECTED)
        if (userSelected || grantedCount > 0) return AccessStatus.PARTIAL

        if (!requestedBefore) return AccessStatus.NOT_REQUESTED
        if (shouldShowRationale == null) return AccessStatus.DENIED
        // After a denial the OS shows a rationale; once it stops doing so the dialog will no longer appear.
        return if (full.any(shouldShowRationale)) AccessStatus.DENIED else AccessStatus.PERMANENTLY_DENIED
    }
}
