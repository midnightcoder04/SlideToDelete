# SlideToDelete

Android storage-cleanup app (Kotlin, Jetpack Compose, Material 3). Everything runs on the device: the app has no
internet permission. See `PLAN.md` for scope and phases.

## Features

- **Swipe decks:** left stages for deletion, right keeps, up decides later; undo; decks by folder, month,
  screenshots, videos, largest, random or a saved filter. Nothing is deleted until you review and confirm.
- **Review and trash:** commits go to Android's trash (or permanent deletion if enabled); non-media files go to the
  app's own trash for 30 days. Trash screen to restore or empty.
- **Browser:** filters, sort, multi-select, saved filters, "swipe this filter".
- **Smart cleanups:** exact duplicates (original-bytes hashes), similar photos, blurry and dark photos, old
  screenshots and recordings, chat-app media, large and long videos, downloads in picked folders.
- **Beyond deleting:** photo/video compression, unused apps (usage access), storage map.
- **Polish (phase 6):** "free N GB" goals and a stats screen with weekly history; ranked quick wins on Home; optional
  low-storage, weekly and monthly reminders (off by default); first-run introduction and swipe gesture hint;
  home-screen widget; theme and dynamic colour settings; About with open-source licences; "Reset all app data"
  (app data only, never your files or either trash).

## Build

Requires the Android SDK (path in `local.properties`) and JDK 21, e.g. the one bundled with Android Studio:

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"

./gradlew assemblePlayDebug assembleFullDebug     # debug APKs in app/build/outputs/apk/
./gradlew testPlayDebugUnitTest lintPlayDebug     # JVM unit tests + lint
./gradlew installPlayDebug                        # install on a USB-connected phone

./gradlew assemblePlayRelease assembleFullRelease # R8-minified, resource-shrunk, unsigned release APKs
./gradlew bundlePlayRelease                       # unsigned AAB for Google Play
```

Release builds are unsigned on purpose; no keystore or password is kept in the repository. Signing, versioning and
upload steps are in `docs/play/release-checklist.md`. Play listing drafts (privacy policy, permission declarations,
store text, data safety answers) are in `docs/play/`.

Flavors: `play` (Google Play, no all-files access) and `full` (sideload, adds `MANAGE_EXTERNAL_STORAGE`,
installs side by side as `app.slidetodelete.full`).
