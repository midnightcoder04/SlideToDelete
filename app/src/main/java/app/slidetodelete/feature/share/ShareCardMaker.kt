package app.slidetodelete.feature.share

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import app.slidetodelete.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Renders the "Freed X GB" card and hands it to other apps: a PNG in the app's own cache subfolder
 * ([ShareCardFiles.DIR]), exposed read-only through the app's FileProvider for the one share. Nothing leaves the
 * device unless the user picks a target in the system share sheet.
 */
@Singleton
class ShareCardMaker @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val clock: Clock,
) {
    suspend fun render(content: ShareCardContent, palette: ShareCardPalette): Bitmap = withContext(Dispatchers.Default) {
        val locale = context.resources.configuration.locales[0]
        ShareCardRenderer.draw(context, ShareCardFormat.text(content, locale, clock.zone, LocalDate.now(clock)), palette)
    }

    /** A chooser for the rendered card, or null when it could not be written (cache full, I/O error). */
    suspend fun shareIntent(content: ShareCardContent, palette: ShareCardPalette): Intent? {
        val bitmap = render(content, palette)
        val file = withContext(Dispatchers.IO) {
            try {
                val dir = File(context.cacheDir, ShareCardFiles.DIR).apply { mkdirs() }
                removeStale(dir)
                File(dir, ShareCardFiles.name(clock.millis())).also { out ->
                    out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            } catch (_: IOException) {
                null
            } finally {
                bitmap.recycle()
            }
        } ?: return null
        val uri = FileProvider.getUriForFile(context, authority(context), file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(MIME)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // ClipData carries the read grant through the chooser to the app the user picks (and shows a preview).
        send.clipData = ClipData.newRawUri(null, uri)
        return Intent.createChooser(send, context.getString(R.string.share_card_chooser))
    }

    /** Deletes this app's own old card files in its cache subfolder (see [ShareCardFiles.stale]); nothing else. */
    private fun removeStale(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        val stale = ShareCardFiles.stale(files.map { it.name to it.lastModified() }, clock.millis()).toSet()
        files.filter { it.name in stale }.forEach { it.delete() }
    }

    companion object {
        const val MIME = "image/png"

        /** Matches the provider in AndroidManifest.xml (`${applicationId}.sharecards`). */
        fun authority(context: Context): String = "${context.packageName}.sharecards"
    }
}

/** Starts each share chooser [intents] emits (from a view model's one-shot channel). */
@Composable
fun ShareIntentEffect(intents: Flow<Intent>) {
    val context = LocalContext.current
    LaunchedEffect(intents) {
        intents.collect { intent ->
            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                // No app can receive an image: nothing to do (the chooser itself always exists on real devices).
            }
        }
    }
}
