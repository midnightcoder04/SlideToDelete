package app.slidetodelete.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.slidetodelete.data.compress.AutoShrinkAge
import app.slidetodelete.data.compress.AutoShrinkKinds
import app.slidetodelete.data.compress.AutoShrinkSettings
import app.slidetodelete.data.compress.CompressionSettings
import app.slidetodelete.data.compress.OriginalHandling
import app.slidetodelete.data.compress.PhotoMaxDimension
import app.slidetodelete.data.compress.PhotoPreset
import app.slidetodelete.data.compress.QueueMode
import app.slidetodelete.data.compress.VideoPreset
import app.slidetodelete.data.reminders.ReminderSettings
import app.slidetodelete.data.reminders.ReminderState
import app.slidetodelete.data.move.AlbumTarget
import app.slidetodelete.data.quickwin.QuickWinStatus
import app.slidetodelete.data.reset.ResetScope
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckListOptions
import app.slidetodelete.data.swipe.DeckSort
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeButtons
import app.slidetodelete.data.stats.FreedTotals
import app.slidetodelete.data.stats.Goal
import app.slidetodelete.data.suggestions.FreeUpHints
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Settings that control how staged items are committed. */
data class DeletionSettings(
    /** Delete permanently instead of moving to the system trash. Off by default. */
    val skipTrash: Boolean = false,
    /** Ask "are you sure" before committing to trash. Permanent deletion always asks. */
    val confirmBeforeCommit: Boolean = true,
)

/**
 * Lifetime totals of what the app has removed (moved to trash or deleted). [bytesFreed] also includes what compression
 * saved, which adds no item. [swipes] counts swipe decisions (any direction, undo subtracts) since this counter was
 * added in version 1.0; earlier swipes were never counted.
 */
data class CleanupTotals(val bytesFreed: Long = 0L, val itemsRemoved: Long = 0L, val swipes: Long = 0L)

