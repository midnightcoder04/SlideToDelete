package app.slidetodelete.feature.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.annotation.ColorInt
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import app.slidetodelete.R
import app.slidetodelete.ui.theme.appColors
import app.slidetodelete.ui.theme.brandContainer
import app.slidetodelete.ui.theme.brandPrimary
import app.slidetodelete.util.SizeUnit

/** Colours of the card: the fixed brand palette, light or dark like the app (never the dynamic palette). */
data class ShareCardPalette(
    @param:ColorInt val background: Int,
    @param:ColorInt val content: Int,
    @param:ColorInt val accent: Int,
)

/**
 * The brand's indigo primary-container family in the current light or dark theme. Fixed rather than dynamic, so a
 * shared image is never grey on a phone with a monochrome system palette.
 */
@Composable
@ReadOnlyComposable
fun shareCardPalette(): ShareCardPalette {
    val dark = MaterialTheme.appColors.isDark
    val (background, content) = brandContainer(dark)
    return ShareCardPalette(background = background.toArgb(), content = content.toArgb(), accent = brandPrimary(dark).toArgb())
}

/**
 * Draws the card with the platform canvas, entirely on the device. A fixed 1080 x 1080 layout (an image, so pixel
 * sizes rather than sp): the figure shrinks to fit its line, every other text gets at most two lines with an
 * ellipsis, so the longest plausible number ("999.9 GB", "1,234 TB") and long translations never overflow. The figure
 * is set very large so the card stays readable as a chat thumbnail.
 */
object ShareCardRenderer {
    const val SIZE = 1080
    private const val MARGIN = 96f
    private const val LOGO_RADIUS = 56f

    /** The launcher icon's background colour, so the mark looks like the app icon on any palette. */
    private const val BRAND = 0xFF3B5BDB.toInt()

    fun draw(context: Context, text: ShareCardText, palette: ShareCardPalette): Bitmap {
        val res = context.resources
        val bitmap = createBitmap(SIZE, SIZE)
        val canvas = Canvas(bitmap)
        canvas.drawColor(palette.background)
        val width = SIZE - 2 * MARGIN
        val muted = ColorUtils.setAlphaComponent(palette.content, 0xC0)

        drawRing(canvas, palette)

        // App mark and name.
        val cx = MARGIN + LOGO_RADIUS
        val cy = MARGIN + LOGO_RADIUS
        canvas.drawCircle(cx, cy, LOGO_RADIUS, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BRAND })
        ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground)?.let { mark ->
            // The artwork sits in the middle 66 of the 108-unit adaptive canvas; scale so that zone fills the circle.
            val half = (LOGO_RADIUS * 108f / 66f).toInt()
            mark.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
            mark.draw(canvas)
        }
        val namePaint = paint(48f, palette.content, bold = true)
        val nameX = MARGIN + 2 * LOGO_RADIUS + 28f
        val name = TextUtils.ellipsize(res.getString(R.string.app_name), namePaint, SIZE - MARGIN - nameX - 200f, TextUtils.TruncateAt.END)
        canvas.drawText(name, 0, name.length, nameX, cy - (namePaint.descent() + namePaint.ascent()) / 2f, namePaint)

        // Headline block, top-aligned under the mark.
        var y = 360f
        y += block(canvas, res.getString(R.string.share_card_label), paint(52f, muted, bold = false), width, y, maxLines = 2) + 8f

        val amount = res.getString(unitRes(text.amount.unit), text.amount.value)
        val amountPaint = paint(230f, palette.content, bold = true)
        amountPaint.textSize = ShareCardFormat.fitTextSize(230f, 80f, width) { size ->
            amountPaint.textSize = size
            amountPaint.measureText(amount)
        }
        val fm = amountPaint.fontMetrics
        canvas.drawText(amount, MARGIN, y - fm.ascent, amountPaint)
        y += (fm.descent - fm.ascent) + 24f

        val detail = paint(46f, palette.content, bold = false)
        if (text.itemsLabel != null) {
            y += block(canvas, res.getQuantityString(R.plurals.share_card_items, text.itemCount, text.itemsLabel), detail, width, y, maxLines = 1) + 8f
        }
        if (text.sinceLabel != null) {
            block(canvas, res.getString(R.string.share_card_since, text.sinceLabel), paint(42f, muted, bold = false), width, y, maxLines = 1)
        }

        // Footer, bottom-aligned.
        val footer = layout(res.getString(R.string.share_card_footer), paint(36f, muted, bold = false), width, maxLines = 2)
        canvas.withTranslation(MARGIN, SIZE - MARGIN - footer.height) { footer.draw(this) }
        return bitmap
    }

    /** A storage-ring motif (track plus a sweep with a round cap) bleeding off the top-right corner. */
    private fun drawRing(canvas: Canvas, palette: ShareCardPalette) {
        val stroke = 56f
        val r = 220f
        val oval = RectF(SIZE - 60f - r, 40f - r, SIZE - 60f + r, 40f + r)
        val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            color = ColorUtils.setAlphaComponent(palette.content, 0x1F)
        }
        canvas.drawOval(oval, track)
        val sweep = Paint(track).apply {
            color = palette.accent
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawArc(oval, 90f, 110f, false, sweep)
    }

    /** Draws [text] at ([MARGIN], [top]) wrapped to [width]; returns its height. */
    private fun block(canvas: Canvas, text: String, paint: TextPaint, width: Float, top: Float, maxLines: Int): Float {
        val l = layout(text, paint, width, maxLines)
        canvas.withTranslation(MARGIN, top) { l.draw(this) }
        return l.height.toFloat()
    }

    private fun layout(text: String, paint: TextPaint, width: Float, maxLines: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()

    private fun paint(size: Float, color: Int, bold: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = Typeface.create(Typeface.DEFAULT, if (bold) 700 else 400, false)
    }

    private fun unitRes(unit: SizeUnit): Int = when (unit) {
        SizeUnit.B -> R.string.size_b
        SizeUnit.KB -> R.string.size_kb
        SizeUnit.MB -> R.string.size_mb
        SizeUnit.GB -> R.string.size_gb
        SizeUnit.TB -> R.string.size_tb
    }
}
