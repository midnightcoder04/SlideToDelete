import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
}

// Release signing is read from keystore.properties in the project root (gitignored, like the keystore itself).
// Without that file, release builds are left unsigned.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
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
        // Bump versionCode by one for every upload to Play (it must only ever increase).
        versionCode = 10
        versionName = "2.5.0"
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

    signingConfigs {
        if (keystoreProperties.containsKey("storeFile")) {
            create("upload") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Installs beside the Play version instead of clashing with it; its name comes from src/debug/res.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // R8 full mode + resource shrinking. Keep rules: proguard-rules.pro plus the consumer rules shipped by
            // Room, Hilt, WorkManager, Media3, Glance, Navigation and kotlinx.serialization.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("upload")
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

/**
 * Copies the privacy policy (single source of truth: docs/play/privacy-policy.md) into a generated assets directory,
 * so the in-app Privacy policy screen shows exactly the published text without a second copy in git.
 */
abstract class CopyPrivacyPolicy : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val policy: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        policy.get().asFile.copyTo(out.resolve("privacy-policy.md"), overwrite = true)
    }
}

androidComponents {
    onVariants { variant ->
        val copyPolicy = tasks.register<CopyPrivacyPolicy>("copy${variant.name.replaceFirstChar { it.uppercase() }}PrivacyPolicy") {
            policy.set(rootProject.layout.projectDirectory.file("docs/play/privacy-policy.md"))
        }
        // AGP places the output under build/generated/assets/<task>/<variant> and adds it to the variant's assets.
        variant.sources.assets?.addGeneratedSourceDirectory(copyPolicy, CopyPrivacyPolicy::outputDir)
    }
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
