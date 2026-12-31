# Play Console permission declarations

Texts for the declarations the `play` build needs. Each section: feature, why the permission, why a narrower option is
not enough, what the user sees. Source of truth: `app/src/main/AndroidManifest.xml`.

## READ_MEDIA_AUDIO (Android 13+)

- **Feature:** "Audio" cleanup in the Tools tab: music, voice recordings, chat voice notes, podcasts and ringtones
  that take up space, grouped by kind with count and size, a list with playback so the user can listen before
  deciding, exact duplicates, and an audio swipe deck. Selected files are only staged; they are moved to Android's
  trash through the same Review step as photos and videos (`MediaStore.createTrashRequest` on the audio collection).
- **Why:** audio files are in MediaStore's audio collection, which `READ_MEDIA_IMAGES`/`READ_MEDIA_VIDEO` do not
  cover. On Android 11-12 the existing `READ_EXTERNAL_STORAGE` already covers it and nothing new is asked.
- **Narrower option:** the system file picker would make the user pick files one by one and cannot list audio by
  size, kind or folder, which is the point of the feature.
- **User sees:** Android's audio permission dialog only when they open the Audio screen. If they decline, the Audio
  screen explains why it needs access and offers to ask again (or opens app settings after a permanent denial); the
  rest of the app works as before. Audio is processed on the device only; the app has no internet permission.

## MANAGE_MEDIA (Media management special access)

- **Feature:** committing a reviewed batch of photos, videos and audio files to the system trash (or deleting permanently when the
  user enabled "Skip trash"), restoring from and emptying the trash, trashing originals replaced by compressed
  copies, and removing the phone copies of items whose verified copy was moved to an SD card or USB drive.
- **Why:** with this special access, Android completes the app's `MediaStore.createTrashRequest` /
  `createDeleteRequest` calls without showing its confirmation dialog for every batch of up to 500 items.
- **Narrower option:** without it the app still works; every batch shows Android's dialog. The permission is optional
  and only removes repeated dialogs after the user has already confirmed inside the app.
- **User sees:** a row "Delete without extra prompts" in Settings > Advanced that opens Android's settings page; the user switches it on there.
  The app never deletes anything the user has not reviewed and confirmed.

## PACKAGE_USAGE_STATS (Usage access)

- **Feature:** "Unused apps": installed apps with a launcher icon, sorted by size and how long since last use, with
  buttons that open Android's uninstall dialog or the app's info page.
- **Why:** `UsageStatsManager` (last-used dates) and `StorageStatsManager.queryStatsForPackage` for other apps' sizes
  both require usage access.
- **Narrower option:** none gives last-used dates or other apps' sizes. Without the access the screen explains it and
  shows apps without sizes or dates.
- **User sees:** an explanation, then Android's "Usage access" settings page where they switch it on. Data is read on
  the device only and never leaves it (the app has no internet permission).

## REQUEST_DELETE_PACKAGES

- **Feature:** "Uninstall" button in the unused-apps view.
- **Why:** required to launch `Intent.ACTION_DELETE` for another app on Android 9+.
- **Narrower option:** none; the alternative is sending the user to each app's settings page manually.
- **User sees:** Android's own uninstall confirmation for that one app. Nothing is uninstalled without it.

## Foreground service types: dataSync and mediaProcessing

- **Feature:** compressing photos and videos the user selected (re-encoding to a smaller file with Media3 Transformer
  / JPEG encoding), which can take minutes per video.
- **Why:** WorkManager runs the job as a foreground service so it survives the user leaving the app. Type
  `mediaProcessing` on Android 15+, `dataSync` on Android 11-14 where `mediaProcessing` does not exist
  (`CompressionWorker.foregroundInfo`).
- **User-visible:** an ongoing notification with progress, Pause and Cancel buttons, started only by the user tapping
  "Compress". It stops when the queue is done, paused or cancelled.
- **Narrower option:** a regular background job would be stopped by the system mid-encode, wasting battery and leaving
  partial output.
- **Also `dataSync` (all Android versions):** two user-started file jobs. "Move to SD card or USB" copies the files
  the user selected and confirmed to a folder on removable storage they picked, verifies each copy, and then removes
  the phone copy (`MoveWorker`); the duplicate-file scan reads files in folders the user granted to compare their
  contents (`DuplicateFilesWorker`). Both show an ongoing notification (the move one with Pause and Cancel), start only
  from a user action, and stop when done. Without a foreground service a long copy to a slow USB drive would be
  stopped mid-file.

## ACCESS_MEDIA_LOCATION

- **Feature:** exact-duplicate detection, and compression that keeps a photo's or video's metadata.
- **Why:** without it Android redacts location metadata from the bytes it returns, so two photos differing only in
  their GPS tags would hash as identical and be wrongly reported as duplicates. Reading through
  `MediaStore.setRequireOriginal` needs this permission. Compression also reads the original so the smaller copy keeps
  the original's EXIF/location metadata instead of silently losing it.
- **Not used for:** showing, mapping, storing separately or transmitting location. The app has no internet permission.
- **User sees:** a runtime permission dialog when opening smart cleanup or compression. If refused, duplicates are
  never claimed for unverifiable items (they are listed as "could not be checked").

## MANAGE_EXTERNAL_STORAGE (only for the optional `full` flavor; not in the Play build)

The `play` build does not declare this permission (verify in the merged manifest before every upload). Use this text
only if the `full` flavor is ever submitted:

- **Core purpose:** a storage cleaner (file management). The user reviews and removes non-media files across shared
  storage: the whole Download and Documents folders, APKs, duplicate copies, large and old files, and empty folders,
  plus a storage map of all of shared storage.
- **Why:** these files are not in MediaStore's image/video collections, and the folder picker cannot grant the
  Download root or find empty folders across storage.
- **Narrower option:** the `play` build uses media permissions plus the system folder picker for chosen folders; that
  covers most cases but not storage-wide scanning.
- **User sees:** an explanation screen, then Android's "All files access" settings page. Files are moved to the app's
  trash (restorable for 30 days) only after the user selects and confirms them.
