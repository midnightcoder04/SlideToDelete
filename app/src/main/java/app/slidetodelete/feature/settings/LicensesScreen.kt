package app.slidetodelete.feature.settings

import androidx.annotation.RawRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.Spacing

/** A licence and the bundled libraries released under it. Names follow the libraries' own POMs. */
private enum class License(val title: String, @param:RawRes val text: Int) {
    APACHE_2("Apache License 2.0", R.raw.apache_2_0),
    BSD_3("BSD 3-Clause License", R.raw.bsd_3_clause),
    MIT("MIT License", R.raw.mit),
}

/** [detail]: source and checksum, for bundled data files such as the photo-category model. */
private data class Library(val name: String, val owner: String, val license: License, val detail: String? = null)

/** Every library in the release runtime classpath (checked against `dependencies --configuration playReleaseRuntimeClasspath`). */
private val LIBRARIES = listOf(
    Library("AndroidX (Activity, Annotation, AppCompat resources, Collection, Compose, Core, Core SplashScreen, DataStore, " +
        "ExifInterface, Fragment, Glance, Hilt, Lifecycle, Navigation, Paging, Room, SavedState, SQLite, Startup, " +
        "Tracing, WorkManager and their dependencies)", "The Android Open Source Project", License.APACHE_2),
    Library("AndroidX Media3 (ExoPlayer, Transformer, Effect, Muxer, UI Compose)", "The Android Open Source Project", License.APACHE_2),
    Library("Dagger and Hilt", "The Dagger Authors", License.APACHE_2),
    Library("Coil", "Coil Contributors", License.APACHE_2),
    Library("Kotlin standard library, kotlinx.coroutines, kotlinx.serialization", "JetBrains s.r.o. and Kotlin contributors", License.APACHE_2),
    Library("Compose Multiplatform runtime artifacts, JetBrains annotations", "JetBrains s.r.o.", License.APACHE_2),
    Library("Guava, Error Prone annotations, J2ObjC annotations", "Google LLC", License.APACHE_2),
    Library("Accompanist Drawable Painter", "Google LLC", License.APACHE_2),
    Library("Okio", "Square, Inc.", License.APACHE_2),
    Library("JSpecify annotations", "The JSpecify Authors", License.APACHE_2),
    Library("javax.inject / Jakarta Inject", "The JSR-330 Expert Group", License.APACHE_2),
    Library("JSR 305 annotations", "FindBugs", License.APACHE_2),
    Library("Protocol Buffers (repackaged inside Glance)", "Google Inc.", License.BSD_3),
    Library("Checker Framework qualifiers", "The Checker Framework developers", License.MIT),
    Library("LiteRT (formerly TensorFlow Lite) runtime 1.4.2", "Google LLC and The TensorFlow Authors", License.APACHE_2),
    Library(
        "EfficientNet-Lite0 image classifier (int8), used to sort photos into categories on the phone",
        "Google LLC",
        License.APACHE_2,
        detail = "Trained on ImageNet-1k. Source: https://huggingface.co/litert-community/MediaPipe-ImageClassifier-EfficientNet-Lite0 " +
            "(file efficientnet_lite0_int8.tflite, SHA-256 bc2ffe19c1118de0c0c2a9088992da5589722656e0fba81421385300a4a34b16)",
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesRoute(onBack: () -> Unit) {
    val resources = LocalResources.current
    var open by rememberSaveable { mutableStateOf<License?>(null) }
    Scaffold(
        contentWindowInsets = AppInsets.content,
        topBar = { AppTopBar(stringResource(R.string.settings_licenses), onBack = onBack) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = listPadding(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            item(key = "intro") {
                Text(
                    stringResource(R.string.licenses_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = Spacing.s),
                )
            }
            item(key = "libraries") {
                AppCard(contentPadding = PaddingValues(vertical = Spacing.s)) {
                    LIBRARIES.forEach { lib ->
                        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s)) {
                            Text(lib.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "${lib.owner} · ${lib.license.title}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            lib.detail?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            item(key = "texts-header") { SectionHeader(stringResource(R.string.licenses_texts)) }
            items(License.entries, key = { it.name }) { license ->
                AppCard(
                    Modifier.animateItem().animateContentSize(),
                    onClick = { open = if (open == license) null else license },
                    contentPadding = PaddingValues(Spacing.l),
                ) {
                    Text(
                        stringResource(if (open == license) R.string.licenses_hide else R.string.licenses_show, license.title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (open == license) {
                        val text = remember(license) {
                            resources.openRawResource(license.text).bufferedReader().use { it.readText() }
                        }
                        Text(
                            text,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(top = Spacing.m),
                        )
                    }
                }
            }
        }
    }
}
