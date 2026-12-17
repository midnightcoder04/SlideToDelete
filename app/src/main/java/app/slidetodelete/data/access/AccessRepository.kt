package app.slidetodelete.data.access

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import app.slidetodelete.BuildConfig
import app.slidetodelete.data.prefs.UserPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth for permission state across all tiers.
 *
 * Usage from UI: launch [permissionsFor] with `ActivityResultContracts.RequestMultiplePermissions`
 * (see `rememberMediaAccessRequester`), then call [onRequestResult]. Call [refresh] on every resume
 * because the user can change grants in system settings at any time.
 */
@Singleton
class AccessRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val preferences: UserPreferencesRepository,
    private val folderGrants: FolderGrantRepository,
    private val allFiles: AllFilesAccess,
) {
    private val _state = MutableStateFlow(AccessState.Unknown)
    val state: StateFlow<AccessState> = _state.asStateFlow()

    /** True once the first [refresh] has completed, so the UI can avoid flashing the wrong screen. */
    private val _resolved = MutableStateFlow(false)
    val resolved: StateFlow<Boolean> = _resolved.asStateFlow()

    /** Runtime permissions to request for [tier]; empty for tiers that are not runtime permissions or not implemented. */
    fun permissionsFor(tier: AccessTier): Array<String> = when (tier) {
        AccessTier.MEDIA -> MediaPermissions.permissionsToRequest(Build.VERSION.SDK_INT)
        else -> emptyArray()
    }

    /** Synchronous check for workers and other non-UI callers. */
    fun hasMediaAccess(): Boolean = resolveMedia(requestedBefore = true, activity = null).hasAccess

    /** Tier 3 is granted (never true in the `play` flavor). */
    fun hasAllFilesAccess(): Boolean = BuildConfig.ALL_FILES && allFiles.supported && allFiles.isGranted()

    /** Tier 2: at least one folder is granted. */
    fun hasFolderGrants(): Boolean = folderGrants.grants.value.isNotEmpty()

    /** Re-reads every tier. Pass the current [activity] so permanent denial can be detected. */
    suspend fun refresh(activity: Activity?) {
        val requested = preferences.isMediaPermissionRequested()
        folderGrants.refresh()
        _state.value = AccessState(
            AccessTier.entries.associateWith { tier ->
                when (tier) {
                    AccessTier.MEDIA -> resolveMedia(requested, activity)
                    AccessTier.MEDIA_MANAGEMENT -> resolveMediaManagement()
                    AccessTier.FOLDER_PICK -> if (hasFolderGrants()) AccessStatus.GRANTED else AccessStatus.NOT_REQUESTED
                    // UNAVAILABLE whenever BuildConfig.ALL_FILES is false (the `play` flavor).
                    AccessTier.ALL_FILES -> resolveAllFiles()
                    // Phase 5.
                    AccessTier.USAGE_ACCESS -> AccessStatus.UNAVAILABLE
                }
            },
        )
        _resolved.value = true
    }

    /** Records that the system dialog was shown and re-resolves state with the result applied. */
    suspend fun onRequestResult(activity: Activity?) {
        preferences.setMediaPermissionRequested()
        refresh(activity)
    }

    /** Intent for this app's page in system settings, used after a permanent denial. */
    fun appSettingsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** True when MANAGE_MEDIA is granted, so trash/delete requests complete without a system dialog. */
    fun canManageMedia(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && MediaStore.canManageMedia(context)

    /**
     * System page where the user grants MANAGE_MEDIA ("Media management apps"), or null below Android 12
     * where the special access does not exist.
     */
    fun manageMediaIntent(): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, "package:${context.packageName}".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            null
        }

    private fun resolveAllFiles(): AccessStatus = when {
        !BuildConfig.ALL_FILES || !allFiles.supported -> AccessStatus.UNAVAILABLE
        allFiles.isGranted() -> AccessStatus.GRANTED
        else -> AccessStatus.NOT_REQUESTED
    }

    private fun resolveMediaManagement(): AccessStatus = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> AccessStatus.UNAVAILABLE
        canManageMedia() -> AccessStatus.GRANTED
        else -> AccessStatus.NOT_REQUESTED
    }

    private fun resolveMedia(requestedBefore: Boolean, activity: Activity?): AccessStatus =
        MediaPermissions.resolve(
            sdkInt = Build.VERSION.SDK_INT,
            isGranted = { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED },
            requestedBefore = requestedBefore,
            shouldShowRationale = activity?.let { a -> { p: String -> a.shouldShowRequestPermissionRationale(p) } },
        )
}
