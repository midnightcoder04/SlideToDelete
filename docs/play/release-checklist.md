# Release checklist

## 1. Signing (do this outside the repository)

Release builds are unsigned on purpose; no keystore, password or signing config is in the repo, and `*.jks` /
`*.keystore` are gitignored.

1. Create an upload key once: `keytool -genkeypair -v -keystore ~/keys/slidetodelete-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000`.
   Keep the file and passwords out of the project folder and backed up.
2. Enrol in Play App Signing when creating the app in Play Console (Google holds the app signing key; you sign uploads
   with the upload key).
3. Either sign the bundle after building (`jarsigner` for an AAB, `apksigner` for an APK), or add a `signingConfigs`
   block to `app/build.gradle.kts` that reads the path and passwords from environment variables or a local
   `keystore.properties` (already listed in `.gitignore`). Never commit either.

## 2. Version

In `app/build.gradle.kts` (`defaultConfig`): `versionCode` (currently 1) must increase with every upload;
`versionName` (currently 1.0.0) is what users see. `full` appends `-full` to the name.

## 3. Build

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew testPlayDebugUnitTest lintPlayDebug
./gradlew bundlePlayRelease      # upload this: app/build/outputs/bundle/playRelease/app-play-release.aab
./gradlew assemblePlayRelease    # optional APK for a local install test (sign it first)
```

Upload only the `play` flavor. The `full` flavor (`assembleFullRelease`, application id `com.madorithm.slidetodelete.full`)
is for sideloading and is not intended for Play.

## 4. Verify before upload

- Merged manifest (`app/build/intermediates/merged_manifests/playRelease/.../AndroidManifest.xml`) contains no
  `MANAGE_EXTERNAL_STORAGE`, no `QUERY_ALL_PACKAGES` and no `INTERNET`.
- `unzip -p app-play-release.apk 'classes*.dex' | strings | grep -i -E 'MANAGE_EXTERNAL_STORAGE|MANAGE_APP_ALL_FILES'`
  finds nothing.
- Play Console declarations filled from `permission-declarations.md`; Data safety from `data-safety.md`; privacy
  policy (`privacy-policy.md`, placeholders filled) published at a public URL.
- targetSdk is 36 (compileSdk 37.2). Raise targetSdk only after testing the newer platform's behaviour changes.

## 5. Device testing

Done on a phone with the `full` debug build (swiping, review and trash, share, favourites, album move,
photo compression, categories, audio, themes, large fonts, landscape) and on an Android 16 emulator with the `play`
release build (swipe, review, move to trash through Android's dialog, smart cleanup, stats). Not yet tried on a
device: video trim, motion photo to still, auto-shrink, move to SD card or USB, duplicate files, protected albums,
TalkBack, and Android 11/12.

## 6. Play Console, in order

1. Create a developer account at play.google.com/console (one-time 25 USD fee) and finish identity verification.
2. Create the app: name SlideToDelete, default language, type App, Free. Package name is `com.madorithm.slidetodelete` and
   cannot be changed after the first upload.
3. Store listing: texts from `store-listing.md`, graphics from `docs/play/assets/`.
4. App content: privacy policy URL, Ads (none), App access (no login), Content rating questionnaire, Target
   audience (not aimed at children), Data safety from `data-safety.md`, and the permission declarations from
   `permission-declarations.md` (photo and video access, foreground service types, and any other form the Console
   asks for after the first upload).
5. Upload the signed `app-play-release.aab` to the Internal testing track first and install it from Play on your own
   phone.
6. Personal accounts created after 13 November 2023 must run a Closed test with at least 12 testers opted in for 14
   days in a row before the Console lets you apply for production access. Organisation accounts skip this.
7. Apply for production access, create the production release, choose countries, send for review.

Checked for this build: the bundle's native libraries are aligned for 16 KB pages, targetSdk is 36, and the merged
manifest has no `INTERNET`, `MANAGE_EXTERNAL_STORAGE` or `QUERY_ALL_PACKAGES`.
