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

Upload only the `play` flavor. The `full` flavor (`assembleFullRelease`, application id `app.slidetodelete.full`)
is for sideloading and is not intended for Play.

## 4. Verify before upload

- Merged manifest (`app/build/intermediates/merged_manifests/playRelease/.../AndroidManifest.xml`) contains no
  `MANAGE_EXTERNAL_STORAGE`, no `QUERY_ALL_PACKAGES` and no `INTERNET`.
- `unzip -p app-play-release.apk 'classes*.dex' | strings | grep -i -E 'MANAGE_EXTERNAL_STORAGE|MANAGE_APP_ALL_FILES'`
  finds nothing.
- Play Console declarations filled from `permission-declarations.md`; Data safety from `data-safety.md`; privacy
  policy (`privacy-policy.md`, placeholders filled) published at a public URL.
- targetSdk is 36 (compileSdk 37.2). Raise targetSdk only after testing the newer platform's behaviour changes.

## 5. Device testing (still outstanding)

Nothing has been run on a phone yet. Before the first upload, go through the on-device checklist (destructive paths
first, using copied test files only), on at least one Android 13+ device and ideally Android 11/12 and 14/15.
