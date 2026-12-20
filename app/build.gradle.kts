plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
}

android {
    namespace = "app.slidetodelete"
    // Current AndroidX releases require compiling against API 37.x. targetSdk stays 36 until the
    // Android 17 behaviour changes have been tested on a device.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.madorithm.slidetodelete"
        minSdk = 30
        targetSdk = 36
        // First release. Bump versionCode by one for every upload to Play (it must only ever increase).
        versionCode = 1
        versionName = "1.0.0"
    }

    flavorDimensions += "distribution"
    productFlavors {
        // Google Play build: media + folder-picker access only, never all-files access.
        create("play") {
            dimension = "distribution"
            buildConfigField("boolean", "ALL_FILES", "false")
        }
        // Sideload build: adds MANAGE_EXTERNAL_STORAGE (Tier 3) via src/full/AndroidManifest.xml.
        create("full") {
            dimension = "distribution"
            applicationIdSuffix = ".full"
            versionNameSuffix = "-full"
            buildConfigField("boolean", "ALL_FILES", "true")
        }
    }

    buildTypes {
        release {
            // R8 full mode + resource shrinking. Keep rules: proguard-rules.pro plus the consumer rules shipped by
            // Room, Hilt, WorkManager, Media3, Glance, Navigation and kotlinx.serialization.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Unsigned on purpose: signing is configured by the developer outside the repository (see docs/play).
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // The photo-category model is memory-mapped straight from the APK, which needs it stored uncompressed.
    androidResources {
        noCompress += "tflite"
    }

    lint {
        // Versions are pinned on purpose (see gradle/libs.versions.toml) and targetSdk stays 36 until the Android 17
        // behaviour changes are tested on a device, so "newer version available" notices are not actionable here.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "OldTargetApi")
        warningsAsErrors = true
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.glance.appwidget)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.room.paging)
    implementation(libs.paging.compose)
    ksp(libs.room.compiler)

    implementation(libs.coil.compose)
    implementation(libs.coil.video)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui.compose)
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.muxer)
    implementation(libs.androidx.exifinterface)
    implementation(libs.litert)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.sqlite.bundled.jvm)
}
