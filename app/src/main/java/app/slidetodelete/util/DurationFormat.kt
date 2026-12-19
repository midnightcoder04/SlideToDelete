package app.slidetodelete.util

/** Video durations as "0:07", "12:34" or "1:02:03". */
object DurationFormat {
    fun format(millis: Long): String {
        val totalSeconds = (millis.coerceAtLeast(0L) + 500) / 1000
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        // Built by hand: String.format parses its pattern on every call, and this runs for every visible video cell.
        return buildString(8) {
            if (h > 0) {
                append(h).append(':')
                if (m < 10) append('0')
            }
            append(m).append(':')
            if (s < 10) append('0')
            append(s)
        }
    }

    /** Trim positions with tenths of a second: "0:07.3", "12:34.0". */
    fun formatPrecise(millis: Long): String {
        val tenths = (millis.coerceAtLeast(0L) + 50) / 100
        val totalSeconds = tenths / 10
        val whole = format(totalSeconds * 1000)
        return "$whole.${tenths % 10}"
    }
}
