package app.slidetodelete.feature.share

import app.slidetodelete.data.prefs.CleanupTotals
import app.slidetodelete.data.stats.FreedSource
import app.slidetodelete.data.stats.SourceBreakdown
import app.slidetodelete.util.ByteFormat
import app.slidetodelete.util.FormattedSize
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * What the "Freed X GB" card shows: only aggregate totals. No file names, thumbnails, paths or anything else about
 * the user's media ever reaches the card.
 */
data class ShareCardContent(
    val bytesFreed: Long,
    /** Null when unknown or zero (compression saves space without removing items). */
    val itemsRemoved: Long?,
    /** Start of the period, epoch millis; null when the whole total cannot be dated (see [ShareCardFormat.content]). */
    val sinceMillis: Long?,
)

/** The card's text, already formatted for one locale. The unit is mapped to its string by the renderer. */
data class ShareCardText(
    val amount: FormattedSize,
    /** Item count for the plural ("1,234"), with the raw count for choosing the plural form. */
    val itemsLabel: String?,
    val itemCount: Int,
    /** Localised date ("Mar 3, 2026"), or null when the period is not shown. */
    val sinceLabel: String?,
)

object ShareCardFormat {
    /**
     * The card for the lifetime [totals], or null when nothing was freed (the share action is hidden then). The
     * period ("since ...") is only claimed when every freed byte is in the per-source log, i.e. nothing predates
     * tracking: otherwise the date would understate the period.
     */
    fun content(totals: CleanupTotals, bySource: Map<FreedSource, Long>, trackingSinceMillis: Long?): ShareCardContent? {
        if (totals.bytesFreed <= 0L) return null
        val untracked = SourceBreakdown.of(totals.bytesFreed, bySource).unattributedBytes
        return ShareCardContent(
            bytesFreed = totals.bytesFreed,
            itemsRemoved = totals.itemsRemoved.takeIf { it > 0L },
            sinceMillis = trackingSinceMillis.takeIf { untracked == 0L },
        )
    }

    /** Formats [content] for [locale]. A period that started [today] is left out: "since today" says nothing. */
    fun text(content: ShareCardContent, locale: Locale, zone: ZoneId, today: LocalDate): ShareCardText {
        val items = content.itemsRemoved?.takeIf { it > 0L }
        val since = content.sinceMillis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }?.takeIf { it.isBefore(today) }
        return ShareCardText(
            amount = ByteFormat.format(content.bytesFreed, locale),
            itemsLabel = items?.let { NumberFormat.getIntegerInstance(locale).format(it) },
            itemCount = items?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0,
            sinceLabel = since?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)),
        )
    }

    /**
     * The largest text size in [minPx]..[maxPx] at which [widthAt] (the measured width of the text at a size) fits
     * [availablePx]. Text width grows linearly with size, so one measurement gives the answer; the result is rounded
     * down to whole pixels and re-checked.
     */
    fun fitTextSize(maxPx: Float, minPx: Float, availablePx: Float, widthAt: (Float) -> Float): Float {
        val atMax = widthAt(maxPx)
        if (atMax <= availablePx) return maxPx
        var size = kotlin.math.floor(maxPx * availablePx / atMax).coerceAtLeast(minPx)
        while (size > minPx && widthAt(size) > availablePx) size -= 1f
        return size.coerceAtLeast(minPx)
    }
}

/** Names and housekeeping of rendered cards in the app's own cache subfolder. */
object ShareCardFiles {
    /** Subfolder of the cache directory; the FileProvider exposes only this folder (res/xml/share_card_paths.xml). */
    const val DIR = "share_cards"
    private const val PREFIX = "freed-"
    private const val SUFFIX = ".png"

    /** A card older than this has long been read by the app it was shared to. */
    const val MAX_AGE_MILLIS = 60L * 60 * 1000

    /** Newest cards kept regardless of age, in case a share is still being read. */
    const val KEEP_NEWEST = 2

    fun name(nowMillis: Long): String = "$PREFIX$nowMillis$SUFFIX"

    fun isCard(name: String): Boolean =
        name.startsWith(PREFIX) && name.endsWith(SUFFIX) && name.removePrefix(PREFIX).removeSuffix(SUFFIX).all(Char::isDigit)

    /**
     * Which of [files] (name to last-modified millis) to delete: only this app's card files, beyond the [KEEP_NEWEST]
     * newest and older than [MAX_AGE_MILLIS]. Anything else in the folder is left alone.
     */
    fun stale(files: List<Pair<String, Long>>, nowMillis: Long): List<String> =
        files.filter { isCard(it.first) }
            .sortedByDescending { it.second }
            .drop(KEEP_NEWEST)
            .filter { nowMillis - it.second > MAX_AGE_MILLIS }
            .map { it.first }
}
