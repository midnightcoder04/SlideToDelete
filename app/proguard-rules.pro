# Project R8 rules. The libraries in use ship consumer rules for their own reflection:
#   Room (generated *_Impl classes), Hilt/Dagger (generated components, @HiltWorker factories),
#   WorkManager (ListenableWorker constructors), Navigation (type-safe routes), kotlinx.serialization
#   (generated serializers), Media3 (decoder/muxer extensions), Glance (RemoteViews translation), Coil.
# The rules below cover what is specific to this app or what we do not want to depend on implicitly.

# Keep line numbers for readable stack traces from user reports; the mapping file stays with the build.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# WorkManager instantiates workers by the class name it persisted in its own database. Hilt workers are created
# through HiltWorkerFactory, but the stored name must still resolve after an app update, so never rename them.
-keepnames class * extends androidx.work.ListenableWorker

# Enums persisted by name (Room columns, DataStore strings, JSON). R8 keeps Enum.name() correct by itself; these
# rules only make sure no optimisation turns the persisted constants into something else across versions.
-keepclassmembers enum app.slidetodelete.data.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    **[] $VALUES;
    public *;
}

# @Serializable classes of this app (navigation routes, saved filters, reminder settings, map cache): keep the
# generated serializer lookups that kotlinx.serialization resolves reflectively for type-safe navigation.
-keepclassmembers @kotlinx.serialization.Serializable class app.slidetodelete.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class app.slidetodelete.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Broadcast receivers, the widget receiver and the activity are referenced from the manifest (kept by AAPT rules).

# LiteRT (TensorFlow Lite) Interpreter: InterpreterApi finds InterpreterFactoryImpl by class name, and the JNI library
# looks up the wrapper and tensor classes and their fields by name. The package is small (about 30 classes), so it is
# kept whole rather than relying on the library's @UsedByReflection annotations alone.
-keep class org.tensorflow.lite.** { *; }

# Edge-to-edge, for Play Console's release checks. Play looks for the enableEdgeToEdge() helper in the bundle, so it is
# not renamed or inlined away. The library also calls two setters deprecated in Android 15: the calls are dropped, and
# themes.xml gives Android 11 to 14 the same transparent bars.
-keep class androidx.activity.EdgeToEdge {
    public static void enable(...);
}
-assumenosideeffects class android.view.Window {
    public void setStatusBarColor(int);
    public void setNavigationBarColor(int);
}
