package app.slidetodelete.data.access

/**
 * The permission tiers from PLAN.md. Each feature declares the tier it needs and asks for it only when
 * the user opens that feature. Every tier is implemented.
 */
enum class AccessTier(val implemented: Boolean) {
    /** Tier 1: read photos and videos (READ_MEDIA_* on 13+, READ_EXTERNAL_STORAGE on 11-12). */
    MEDIA(implemented = true),

    /**
     * Tier 1b: MANAGE_MEDIA special access (Android 12+), trash/delete without the per-batch system dialog.
     * GRANTED or NOT_REQUESTED on 12+ (the OS does not report denial), UNAVAILABLE on Android 11.
     */
    MEDIA_MANAGEMENT(implemented = true),

    /** Tier 2: persisted ACTION_OPEN_DOCUMENT_TREE grants for non-media files. GRANTED once any folder is granted. */
    FOLDER_PICK(implemented = true),

    /** Tier 3: all-files access, `full` flavor only (BuildConfig.ALL_FILES); UNAVAILABLE in `play`. */
    ALL_FILES(implemented = true),

    /**
     * Usage access (PACKAGE_USAGE_STATS special access) for app sizes and last-used dates. GRANTED or NOT_REQUESTED
     * (the OS does not report a denial); granted by the user on the system "Usage access" page.
     */
    USAGE_ACCESS(implemented = true),

    /**
     * Read audio files (READ_MEDIA_AUDIO on 13+; on 11-12 READ_EXTERNAL_STORAGE, which Tier 1 already asks for).
     * Asked only when the user opens the Audio screen; without it the rest of the app works as before.
     */
    AUDIO(implemented = true),
}

/** Where the user currently stands for one tier. */
enum class AccessStatus {
    /** Never asked; the system dialog can be shown. */
    NOT_REQUESTED,

    /** Full access granted. */
    GRANTED,

    /** Android 14+ "selected photos and videos only" (or only one of images/videos granted). */
    PARTIAL,

    /** Denied, but the system dialog can still be shown again. */
    DENIED,

    /** Denied with "don't ask again" (or denied twice); only the app settings page can grant it now. */
    PERMANENTLY_DENIED,

    /** Not possible in this build or on this OS version, or not implemented yet. */
    UNAVAILABLE;

    /** True when at least some media can be read (full or partial). */
    val hasAccess: Boolean get() = this == GRANTED || this == PARTIAL
}

/** Snapshot of every tier's status. */
data class AccessState(val statuses: Map<AccessTier, AccessStatus>) {
    operator fun get(tier: AccessTier): AccessStatus = statuses[tier] ?: AccessStatus.UNAVAILABLE

    val media: AccessStatus get() = get(AccessTier.MEDIA)

    companion object {
        val Unknown = AccessState(emptyMap())
    }
}
