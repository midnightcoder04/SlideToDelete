package app.slidetodelete.data.delete

/** How long until the system purges a trashed item. */
sealed interface TrashExpiry {
    /** Expires within the next 24 hours (or is already overdue for purging). */
    data object Today : TrashExpiry

    /** Whole days left, rounded up so "expires in 1 day" never means "in a few minutes". */
    data class InDays(val days: Int) : TrashExpiry

    /** MediaStore did not report an expiry. */
    data object Unknown : TrashExpiry

    companion object {
        private const val DAY_MILLIS = 86_400_000L

        /** [expiresSeconds] is MediaStore's DATE_EXPIRES (epoch seconds); null or non-positive means unknown. */
        fun of(expiresSeconds: Long?, nowMillis: Long): TrashExpiry {
            if (expiresSeconds == null || expiresSeconds <= 0L) return Unknown
            val left = expiresSeconds * 1000 - nowMillis
            if (left <= DAY_MILLIS) return Today
            val days = (left + DAY_MILLIS - 1) / DAY_MILLIS
            return InDays(days.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        }
    }
}
