package app.slidetodelete.data.delete

import app.slidetodelete.data.files.APP_TRASH_DIR_NAME
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * Removes empty folder trees (Tier 3, after the user selected and confirmed them). Removing an empty folder loses
 * no data, so it does not go through the trash. Re-checks right before acting: if the tree now contains any
 * file, symlink or unreadable entry nothing is removed; directories are removed deepest first with a plain
 * directory delete, which the filesystem refuses for non-empty directories, so a file that appears mid-way is
 * never deleted.
 */
class EmptyFolderRemover(
    private val allowedRoots: () -> List<File>,
    private val protectedRoots: () -> List<File>,
) {
    /** Returns true when [dir] and everything under it were removed. */
    fun remove(dir: File): Boolean {
        val path = dir.toPath()
        if (Files.isSymbolicLink(path) || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return false
        val real = try {
            path.toRealPath()
        } catch (_: IOException) {
            return false
        }
        val roots = allowedRoots().mapNotNull { runCatching { it.toPath().toRealPath() }.getOrNull() }
        if (roots.none { real.isWithin(it) && !it.isWithin(real) }) return false
        val protected = protectedRoots().mapNotNull { runCatching { it.toPath().toRealPath() }.getOrNull() }
        // Neither inside a protected folder nor containing one (removing "Android" must not reach Android/data).
        if (protected.any { real.isWithin(it) || it.isWithin(real) }) return false
        if (real.hasSegment(APP_TRASH_DIR_NAME)) return false

        val dirs = ArrayList<Path>()
        var clean = true
        try {
            Files.walkFileTree(
                path,
                object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                        val resolved = runCatching { dir.toRealPath() }.getOrNull()
                        if (resolved == null || resolved.hasSegment(APP_TRASH_DIR_NAME) || protected.any { resolved.isWithin(it) }) {
                            clean = false
                            return FileVisitResult.TERMINATE
                        }
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        clean = false
                        return FileVisitResult.TERMINATE
                    }

                    override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                        clean = false
                        return FileVisitResult.TERMINATE
                    }

                    override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                        if (exc != null) {
                            clean = false
                            return FileVisitResult.TERMINATE
                        }
                        dirs.add(dir)
                        return FileVisitResult.CONTINUE
                    }
                },
            )
        } catch (_: IOException) {
            return false
        }
        if (!clean) return false
        // Post-order already lists children before parents.
        for (d in dirs) {
            try {
                Files.delete(d)
            } catch (_: IOException) {
                return false
            }
        }
        return true
    }
}
