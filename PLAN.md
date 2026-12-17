# SlideToDelete — Android storage-cleanup app

## Context
Greenfield app (empty folder `/Users/abq/Documents/Github/Builds/SlidetoDelete`, not yet a git repo).
Goal: a feature-rich utility for freeing space on an Android phone, centred on swipe-to-delete,
plus filters and smart cleanups. Personal use first, but built so it can go on Google Play.

Decisions made with the user:
- **Stack:** native Kotlin + Jetpack Compose (least to install; Rust/Flutter rejected because
  media, trash and permission APIs are Java/Kotlin-only and would need bridge code anyway).
- **File access:** three tiers, two build flavors (`play` without all-files access, `full` with it).
- **Testing:** user's own Android phone over USB (no emulator image).

## Who builds it
Per user instruction, implementation is done by **Opus 5.5**: each phase is handed to an Opus
subagent (Agent tool, `model: opus`) with this plan as its brief, one phase at a time in sequence.
The main session only does machine setup, briefs each phase, and checks the build/test output
before starting the next phase. (Alternative: the user runs `/model` to switch the whole session
to Opus 5.5 and it builds directly.)

## Machine setup (one-time)
Present: Android Studio (bundled JDK at `/Applications/Android Studio.app/Contents/jbr/Contents/Home`), adb, brew.
Missing: Android SDK, system `java`, Gradle.
1. `brew install --cask android-commandlinetools`, then `sdkmanager` → `platform-tools`,
   latest stable `platforms;android-NN` and matching `build-tools` (check current versions at build time). ~1.5 GB.
2. Set `JAVA_HOME` to the Android Studio JDK and `ANDROID_HOME` in the project (`local.properties`), no global shell changes needed.
3. Bootstrap the Gradle wrapper in the project (temporary `brew install gradle` or direct wrapper download).
4. `git init`, `.gitignore`.
Disk is at 19 GB free — no emulator, no NDK.

## Project shape
Single Gradle module `app`, package `app.slidetodelete` (rename-able), minSdk 30 (Android 11,
needed for system trash), target = latest stable SDK.
Libraries: Compose + Material 3, Navigation Compose, Room, DataStore, WorkManager, Coil (image/video
thumbnails), Media3 (video preview + Transformer for compression), Hilt, kotlinx-coroutines.
No `INTERNET` permission.

```
app/src/main/java/app/slidetodelete/
  data/media/      MediaStore queries, MediaItem model, MediaIndexer (WorkManager)
  data/db/         Room: indexed items, hashes, keep-decisions, staged deletions
  data/delete/     DeletionEngine: trash / restore / permanent delete, batch requests
  data/access/     AccessTier: permission state + request flows
  feature/home/    storage overview, cleanup cards, goal progress
  feature/swipe/   deck picker, swipe card stack, undo, review screen
  feature/browse/  filter + sort + multi-select grid
  feature/smart/   duplicates, similar, blurry, screenshots, chat media, downloads
  feature/compress/ video/photo re-encode
  feature/apps/    unused/large apps
  feature/map/     storage treemap
  feature/trash/   trash screen (restore / empty)
  feature/settings/
app/src/full/AndroidManifest.xml   adds MANAGE_EXTERNAL_STORAGE only
app/src/play/                      empty overlay
```

## Access tiers (`data/access`)
| Tier | Grant | Unlocks | Play |
|---|---|---|---|
| 1 | `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` (Android 13+), `READ_EXTERNAL_STORAGE` (11–12) | Swipe, browser, duplicates, similar, blurry, screenshots, compression | Safe |
| 1b | `MANAGE_MEDIA` special access (Android 12+, optional) | Trash/delete without the per-batch system dialog | Safe |
| 2 | System folder picker (`ACTION_OPEN_DOCUMENT_TREE`, persisted) | Non-media files in chosen folders (documents, APKs, chat folders) | Safe |
| 3 | All-files access toggle (`full` flavor only) | Whole Downloads, full storage map, empty folders, any file type | Needs declaration |
| — | Usage access (`PACKAGE_USAGE_STATS`) | App sizes and last-used dates | Safe |

