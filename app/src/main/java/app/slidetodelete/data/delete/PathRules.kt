package app.slidetodelete.data.delete

import java.nio.file.Path
import java.util.Locale

/**
 * True when [this] is [root] or lies below it, compared case-insensitively: Android's shared storage ignores
 * case, so `android/DATA` must count as `Android/data`. Both paths should already be absolute and normalised.
 */
internal fun Path.isWithin(root: Path): Boolean {
    val a = toString().lowercase(Locale.ROOT).trimEnd('/')
    val b = root.toString().lowercase(Locale.ROOT).trimEnd('/')
    return a == b || a.startsWith("$b/")
}

/** True when any segment of [this] is named [name], ignoring case. */
internal fun Path.hasSegment(name: String): Boolean = any { it.toString().equals(name, ignoreCase = true) }
