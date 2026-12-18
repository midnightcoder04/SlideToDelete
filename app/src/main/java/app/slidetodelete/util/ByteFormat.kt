package app.slidetodelete.util

import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** Size units, SI (powers of 1000) to match what Android's own storage settings show. */
enum class SizeUnit(val bytes: Long) {
    B(1L),
    KB(1_000L),
    MB(1_000_000L),
    GB(1_000_000_000L),
    TB(1_000_000_000_000L),
}

/** A byte count split into a locale-formatted number and a unit; the UI maps [unit] to a string resource. */
data class FormattedSize(val value: String, val unit: SizeUnit)

object ByteFormat {

    /**
     * Picks the largest unit that keeps the value >= 1 and formats it with up to [maxFractionDigits]
     * decimals for values under 100 (e.g. "1.5 GB", "12.3 MB", "512 kB", "999 B").
     */
    fun format(bytes: Long, locale: Locale = Locale.getDefault(), maxFractionDigits: Int = 1): FormattedSize {
        val safe = bytes.coerceAtLeast(0L)
        val unit = SizeUnit.entries.last { safe >= it.bytes || it == SizeUnit.B }
        val scaled = safe.toDouble() / unit.bytes
        val digits = if (unit == SizeUnit.B || scaled >= 100) 0 else maxFractionDigits
        return FormattedSize(formatter(locale, digits).format(scaled), unit)
    }

    /**
     * DecimalFormat is costly to build (pattern parsing, symbol lookup) and not thread-safe; sizes are formatted for
     * every visible grid cell, so each thread keeps one per locale and digit count.
     */
    private val formatters = ThreadLocal.withInitial { HashMap<Pair<Locale, Int>, DecimalFormat>() }

    private fun formatter(locale: Locale, digits: Int): DecimalFormat = formatters.get()!!.getOrPut(locale to digits) {
        DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(locale)).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = digits
            roundingMode = RoundingMode.HALF_UP
        }
    }

    /** Fraction in 0..1 of [part] over [whole]; 0 when [whole] is not positive. */
    fun fraction(part: Long, whole: Long): Float =
        if (whole <= 0L) 0f else (part.toDouble() / whole).toFloat().coerceIn(0f, 1f)
}