/** Light/dark choice; SYSTEM follows the device setting. Persisted by name. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppearanceSettings(val theme: ThemeMode = ThemeMode.SYSTEM, val dynamicColor: Boolean = true)

/** App preferences backed by Preferences DataStore. Later phases add their settings here. */
@Singleton
class UserPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val mediaPermissionRequested: Flow<Boolean> =
        dataStore.data.map { it[Keys.MEDIA_PERMISSION_REQUESTED] ?: false }

    suspend fun isMediaPermissionRequested(): Boolean = mediaPermissionRequested.first()

    suspend fun setMediaPermissionRequested() {
        dataStore.edit { it[Keys.MEDIA_PERMISSION_REQUESTED] = true }
    }

    val audioPermissionRequested: Flow<Boolean> =
        dataStore.data.map { it[Keys.AUDIO_PERMISSION_REQUESTED] ?: false }

    suspend fun isAudioPermissionRequested(): Boolean = audioPermissionRequested.first()

    suspend fun setAudioPermissionRequested() {
        dataStore.edit { it[Keys.AUDIO_PERMISSION_REQUESTED] = true }
    }

    /** Audio cards and rows start playing by themselves only when this is on. Off by default: never blast sound. */
    val autoplayAudio: Flow<Boolean> = dataStore.data.map { it[Keys.AUTOPLAY_AUDIO] ?: false }

    suspend fun setAutoplayAudio(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTOPLAY_AUDIO] = enabled }
    }

    val deletionSettings: Flow<DeletionSettings> = dataStore.data.map {
        DeletionSettings(
            skipTrash = it[Keys.SKIP_TRASH] ?: false,
            confirmBeforeCommit = it[Keys.CONFIRM_BEFORE_COMMIT] ?: true,
        )
    }

    suspend fun setSkipTrash(enabled: Boolean) {
        dataStore.edit { it[Keys.SKIP_TRASH] = enabled }
    }

    suspend fun setConfirmBeforeCommit(enabled: Boolean) {
        dataStore.edit { it[Keys.CONFIRM_BEFORE_COMMIT] = enabled }
    }

    val cleanupTotals: Flow<CleanupTotals> = dataStore.data.map {
        CleanupTotals(
            bytesFreed = it[Keys.BYTES_FREED] ?: 0L,
            itemsRemoved = it[Keys.ITEMS_REMOVED] ?: 0L,
            swipes = it[Keys.SWIPES] ?: 0L,
        )
    }

    /** +1 per swipe decision, -1 per undo (never below zero). */
    suspend fun addSwipes(delta: Int) {
        dataStore.edit { it[Keys.SWIPES] = ((it[Keys.SWIPES] ?: 0L) + delta).coerceAtLeast(0L) }
    }

    /** Adds to the lifetime totals atomically. */
    suspend fun addFreed(bytes: Long, items: Int) {
        if (bytes <= 0L && items <= 0) return
        dataStore.edit {
            it[Keys.BYTES_FREED] = (it[Keys.BYTES_FREED] ?: 0L) + bytes.coerceAtLeast(0L)
            it[Keys.ITEMS_REMOVED] = (it[Keys.ITEMS_REMOVED] ?: 0L) + items.coerceAtLeast(0)
        }
    }

    /**
     * Takes restored items back out of the lifetime totals and, when a goal is set, adjusts its baseline, in one edit
     * so a commit cannot interleave. [transform] gets the current totals and the goal's start (null without a goal).
     */
    suspend fun applyRestored(transform: (FreedTotals, goalSetAtMillis: Long?) -> FreedTotals) {
        dataStore.edit {
            val hasGoal = it[Keys.GOAL_TARGET] != null
            val current = FreedTotals(
                lifetimeBytes = it[Keys.BYTES_FREED] ?: 0L,
                lifetimeItems = it[Keys.ITEMS_REMOVED] ?: 0L,
                goalBaselineBytes = if (hasGoal) it[Keys.GOAL_BASELINE] ?: 0L else null,
            )
            val updated = transform(current, if (hasGoal) it[Keys.GOAL_SET_AT] ?: 0L else null)
            it[Keys.BYTES_FREED] = updated.lifetimeBytes.coerceAtLeast(0L)
            it[Keys.ITEMS_REMOVED] = updated.lifetimeItems.coerceAtLeast(0L)
            if (hasGoal && updated.goalBaselineBytes != null) it[Keys.GOAL_BASELINE] = updated.goalBaselineBytes.coerceAtLeast(0L)
        }
    }

    /** MediaStore bucket ids of the folders the app is limited to; null for all folders. See `FolderScope`. */
    val folderScope: Flow<Set<Long>?> = dataStore.data.map { prefs ->
        prefs[Keys.FOLDER_SCOPE]?.mapNotNullTo(HashSet()) { it.toLongOrNull() }?.ifEmpty { null }
    }

    suspend fun setFolderScope(bucketIds: Set<Long>?) {
        dataStore.edit {
            if (bucketIds.isNullOrEmpty()) it.remove(Keys.FOLDER_SCOPE) else it[Keys.FOLDER_SCOPE] = bucketIds.mapTo(HashSet()) { id -> id.toString() }
        }
    }

    /** Browser layout: 0 for the list, otherwise the number of grid columns. */
    val browseColumns: Flow<Int> = dataStore.data.map { it[Keys.BROWSE_COLUMNS] ?: DEFAULT_BROWSE_COLUMNS }

    suspend fun setBrowseColumns(columns: Int) {
        dataStore.edit { it[Keys.BROWSE_COLUMNS] = columns }
    }

    /** Key of the deck the user last decided something in, for "Continue"; null before the first swipe. */
    val lastDeckKey: Flow<String?> = dataStore.data.map { it[Keys.LAST_DECK] }

    suspend fun setLastDeckKey(key: String) {
        dataStore.edit { it[Keys.LAST_DECK] = key }
    }

    /** Order of the folder and month decks, and whether finished decks are hidden, on the Swipe tab. */
    val deckListOptions: Flow<DeckListOptions> = dataStore.data.map {
        DeckListOptions(
            sort = DeckSort.fromKey(it[Keys.DECK_SORT]),
            hideFinished = it[Keys.HIDE_FINISHED_DECKS] ?: false,
            pinned = pinnedDecks(it[Keys.PINNED_DECKS]),
        )
    }

    /** Puts a deck ([key] is a `DeckId.key`) at the top of the Swipe tab, or takes it back down. The newest pin is first. */
    suspend fun setDeckPinned(key: String, pinned: Boolean) {
        dataStore.edit {
            val others = pinnedDecks(it[Keys.PINNED_DECKS]) - key
            it[Keys.PINNED_DECKS] = (if (pinned) listOf(key) + others else others).joinToString("\n")
        }
    }

    private fun pinnedDecks(stored: String?): List<String> = stored.orEmpty().split('\n').filter { it.isNotEmpty() }

    suspend fun setDeckSort(sort: DeckSort) {
        dataStore.edit { it[Keys.DECK_SORT] = sort.key }
    }

    suspend fun setHideFinishedDecks(hide: Boolean) {
        dataStore.edit { it[Keys.HIDE_FINISHED_DECKS] = hide }
    }

    /** Whether the storage card on Home shows what the space is used for. */
    val storageDetailsOpen: Flow<Boolean> = dataStore.data.map { it[Keys.STORAGE_DETAILS_OPEN] ?: false }

    suspend fun setStorageDetailsOpen(open: Boolean) {
        dataStore.edit { it[Keys.STORAGE_DETAILS_OPEN] = open }
    }

    /** What "Free up space" on Home listed last; null before the first count and after a format change. */
    val freeUpHints: Flow<FreeUpHints?> = dataStore.data.map { prefs ->
        prefs[Keys.FREE_UP_HINTS]?.let { runCatching { json.decodeFromString<FreeUpHints>(it) }.getOrNull() }
    }

    suspend fun setFreeUpHints(hints: FreeUpHints) {
        dataStore.edit { it[Keys.FREE_UP_HINTS] = json.encodeToString(hints) }
    }

    /** Size asked for in the last quick round, for "Another round". */
    val roundSize: Flow<Int> = dataStore.data.map { prefs ->
        prefs[Keys.ROUND_SIZE]?.takeIf { it in DeckId.Round.SIZES } ?: DeckId.Round.SIZES.first()
    }

    suspend fun setRoundSize(size: Int) {
        dataStore.edit { it[Keys.ROUND_SIZE] = size }
    }

    /** Short sounds on delete, keep and a finished deck. Off by default: never make noise unasked. */
    val swipeSounds: Flow<Boolean> = dataStore.data.map { it[Keys.SWIPE_SOUNDS] ?: false }

    suspend fun setSwipeSounds(enabled: Boolean) {
        dataStore.edit { it[Keys.SWIPE_SOUNDS] = enabled }
    }

    /** Swipe decks fill the whole screen, without bars (off by default). */
    val swipeFullScreen: Flow<Boolean> = dataStore.data.map { it[Keys.SWIPE_FULL_SCREEN] ?: false }

    suspend fun setSwipeFullScreen(enabled: Boolean) {
        dataStore.edit { it[Keys.SWIPE_FULL_SCREEN] = enabled }
    }

    /** Sideways swipes move through a deck instead of deciding (off by default). */
    val browseMode: Flow<Boolean> = dataStore.data.map { it[Keys.BROWSE_MODE] ?: false }

    suspend fun setBrowseMode(enabled: Boolean) {
        dataStore.edit { it[Keys.BROWSE_MODE] = enabled }
    }

    /** Where the user stopped browsing each of the last decks (see `BrowsePlaces`). */
    val browsePlaces: Flow<String?> = dataStore.data.map { it[Keys.BROWSE_PLACES] }

    suspend fun updateBrowsePlaces(change: (String?) -> String) {
        dataStore.edit { it[Keys.BROWSE_PLACES] = change(it[Keys.BROWSE_PLACES]) }
    }

    /** Set once the user opened smart cleanup; from then on analysis also catches up in the background. */
    val smartAnalysisEnabled: Flow<Boolean> = dataStore.data.map { it[Keys.SMART_ANALYSIS_ENABLED] ?: false }

    suspend fun setSmartAnalysisEnabled() {
        dataStore.edit { it[Keys.SMART_ANALYSIS_ENABLED] = true }
    }

    // --- Compression ----------------------------------------------------------------------------------

    val compressionSettings: Flow<CompressionSettings> = dataStore.data.map {
        CompressionSettings(
            videoPreset = VideoPreset.fromKey(it[Keys.COMPRESS_VIDEO_PRESET]),
            photoPreset = PhotoPreset.fromStored(it[Keys.COMPRESS_PHOTO_PRESET], it[Keys.COMPRESS_PHOTO_PRESET_VERSION]),
            photoMaxDimension = PhotoMaxDimension.fromKey(it[Keys.COMPRESS_PHOTO_MAX]),
            originals = OriginalHandling.fromKey(it[Keys.COMPRESS_ORIGINALS]),
        )
    }

    suspend fun setCompressionSettings(settings: CompressionSettings) {
        dataStore.edit {
            it[Keys.COMPRESS_VIDEO_PRESET] = settings.videoPreset.key
            it[Keys.COMPRESS_PHOTO_PRESET] = settings.photoPreset.key
            it[Keys.COMPRESS_PHOTO_PRESET_VERSION] = PhotoPreset.PREF_VERSION
            it[Keys.COMPRESS_PHOTO_MAX] = settings.photoMaxDimension.key
            it[Keys.COMPRESS_ORIGINALS] = settings.originals.key
        }
    }

    /** The compression queue's control mode (pause, low space, cancel). */
    val compressQueueMode: Flow<QueueMode> = dataStore.data.map { prefs ->
        QueueMode.entries.firstOrNull { it.name == prefs[Keys.COMPRESS_QUEUE_MODE] } ?: QueueMode.ACTIVE
    }

    suspend fun setCompressQueueMode(mode: QueueMode) {
        dataStore.edit { it[Keys.COMPRESS_QUEUE_MODE] = mode.name }
    }

    // --- Auto-shrink ------------------------------------------------------------------------------------

    /** Auto-shrink old media (off by default). */
    val autoShrinkSettings: Flow<AutoShrinkSettings> = dataStore.data.map {
        AutoShrinkSettings(
            enabled = it[Keys.AUTO_SHRINK_ENABLED] ?: false,
            kinds = AutoShrinkKinds.fromKey(it[Keys.AUTO_SHRINK_KINDS]),
            olderThan = AutoShrinkAge.fromKey(it[Keys.AUTO_SHRINK_AGE]),
        )
    }

    suspend fun setAutoShrinkSettings(settings: AutoShrinkSettings) {
        dataStore.edit {
            it[Keys.AUTO_SHRINK_ENABLED] = settings.enabled
            it[Keys.AUTO_SHRINK_KINDS] = settings.kinds.key
            it[Keys.AUTO_SHRINK_AGE] = settings.olderThan.key
        }
    }

    // --- Goal -------------------------------------------------------------------------------------------

    val goal: Flow<Goal?> = dataStore.data.map { prefs ->
        val target = prefs[Keys.GOAL_TARGET] ?: return@map null
        Goal(
            targetBytes = target,
            setAtMillis = prefs[Keys.GOAL_SET_AT] ?: 0L,
            baselineBytes = prefs[Keys.GOAL_BASELINE] ?: 0L,
            celebrated = prefs[Keys.GOAL_CELEBRATED] ?: false,
        )
    }

    /** Sets the goal with a baseline read inside the same edit, so a commit cannot slip between read and write. */
    suspend fun startGoal(targetBytes: Long, nowMillis: Long, create: (target: Long, lifetime: Long, now: Long) -> Goal) {
        dataStore.edit {
            val goal = create(targetBytes, it[Keys.BYTES_FREED] ?: 0L, nowMillis)
            it[Keys.GOAL_TARGET] = goal.targetBytes
            it[Keys.GOAL_SET_AT] = goal.setAtMillis
            it[Keys.GOAL_BASELINE] = goal.baselineBytes
            it[Keys.GOAL_CELEBRATED] = false
        }
    }

    suspend fun setGoalCelebrated() {
        dataStore.edit { if (it[Keys.GOAL_TARGET] != null) it[Keys.GOAL_CELEBRATED] = true }
    }

    suspend fun clearGoal() {
        dataStore.edit {
            it.remove(Keys.GOAL_TARGET)
            it.remove(Keys.GOAL_SET_AT)
            it.remove(Keys.GOAL_BASELINE)
            it.remove(Keys.GOAL_CELEBRATED)
        }
    }

    // --- Appearance and first-run ---------------------------------------------------------------------

    val appearance: Flow<AppearanceSettings> = dataStore.data.map { prefs ->
        AppearanceSettings(
            theme = ThemeMode.entries.firstOrNull { it.name == prefs[Keys.THEME] } ?: ThemeMode.SYSTEM,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
        )
    }

    suspend fun setTheme(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    /** The first-run introduction (gestures, staging, trash, on-device) was finished or skipped. */
    val introSeen: Flow<Boolean> = dataStore.data.map { it[Keys.INTRO_SEEN] ?: false }

    suspend fun setIntroSeen() {
        dataStore.edit { it[Keys.INTRO_SEEN] = true }
    }

    /**
     * The first-run swipe tutorial was finished or skipped. Settings > "Show swipe tutorial" sets it back to false so
     * the next deck opened shows it again; changing the swipe actions never does.
     */
    val swipeHintSeen: Flow<Boolean> = dataStore.data.map { it[Keys.SWIPE_HINT_SEEN] ?: false }

    suspend fun setSwipeHintSeen(seen: Boolean = true) {
        dataStore.edit { it[Keys.SWIPE_HINT_SEEN] = seen }
    }

    /** Home's single "turn on usage access" suggestion was dismissed. */
    val suggestionPromptDismissed: Flow<Boolean> = dataStore.data.map { it[Keys.SUGGESTION_PROMPT_DISMISSED] ?: false }

    suspend fun setSuggestionPromptDismissed() {
        dataStore.edit { it[Keys.SUGGESTION_PROMPT_DISMISSED] = true }
    }

    /**
     * The first-run quick win ("free your first gigabyte"): pending until dismissed or completed, then never offered
     * again. Cleared by "Reset all app data" like every preference outside `ResetScope.PREFERENCES_KEPT`.
     */
    val quickWinStatus: Flow<QuickWinStatus> = dataStore.data.map { prefs ->
        QuickWinStatus.entries.firstOrNull { it.name == prefs[Keys.QUICK_WIN_STATE] } ?: QuickWinStatus.PENDING
    }

    /** Records a dismissal or completion; a completed quick win is never turned back into a dismissed one. */
    suspend fun setQuickWinStatus(status: QuickWinStatus) {
        dataStore.edit {
            if (it[Keys.QUICK_WIN_STATE] != QuickWinStatus.COMPLETED.name) it[Keys.QUICK_WIN_STATE] = status.name
        }
    }

    // --- Swipe actions ---------------------------------------------------------------------------------

    /** What each swipe direction does (Settings > Swipe actions). */
    val swipeActions: Flow<SwipeActionMap> = dataStore.data.map { SwipeActionMap.decode(it[Keys.SWIPE_ACTIONS]) }

    suspend fun setSwipeActions(map: SwipeActionMap) {
        dataStore.edit { it[Keys.SWIPE_ACTIONS] = map.encode() }
    }

    /** Read-modify-write of the swipe actions in one edit. */
    suspend fun updateSwipeActions(transform: (SwipeActionMap) -> SwipeActionMap) {
        dataStore.edit { it[Keys.SWIPE_ACTIONS] = transform(SwipeActionMap.decode(it[Keys.SWIPE_ACTIONS])).encode() }
    }

    /** How the action buttons are drawn over the swipe card. */
    val swipeButtons: Flow<SwipeButtons> = dataStore.data.map { SwipeButtons.fromKey(it[Keys.SWIPE_BUTTONS]) }

    suspend fun setSwipeButtons(buttons: SwipeButtons) {
        dataStore.edit { it[Keys.SWIPE_BUTTONS] = buttons.key }
    }

    /**
     * "Reset to defaults" under Swipe actions: directions (so sideways swipes decide again) and the card's buttons, in
     * one edit. The album stays.
     */
    suspend fun resetSwipeActions() {
        dataStore.edit(::resetSwipeActions)
    }

    /** The album "Move to an album" files into; null until the user picks one. */
    val swipeAlbumTarget: Flow<AlbumTarget?> = dataStore.data.map { prefs ->
        val path = prefs[Keys.SWIPE_ALBUM_PATH]
        val name = prefs[Keys.SWIPE_ALBUM_NAME]
        if (path.isNullOrBlank() || name == null) null else AlbumTarget(path, name)
    }

    suspend fun setSwipeAlbumTarget(target: AlbumTarget?) {
        dataStore.edit {
            if (target == null) {
                it.remove(Keys.SWIPE_ALBUM_PATH)
                it.remove(Keys.SWIPE_ALBUM_NAME)
            } else {
                it[Keys.SWIPE_ALBUM_PATH] = target.relativePath
                it[Keys.SWIPE_ALBUM_NAME] = target.name
            }
        }
    }

    // --- Reminders ------------------------------------------------------------------------------------

    val reminderSettings: Flow<ReminderSettings> = dataStore.data.map { prefs ->
        prefs[Keys.REMINDER_SETTINGS]?.let { decode(ReminderSettings.serializer(), it) } ?: ReminderSettings()
    }

    suspend fun updateReminderSettings(transform: (ReminderSettings) -> ReminderSettings) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.REMINDER_SETTINGS]?.let { decode(ReminderSettings.serializer(), it) } ?: ReminderSettings()
            prefs[Keys.REMINDER_SETTINGS] = json.encodeToString(ReminderSettings.serializer(), transform(current))
        }
    }

    val reminderState: Flow<ReminderState> = dataStore.data.map { prefs ->
        prefs[Keys.REMINDER_STATE]?.let { decode(ReminderState.serializer(), it) } ?: ReminderState()
    }

    /** Read-modify-write of the reminder bookkeeping in one edit (worker, dismiss receiver and app may race). */
    suspend fun updateReminderState(transform: (ReminderState) -> ReminderState) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.REMINDER_STATE]?.let { decode(ReminderState.serializer(), it) } ?: ReminderState()
            prefs[Keys.REMINDER_STATE] = json.encodeToString(ReminderState.serializer(), transform(current))
        }
    }

    // --- Reset ----------------------------------------------------------------------------------------

    /** "Reset all app data": removes every preference except the ones [ResetScope] keeps. */
    suspend fun resetAll() {
        dataStore.edit { prefs ->
            val keys = prefs.asMap().keys
            val kept = ResetScope.keptPreferences(keys.map { it.name })
            keys.filter { it.name !in kept }.forEach { prefs.remove(it) }
        }
    }

    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, text: String): T? = try {
        json.decodeFromString(serializer, text)
    } catch (_: IllegalArgumentException) {
        null // Unreadable (e.g. written by a newer version): fall back to defaults.
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private object Keys {
        val MEDIA_PERMISSION_REQUESTED = booleanPreferencesKey("media_permission_requested")
        val AUDIO_PERMISSION_REQUESTED = booleanPreferencesKey("audio_permission_requested")
        val AUTOPLAY_AUDIO = booleanPreferencesKey("autoplay_audio")
        val SKIP_TRASH = booleanPreferencesKey("skip_trash")
        val CONFIRM_BEFORE_COMMIT = booleanPreferencesKey("confirm_before_commit")
        val BYTES_FREED = longPreferencesKey("lifetime_bytes_freed")
        val ITEMS_REMOVED = longPreferencesKey("lifetime_items_removed")
        val LAST_DECK = stringPreferencesKey("last_deck")
        val FOLDER_SCOPE = stringSetPreferencesKey("folder_scope")
        val BROWSE_COLUMNS = intPreferencesKey("browse_columns")
        val SMART_ANALYSIS_ENABLED = booleanPreferencesKey("smart_analysis_enabled")
        val COMPRESS_VIDEO_PRESET = stringPreferencesKey("compress_video_preset")
        val COMPRESS_PHOTO_PRESET = stringPreferencesKey("compress_photo_preset")
        val COMPRESS_PHOTO_PRESET_VERSION = intPreferencesKey("compress_photo_preset_version")
        val COMPRESS_PHOTO_MAX = stringPreferencesKey("compress_photo_max_dimension")
        val COMPRESS_ORIGINALS = stringPreferencesKey("compress_originals")
        val COMPRESS_QUEUE_MODE = stringPreferencesKey("compress_queue_mode")
        val AUTO_SHRINK_ENABLED = booleanPreferencesKey("auto_shrink_enabled")
        val AUTO_SHRINK_KINDS = stringPreferencesKey("auto_shrink_kinds")
        val AUTO_SHRINK_AGE = stringPreferencesKey("auto_shrink_age")
        val SWIPES = longPreferencesKey("lifetime_swipes")
        val GOAL_TARGET = longPreferencesKey("goal_target_bytes")
        val GOAL_SET_AT = longPreferencesKey("goal_set_at_millis")
        val GOAL_BASELINE = longPreferencesKey("goal_baseline_bytes")
        val GOAL_CELEBRATED = booleanPreferencesKey("goal_celebrated")
        val THEME = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val INTRO_SEEN = booleanPreferencesKey("intro_seen")
        val SWIPE_HINT_SEEN = booleanPreferencesKey("swipe_hint_seen")
        val REMINDER_SETTINGS = stringPreferencesKey("reminder_settings")
        val REMINDER_STATE = stringPreferencesKey("reminder_state")
        val SUGGESTION_PROMPT_DISMISSED = booleanPreferencesKey("suggestion_prompt_dismissed")
        val SWIPE_ACTIONS = stringPreferencesKey("swipe_actions")
        val QUICK_WIN_STATE = stringPreferencesKey("quick_win_state")
        val SWIPE_ALBUM_PATH = stringPreferencesKey("swipe_album_path")
        val SWIPE_ALBUM_NAME = stringPreferencesKey("swipe_album_name")
        val DECK_SORT = stringPreferencesKey("deck_sort")
        val HIDE_FINISHED_DECKS = booleanPreferencesKey("hide_finished_decks")
        val PINNED_DECKS = stringPreferencesKey("pinned_decks")
        val STORAGE_DETAILS_OPEN = booleanPreferencesKey("storage_details_open")
        val FREE_UP_HINTS = stringPreferencesKey("free_up_hints")
        val ROUND_SIZE = intPreferencesKey("round_size")
        val SWIPE_SOUNDS = booleanPreferencesKey("swipe_sounds")
        val SWIPE_FULL_SCREEN = booleanPreferencesKey("swipe_full_screen")
        val BROWSE_MODE = booleanPreferencesKey("browse_mode")
        val BROWSE_PLACES = stringPreferencesKey("browse_places")
        val SWIPE_BUTTONS = stringPreferencesKey("swipe_buttons")
    }

    companion object {
        const val DEFAULT_BROWSE_COLUMNS = 4

        /** What [resetSwipeActions] does to the stored preferences (default directions, default buttons, no browsing). */
        internal fun resetSwipeActions(prefs: MutablePreferences) {
            prefs[Keys.SWIPE_ACTIONS] = SwipeActionMap.DEFAULT.encode()
            prefs.remove(Keys.SWIPE_BUTTONS)
            prefs.remove(Keys.BROWSE_MODE)
        }
    }
}
