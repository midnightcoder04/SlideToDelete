# SlideToDelete

A storage-cleanup app for Android, with an iPhone and iPad version in `ios/`: swipe through photos and videos to delete or keep them, find duplicates and other
clutter, and shrink what you keep. Everything runs on the device. The app requests no network permission, has no
ads, no account and no in-app purchases.

Kotlin, Jetpack Compose, Material 3. Android 11 (API 30) and later.

## Features

- **Swipe decks:** one card at a time, with an action per direction. Defaults: left deletes, right keeps, up decides
  later, down shares. Each direction can be set to delete, keep, later, share, add to favourites, move to an
  album or shrink, also the same on several. What was put off waits in a "Decide later" deck. Every action can be undone.
  Pinch to zoom on the card. Optional: full screen, and sideways swipes that only browse (up deletes, down shares).
- **Review before removal:** swiping only marks items. Nothing is removed until you confirm on the Review screen;
  media then goes to Android's trash, other files to the app's own 30-day trash.
- **Browse:** filters, sort, multi-select, saved filters and "swipe this filter". The Swipe tab has the same filters, to
  swipe just what matches.
- **Smart cleanup:** exact duplicates, similar photos and bursts, blurry and dark photos, old screenshots and
  screen recordings, chat-app media, large videos, duplicate files of any type, and photo categories sorted by an
  on-device model (see `docs/photo-categories.md`).
- **Shrink instead of delete:** "Looks identical" photo compression (each copy is checked against its original and
  kept only if it matches), video compression and trim, motion photo to still, optional auto-shrink of old media.
- **Move instead of delete:** copy to an SD card or USB drive, verify, then remove the phone copy.
- **Protection:** favourites and albums you choose are never offered for cleanup.
- **Also:** a reminder of the space the trash still takes, audio cleanup, unused apps, storage map, goals, stats with a shareable "space freed" card, home-screen
  widget, optional reminders.

## iPhone and iPad

`ios/` holds a native Swift app for iOS 27 and later with the same rules and its own design. `ios/Packages/SlideCore` has the
rules, the database and the photo work; `ios/App` the screens; `ios/Widgets` the widgets. The only outside dependency is
GRDB. Building, testing and releasing: [docs/appstore/release-guide.md](docs/appstore/release-guide.md). Privacy policy:
[docs/appstore/privacy-policy.md](docs/appstore/privacy-policy.md).

## Flavors

| Flavor | Package | Difference |
|---|---|---|
| `play` | `com.madorithm.slidetodelete` | For Google Play. No all-files access; folders are granted one by one. |
| `full` | `com.madorithm.slidetodelete.full` | For sideloading. Adds `MANAGE_EXTERNAL_STORAGE`; installs side by side with `play`. |

## Build

Requires the Android SDK (path in `local.properties`) and JDK 21, for example the one bundled with Android Studio:

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"

./gradlew assemblePlayDebug assembleFullDebug       # debug APKs in app/build/outputs/apk/
./gradlew testPlayDebugUnitTest lintPlayDebug       # JVM unit tests and lint (lint warnings fail the build)
./gradlew installFullDebug                          # install on a USB-connected phone

./gradlew assemblePlayRelease assembleFullRelease   # minified release APKs
./gradlew bundlePlayRelease                         # AAB for Google Play
```

No keystore or password is kept in the repository. Release builds are signed when a `keystore.properties` file
exists in the project root and are left unsigned otherwise. Signing, versioning and upload steps are in
`docs/play/release-checklist.md`.

Privacy policy: [docs/play/privacy-policy.md](docs/play/privacy-policy.md).

Dependency versions in `gradle/libs.versions.toml` are pinned deliberately.

## Project layout

```
app/src/main/java/app/slidetodelete/
  data/      index, database (Room), deletion, compression, move, analysis, preferences
  feature/   one package per screen or flow (swipe, browse, smart, compress, audio, ...)
  ui/        theme and shared components
app/schemas/ exported Room schemas, one per database version
app/src/test JVM unit tests, including a migration test for every schema version
docs/        photo-category model notes and Google Play listing drafts
```

Rules the code follows:

- Code that deletes, moves or overwrites user files lives only in `data/delete/` and `data/move/`, and an original
  is removed only after a verified copy exists.
- Every database change has a hand-written migration, an exported schema and a migration test.
- No `INTERNET` or `ACCESS_NETWORK_STATE` permission in any merged manifest.
- User-visible text lives in `strings.xml`; colours live in `ui/theme`.

## Documents

- `CHANGELOG.md`: what each version contains.
- `docs/photo-categories.md`: the bundled model, its licence and how categories are decided.
- `docs/play/`: privacy policy, permission declarations, store listing, data-safety answers, release checklist.
- `PLAN.md`: the original build plan, kept for history; it predates several features listed above.

## Licence

Apache License 2.0. See `LICENSE` and `NOTICE`.
