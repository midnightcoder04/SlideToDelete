package app.slidetodelete.data.smart

/** One member of a duplicate group, with what the keeper rules look at. */
data class KeeperCandidate(
    val id: Long,
    val relativePath: String?,
    val displayName: String,
    val dateAddedSeconds: Long,
    val effectiveDateMillis: Long,
)

/** One member of a similar group, with what "best" looks at. */
data class QualityCandidate(val id: Long, val sharpness: Double?, val pixels: Long)

object KeeperRules {
    /** At least this share of the best sharpness counts as equally sharp. */
    private const val SAME_SHARPNESS = 0.9
    private val NUMBERED_CAMERA = Regex("""\d{3}[A-Za-z_]+""")

    /**
     * The copy of an exact-duplicate group to keep: prefer one in a camera folder, then the oldest (first added),
     * then the shortest path, then the lowest id so the choice is stable.
     */
    fun chooseKeeper(members: Collection<KeeperCandidate>): Long {
        require(members.isNotEmpty()) { "empty group" }
        return members.minWith(
            compareBy<KeeperCandidate> { if (isCameraFolder(it.relativePath)) 0 else 1 }
                .thenBy { it.dateAddedSeconds }
                .thenBy { it.effectiveDateMillis }
                .thenBy { (it.relativePath.orEmpty() + it.displayName).length }
                .thenBy { it.id },
        ).id
    }

    /**
     * Camera output folders: `DCIM/Camera/` and OEM variants such as `DCIM/100ANDRO/` or `DCIM/100MEDIA/`.
     * Matched case-insensitively on the first two path segments.
     */
    fun isCameraFolder(relativePath: String?): Boolean {
        val segments = relativePath?.trim('/')?.split('/') ?: return false
        if (segments.size < 2 || !segments[0].equals("DCIM", ignoreCase = true)) return false
        val folder = segments[1]
        return folder.equals("Camera", ignoreCase = true) || NUMBERED_CAMERA.matches(folder)
    }

    /**
     * The sharpest member of a similar group. Scores this close say nothing, while a smaller copy of the same photo (sent by
     * a messenger, say) really has less detail: among nearly equally sharp ones the one with the most pixels wins, then the
     * sharper one, then the lowest id. Unknown sharpness ranks last.
     */
    fun chooseBest(members: Collection<QualityCandidate>): Long {
        require(members.isNotEmpty()) { "empty group" }
        val sharpest = members.maxOf { it.sharpness ?: Double.NEGATIVE_INFINITY }
        return members.minWith(
            compareByDescending<QualityCandidate> { sharpest.isInfinite() || (it.sharpness ?: Double.NEGATIVE_INFINITY) >= sharpest * SAME_SHARPNESS }
                .thenByDescending { it.pixels }
                .thenByDescending { it.sharpness ?: Double.NEGATIVE_INFINITY }
                .thenBy { it.id },
        ).id
    }
}
