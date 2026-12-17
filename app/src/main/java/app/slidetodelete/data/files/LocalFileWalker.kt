package app.slidetodelete.data.files

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * Read-only directory walks over java.io/java.nio paths (Tier 3). Symbolic links are never followed: links
 * are reported to neither callback and their targets are never visited, so a walk cannot leave its root.
 */
object LocalFileWalker {

    /**
     * Calls [onFile] for every regular file under [root], skipping directories for which [skipDir] is true.
     * Stops after [maxFiles] files. Unreadable directories are skipped silently.
     */
    fun walk(root: File, skipDir: (Path) -> Boolean, maxFiles: Int, onFile: (Path, BasicFileAttributes) -> Unit) {
        val start = root.toPath()
        if (!Files.isDirectory(start, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
        var count = 0
        Files.walkFileTree(
            start,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult =
                    if (dir != start && (attrs.isSymbolicLink || skipDir(dir))) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (!attrs.isRegularFile) return FileVisitResult.CONTINUE
                    onFile(file, attrs)
                    return if (++count >= maxFiles) FileVisitResult.TERMINATE else FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
            },
        )
    }

    /**
     * The top-most empty directories under [root] (not [root] itself): directories that contain no files at any
     * depth. A folder holding only empty folders is reported once, as the outer folder. Anything [skipDir]
     * matches, any symlink and any unreadable directory counts as content, so its parents are never reported.
     * [isProtected] directories (standard folders such as Download or DCIM) are never reported and count as
     * content, so their parents are never reported either.
     */
    fun emptyFolders(root: File, skipDir: (Path) -> Boolean, isProtected: (Path) -> Boolean): List<File> {
        val start = root.toPath()
        if (!Files.isDirectory(start, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return emptyList()
        val hasContent = ArrayDeque<Boolean>()
        val empty = ArrayList<Path>()
        fun markParent() {
            if (hasContent.isNotEmpty()) {
                hasContent.removeLast()
                hasContent.addLast(true)
            }
        }
        Files.walkFileTree(
            start,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (dir != start && (attrs.isSymbolicLink || skipDir(dir))) {
                        markParent()
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    hasContent.addLast(false)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    // Any non-directory entry (file, symlink, special file) is content.
                    markParent()
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                    markParent()
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    val content = hasContent.removeLast() || exc != null
                    if (content || isProtected(dir)) {
                        markParent()
                    } else if (dir != start) {
                        empty.add(dir)
                    }
                    return FileVisitResult.CONTINUE
                }
            },
        )
        val emptySet = empty.toHashSet()
        return empty.filter { it.parent !in emptySet }.map { it.toFile() }.sortedBy { it.path.lowercase() }
    }
}
