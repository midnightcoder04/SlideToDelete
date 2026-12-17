# SlideToDelete

Android storage-cleanup app (Kotlin, Jetpack Compose, Material 3). See `PLAN.md` for scope and phases.

## Build

Requires the Android SDK (path in `local.properties`) and JDK 21, e.g. the one bundled with Android Studio:

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"

./gradlew assemblePlayDebug assembleFullDebug     # APKs in app/build/outputs/apk/
./gradlew testPlayDebugUnitTest lintPlayDebug     # JVM unit tests + lint
./gradlew installPlayDebug                        # install on a USB-connected phone
```

Flavors: `play` (Google Play, no all-files access) and `full` (sideload, adds `MANAGE_EXTERNAL_STORAGE`,
installs side by side as `app.slidetodelete.full`).