Rules: ask for a tier only when the user opens a feature that needs it; each feature exposes a
`requiredTier` and degrades gracefully (e.g. Downloads cleanup in `play` asks for a folder pick).
Handle Android 14 "selected photos only" by prompting for full access. `BuildConfig.ALL_FILES`
flag gates Tier 3 UI so `play` never references it.

## Swipe feature (`feature/swipe`)
- Left = delete, right = keep, up = decide later; buttons below card mirror the gestures. Down unused.
- Swipes write to a `staged_deletion` table only. Undo pops a session stack (unlimited within session;
  persisted so an app kill doesn't lose it).
- "Review & free X GB" screen: grid of staged items, tap to un-stage, then one commit.
- Commit via `DeletionEngine`: `MediaStore.createTrashRequest` (default) or `createDeleteRequest`
  (setting "Skip trash"); with `MANAGE_MEDIA` no dialog. Non-media files (Tier 2/3): app-managed
  trash folder with 30-day auto-purge via WorkManager.
- Keeps recorded in `keep_decision` so items don't resurface; resettable per deck.
- Decks: folder, month, screenshots, videos, largest-first, random, any saved browser filter.
- Videos autoplay muted in the card; size, date and folder shown as overlay.

## Other features
- **Browser:** filter by type, size range, date range, folder, video duration; sort; multi-select; "swipe this filter".
- **Exact duplicates:** group by size → partial hash → full hash (cached in Room).
- **Similar photos / bursts:** 64-bit dHash + time proximity clustering; suggest sharpest (Laplacian variance); user confirms.
- **Blurry / dark:** same sharpness score + mean luminance, computed during indexing on downscaled bitmaps.
- **Old screenshots & screen recordings**, **chat media** (WhatsApp/Telegram buckets), **Downloads** (APKs, `name (1).ext` copies, large docs).
- **Compress:** Media3 Transformer to HEVC at lower bitrate/resolution; photos to lower-quality HEIC/JPEG; replace original only after success, original goes to trash.
- **Unused apps:** `StorageStatsManager` + `UsageStatsManager`, launcher-intent `<queries>` (no `QUERY_ALL_PACKAGES`); deep link to uninstall / app storage settings. No fake cache cleaning.
- **Storage map:** treemap by folder/type, tap to drill in (full depth needs Tier 3).
- **Goals & nudges:** "free N GB" progress, low-storage notification, weekly swipe reminder (`POST_NOTIFICATIONS`).

## Build phases (each ends installable on the phone)
1. **Foundation:** setup above, project skeleton, flavors, Tier 1 permission flow, `MediaIndexer`, home screen with storage overview.
2. **Swipe:** decks, card stack, staging, undo, review, `DeletionEngine`, trash screen, settings (trash on/off, `MANAGE_MEDIA`).
3. **Browser:** filters, sort, multi-select, filter → deck.
4. **Smart cleanups:** duplicates, similar, blurry, screenshots, chat media, downloads; Tier 2 picker and Tier 3 toggle.
5. **Beyond deleting:** compression, unused apps, storage map.
6. **Polish:** goals, reminders, onboarding, icon, Play listing prep (privacy policy, all-files declaration text kept for optional later submission).

## Verification
- Unit tests (JVM): duplicate grouping, dHash clustering, filter query builder, staging/undo stack, trash purge scheduling.
- `./gradlew assemblePlayDebug assembleFullDebug testPlayDebugUnitTest lint` must pass each phase;
  confirm the `play` merged manifest does not contain `MANAGE_EXTERNAL_STORAGE`.
- On the phone via `adb install`: grant Tier 1, swipe a deck, undo, commit, confirm items appear in
  the system gallery's trash, restore one, then repeat with "Skip trash". Check deny/revoke paths
  for every tier and the Android 14 partial-access path if the phone is on 14+.
- Use a scratch folder of copied test photos for destructive tests before touching real media.
