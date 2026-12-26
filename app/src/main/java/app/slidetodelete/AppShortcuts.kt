package app.slidetodelete

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat

/** The menu shown when the app icon is held: continue swiping, Review and Trash. */
object AppShortcuts {

    /** Published on every start, so the labels follow the phone's language. */
    fun publish(context: Context) {
        val shortcuts = listOf(
            shortcut(context, MainActivity.OPEN_CONTINUE, R.string.shortcut_continue, R.drawable.ic_swipe, rank = 0),
            shortcut(context, MainActivity.OPEN_REVIEW, R.string.review_title, R.drawable.ic_check, rank = 1),
            shortcut(context, MainActivity.OPEN_TRASH, R.string.feature_trash_title, R.drawable.ic_delete, rank = 2),
        )
        // The system refuses while the phone is locked after a restart; the next start tries again.
        runCatching { ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts) }
    }

    private fun shortcut(context: Context, open: String, @StringRes label: Int, @DrawableRes icon: Int, rank: Int): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(context, open)
            .setShortLabel(context.getString(label))
            .setIcon(IconCompat.createWithAdaptiveBitmap(iconBitmap(context, icon)))
            .setIntent(MainActivity.openIntent(context, open).setAction(Intent.ACTION_VIEW))
            .setRank(rank)
            .build()

    /** The app's icon in white on its launcher blue, in the size and safe zone of an adaptive icon. */
    private fun iconBitmap(context: Context, @DrawableRes icon: Int): Bitmap {
        val density = context.resources.displayMetrics.density
        val size = (ADAPTIVE_DP * density).toInt()
        val inset = ((ADAPTIVE_DP - GLYPH_DP) / 2 * density).toInt()
        return createBitmap(size, size).also { bitmap ->
            val canvas = Canvas(bitmap)
            canvas.drawColor(ContextCompat.getColor(context, R.color.ic_launcher_background))
            ContextCompat.getDrawable(context, icon)?.mutate()?.apply {
                setTint(Color.WHITE)
                setBounds(inset, inset, size - inset, size - inset)
                draw(canvas)
            }
        }
    }

    private const val ADAPTIVE_DP = 108f
    private const val GLYPH_DP = 40f
}
