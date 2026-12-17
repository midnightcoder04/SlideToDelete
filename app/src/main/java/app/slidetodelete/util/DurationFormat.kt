package app.slidetodelete.util

import java.util.Locale

/** Video durations as "0:07", "12:34" or "1:02:03". */
object DurationFormat {
    fun format(millis: Long): String {
        val totalSeconds = (millis.coerceAtLeast(0L) + 500) / 1000
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.ROOT, "%d:%02d", m, s)
        }
    }
}
