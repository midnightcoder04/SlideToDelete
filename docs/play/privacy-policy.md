# SlideToDelete privacy policy

Last updated: 21 Dec 2026. Developer: midnightcoder04. Contact: hh7662202@gmail.com.

## Summary

SlideToDelete works entirely on your device. The app does not declare the `INTERNET` permission, so it cannot
send anything anywhere. It has no accounts, no ads, no analytics, no crash reporting and no third-party SDKs that
collect data. The developer receives no data from the app.

## What the app reads

- **Photos and videos** (through Android's MediaStore) to show what uses space, build swipe decks, filters and
  smart cleanups (duplicates, similar, blurry and dark photos, screenshots, chat-app media, large and long videos,
  photo categories), and to compress items you choose.
- **Photo categories** (documents and text, food, pets and animals, landscapes, vehicles, people) are worked out on
  your phone by a small image-recognition model that is part of the app, Android's built-in face detector and a text
  detector. Each photo gets at most one category and a confidence score. Nothing is uploaded or downloaded for this,
  faces are not recognised or identified (the app only notes that a face is present), and the categories are guesses
  the app never acts on by itself.
- **Audio files** (through Android's MediaStore, only if you allow audio access when you open the Audio screen) to
  group music, recordings, voice notes, podcasts and ringtones by size and kind, find exact duplicates, play a file
  so you can decide, and stage the ones you choose for deletion. Declining audio access changes nothing else.
- **Favourites** (the star you set in your gallery or music app), so favourites can be protected from cleanup.
- **Files in folders you pick** with the system folder picker (for example Download or a chat app's folder), to find
  APKs, copies, large and old documents and duplicate files of any type, and to size folders in the storage map. Only
  the folders you pick, and you can revoke them in Settings.
- **A folder on an SD card or USB drive you pick** as the destination for "Move to SD card or USB". The app writes
  only inside a `SlideToDelete` folder there, copies only what you select and confirm, and never overwrites a file.
- **Installed apps with a launcher icon, their sizes and last-used dates** (only if you grant usage access), for the
  unused-apps view.
- **Free storage space** (no permission needed), for the home screen, the widget and the optional low-storage reminder.

## What the app stores, and where

Everything stays in the app's private storage on your device:

- A database: an index of your photos and videos (names, sizes, dates, folders, favourite flag) and, with audio
  access, your audio files (also title, artist, album and kind), the albums you protected, analysis results used by smart
  cleanups (content hashes, similarity hashes, sharpness and brightness scores, each photo's category and its
  confidence score), your decisions (items staged for
  deletion, items marked keep, swipe history, saved filters), the compression and move queues, content hashes of files
  checked for duplicates, records of files in the app's trash, and a log of how much space was freed and how (for the stats screen).
- Preferences: your settings, goal, reminder settings, lifetime totals and first-run flags, and the move destination
  (excluded from backup: it only makes sense on this device).
- A cache of folder sizes for the storage map, and temporary files while compressing (removed afterwards).

Android's own backup may include the preferences if you have device backup turned on; the database and the
storage-map cache are excluded from backup and device transfer. Backups are handled by Android and your backup provider, not
by the developer.

## Deleting and moving your files

Nothing is deleted while you swipe or select. Items are only removed after you review and confirm them:

- Photos, videos and audio files go to Android's system trash by default (Android empties it, usually after 30 days), or are
  deleted permanently if you turned on "Skip trash". Android shows its own confirmation unless you granted
  "Media management".
- Other files go to the app's own trash folder (`.SlideToDeleteTrash`) and are deleted automatically 30 days later,
  unless you restore them or empty the trash first.
- When you compress an item, the original is kept or moved to the trash, as you choose in Settings.

Reminders and the home-screen widget never delete anything; they only open the app.

## Sharing, favourites and albums

These happen only when you choose them:

- **Share.** When you share a photo, video or audio file, or the "space freed" card from the Stats screen, the app
  hands it to Android's share sheet and you pick the receiving app. What that app does with it is covered by that
  app's own privacy policy. The "space freed" card is an image made on your phone; it shows the amount of space
  freed, the number of items and the date counting started, and no photos or file names.
- **Add to favourites.** The app asks Android to set the favourite star on the item. Android may show its own
  confirmation.
- **Move to an album.** The app asks Android to move the item to the folder you pick on the phone. Nothing is copied
  off the device.

## Permissions

| Permission | Why |
|---|---|
| `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO` (Android 13+), `READ_EXTERNAL_STORAGE` (Android 11-12) | Read your photos and videos. |
| `READ_MEDIA_AUDIO` (Android 13+; covered by `READ_EXTERNAL_STORAGE` on Android 11-12) | Read your audio files for the Audio cleanup. Asked only when you open the Audio screen. |
| `READ_MEDIA_VISUAL_USER_SELECTED` (Android 14+) | Lets you grant access to selected photos only; the app then offers to ask for full access. |
| `ACCESS_MEDIA_LOCATION` | Read the original, unredacted bytes of a photo or video (`MediaStore.setRequireOriginal`). Used only (1) to compute content hashes so exact duplicates are detected on identical original files, (2) when you compress an item, to copy its existing metadata, including location, into the smaller copy, and (3) when you move an item to an SD card or USB drive, so the copy is byte-for-byte the original. Location is never shown, stored separately, or sent anywhere. |
| `MANAGE_MEDIA` (optional special access) | Lets confirmed trash/delete requests complete without Android's per-batch confirmation dialog. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `FOREGROUND_SERVICE_MEDIA_PROCESSING` | Compression runs as a foreground task with a progress notification (media processing on Android 15+, data sync before). |
| `POST_NOTIFICATIONS` | Compression progress and results; optional reminders. Asked when you start compression or turn a reminder on. |
| `PACKAGE_USAGE_STATS` (usage access, granted in system settings) | App sizes and last-used dates in the unused-apps view. |
| `REQUEST_DELETE_PACKAGES` | Opens Android's uninstall confirmation for an app you choose. Android always asks. |
| Package visibility for launcher apps (`<queries>`) | List apps that have a launcher icon. The app does not request visibility of all packages. |

### Sideloaded "full" version only

A separate build that is not distributed on Google Play additionally requests `MANAGE_EXTERNAL_STORAGE` (all-files
access), used to scan the Download folder and shared storage, find empty folders, and move files you choose into
the app's trash. The Google Play version does not request or use it.

## Optional reminders

Off by default. If you turn them on, the app checks periodically, on the device, whether free space is below your
threshold or a weekly/monthly reminder is due, and shows at most one notification a day.

## Your choices

- Revoke any permission in Android settings at any time.
- Settings > Advanced > "Reset all app data" clears the app's database and preferences. It does not touch your photos, videos or
  files, does not empty Android's trash, and keeps the records of the app's own trash so those files can still be
  restored until they expire.
- Uninstalling the app removes all of its private data. Files in the app's trash folder are not part of the app's
  private storage; restore or empty them before uninstalling.

## Children

The app is not directed at children and collects no data from anyone.

## Changes

Updates to this policy will be published at https://github.com/midnightcoder04/SlideToDelete/blob/main/docs/play/privacy-policy.md with a new date.
