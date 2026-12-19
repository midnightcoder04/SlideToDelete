package app.slidetodelete.data.delete

import app.slidetodelete.data.analysis.ContentHasher
import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.FileTrashEntity
import app.slidetodelete.data.db.TrashRecordState
import app.slidetodelete.data.files.RestoreNaming
import app.slidetodelete.data.stats.FreedSource
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.SecureRandom

/** Where app-trash records are kept (Room in the app, a map in tests). */
interface TrashRecordStore {
    suspend fun insert(record: FileTrashEntity): Long
    suspend fun update(record: FileTrashEntity)
    suspend fun delete(id: Long)
    suspend fun get(id: Long): FileTrashEntity?
    suspend fun all(): List<FileTrashEntity>
}

/** Why a file was left where it was. */
enum class TrashFailure {
    /** Not a regular file, a symlink, outside the allowed roots, or inside the app trash / app data. */
    NOT_ALLOWED,

    /** Gone, or its size or modification time no longer match what the user selected. */
    CHANGED,

    /** The move could not be completed safely; the original is untouched. */
    MOVE_FAILED,

    /** The trashed copy is missing (deleted outside the app). */
    MISSING,
}

sealed interface TrashOutcome {
    data class Done(val record: FileTrashEntity) : TrashOutcome
    data class Failed(val reason: TrashFailure) : TrashOutcome
}

sealed interface RestoreOutcome {
    /** [location] is where the file now is; [renamed] when the original name was taken. */
    data class Restored(val location: String, val renamed: Boolean) : RestoreOutcome
    data class Failed(val reason: TrashFailure) : RestoreOutcome
}

/** Low-level file operations, replaceable in tests to simulate failures at each step. */
interface LocalFileOps {
    fun atomicMove(source: Path, target: Path)
    fun copy(source: Path, target: Path)
    fun delete(path: Path)

    /** Creates [target] as a hard link to [source]; fails atomically if [target] exists. */
    fun link(target: Path, source: Path) {
        Files.createLink(target, source)
    }

    object Default : LocalFileOps {
        override fun atomicMove(source: Path, target: Path) {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
        }

        override fun copy(source: Path, target: Path) {
            Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES)
        }

        override fun delete(path: Path) {
            Files.delete(path)
        }
    }
}

/**
 * App-managed trash for non-media files reached by path (Tier 3). A file is "deleted" by moving it into a hidden
 * trash directory on the same volume ([trashDirFor]), which is a rename; where a rename is impossible it is
 * copied, verified (size and SHA-256) and only then is the original deleted.
 *
 * Invariant: at every step either the original or a complete trashed copy exists, never neither. A record is
 * written as PENDING before anything moves; [reconcile] settles records left PENDING by a crash, always in
 * favour of the original when it still exists.
 *
 * Safety rules enforced here, not by callers: only regular files (never symlinks, never directories), only
 * under [allowedRoots] after resolving links, never inside a trash directory or under [protectedRoots]
 * (the app's own data). Files inside the trash are only ever touched by [restore] and [purge].
 */
class LocalFileTrash(
    private val store: TrashRecordStore,
    private val allowedRoots: () -> List<File>,
    private val protectedRoots: () -> List<File>,
    private val trashDirFor: (File) -> File?,
    private val clock: () -> Long,
    private val ops: LocalFileOps = LocalFileOps.Default,
) {
    private val random = SecureRandom()

    /** Moves [file] into the trash if it still has [expectedSize] and [expectedModifiedMillis] (when given). */
    suspend fun moveToTrash(
        file: File,
        expectedSize: Long? = null,
        expectedModifiedMillis: Long? = null,
        countedAs: FreedSource = FreedSource.FILES,
    ): TrashOutcome {
        val source = file.toPath()
        if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) return TrashOutcome.Failed(TrashFailure.CHANGED)
        if (!isAllowed(source)) return TrashOutcome.Failed(TrashFailure.NOT_ALLOWED)
        val size = try {
            Files.size(source)
        } catch (_: IOException) {
            return TrashOutcome.Failed(TrashFailure.CHANGED)
        }
        if (expectedSize != null && size != expectedSize) return TrashOutcome.Failed(TrashFailure.CHANGED)
        if (expectedModifiedMillis != null && modifiedMillis(file) != expectedModifiedMillis) return TrashOutcome.Failed(TrashFailure.CHANGED)

        val trashDir = trashDirFor(file)?.takeIf { it.name.equals(TRASH_DIR_NAME, ignoreCase = true) } ?: return TrashOutcome.Failed(TrashFailure.NOT_ALLOWED)
        try {
            ensureTrashDir(trashDir)
        } catch (_: IOException) {
            return TrashOutcome.Failed(TrashFailure.MOVE_FAILED)
        }
        val target = uniqueTrashPath(trashDir.toPath())
        val now = clock()
        val pending = FileTrashEntity(
            backend = FileBackend.LOCAL,
            state = TrashRecordState.PENDING,
            treeUri = null,
            originalParent = file.absoluteFile.parent ?: return TrashOutcome.Failed(TrashFailure.NOT_ALLOWED),
            originalName = file.name,
            trashedLocation = target.toString(),
            sizeBytes = size,
            trashedAtMillis = now,
            source = countedAs,
        )
        val id = store.insert(pending)
        val moved = transfer(source, target, intoUserFolder = false)
        return if (moved) {
            val record = pending.copy(id = id, state = TrashRecordState.TRASHED)
            store.update(record)
            TrashOutcome.Done(record)
        } else {
            store.delete(id)
            TrashOutcome.Failed(TrashFailure.MOVE_FAILED)
        }
    }

    /** Moves a trashed file back. An existing file at the original location is never overwritten. */
    suspend fun restore(record: FileTrashEntity): RestoreOutcome {
        if (record.backend != FileBackend.LOCAL || record.state != TrashRecordState.TRASHED) {
            return RestoreOutcome.Failed(TrashFailure.NOT_ALLOWED)
        }
        val trashed = File(record.trashedLocation).toPath()
        if (!isInsideTrash(trashed) || !Files.isRegularFile(trashed, LinkOption.NOFOLLOW_LINKS)) {
            return RestoreOutcome.Failed(TrashFailure.MISSING)
        }
        val parent = File(record.originalParent)
        // Check where the folder would be (re)created before creating anything.
        val existingAncestor = generateSequence(parent.absoluteFile) { it.parentFile }.firstOrNull { it.exists() }
        if (existingAncestor == null || !isUnderAllowedRoot(parent.toPath(), existingAncestor.toPath())) {
            return RestoreOutcome.Failed(TrashFailure.NOT_ALLOWED)
        }
        try {
            Files.createDirectories(parent.toPath())
        } catch (_: IOException) {
            return RestoreOutcome.Failed(TrashFailure.MOVE_FAILED)
        }
        val name = RestoreNaming.available(record.originalName) { Files.exists(parent.toPath().resolve(it), LinkOption.NOFOLLOW_LINKS) }
        val target = parent.toPath().resolve(name)
        return if (transfer(trashed, target, intoUserFolder = true)) {
            store.delete(record.id)
            RestoreOutcome.Restored(target.toString(), renamed = name != record.originalName)
        } else {
            RestoreOutcome.Failed(TrashFailure.MOVE_FAILED)
        }
    }

    /** Deletes the trashed file for good, then its record. A missing file just drops the record. */
    suspend fun purge(record: FileTrashEntity): Boolean {
        if (record.backend != FileBackend.LOCAL) return false
        val trashed = File(record.trashedLocation).toPath()
        if (!isInsideTrash(trashed)) return false
        return try {
            if (Files.exists(trashed, LinkOption.NOFOLLOW_LINKS)) ops.delete(trashed)
            store.delete(record.id)
            true
        } catch (_: IOException) {
            false
        }
    }

    /** Deletes [file] without the trash ("Skip trash"). Same checks as [moveToTrash]. */
    fun deletePermanently(file: File, expectedSize: Long? = null, expectedModifiedMillis: Long? = null): TrashFailure? {
        val path = file.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return TrashFailure.CHANGED
        if (!isAllowed(path)) return TrashFailure.NOT_ALLOWED
        val size = try {
            Files.size(path)
        } catch (_: IOException) {
            return TrashFailure.CHANGED
        }
        if (expectedSize != null && size != expectedSize) return TrashFailure.CHANGED
        if (expectedModifiedMillis != null && modifiedMillis(file) != expectedModifiedMillis) return TrashFailure.CHANGED
        return try {
            ops.delete(path)
            null
        } catch (_: IOException) {
            TrashFailure.MOVE_FAILED
        }
    }

    /**
     * Settles records a crash left PENDING, only those started before [startedBefore] (moves of the current
     * process are never touched). A complete trashed copy (right size) is always kept, as TRASHED, even if a file
     * of the same name exists again: that file may be new, and a duplicate in the trash loses nothing. An
     * incomplete copy is removed only when the original is still there with its recorded size.
     */
    suspend fun reconcile(startedBefore: Long = Long.MAX_VALUE) {
        for (record in store.all()) {
            if (record.backend != FileBackend.LOCAL || record.state != TrashRecordState.PENDING) continue
            if (record.trashedAtMillis >= startedBefore) continue
            val original = File(record.originalParent, record.originalName).toPath()
            val trashed = File(record.trashedLocation).toPath()
            val trashedComplete = sizeOrNull(trashed) == record.sizeBytes && isInsideTrash(trashed)
            val originalIntact = sizeOrNull(original) == record.sizeBytes
            try {
                when {
                    trashedComplete -> store.update(record.copy(state = TrashRecordState.TRASHED))
                    originalIntact -> {
                        if (isInsideTrash(trashed)) Files.deleteIfExists(trashed)
                        leftoverParts(trashed).forEach { Files.deleteIfExists(it) }
                        store.delete(record.id)
                    }
                    // A partial copy and no intact original: keep everything for a later look, delete nothing.
                    Files.exists(trashed, LinkOption.NOFOLLOW_LINKS) -> Unit
                    else -> store.delete(record.id)
                }
            } catch (_: IOException) {
                // Retried next time; nothing complete was deleted.
            }
        }
    }

    // --- Internals ---------------------------------------------------------------------------------

    /**
     * Moves [source] to [target], which must not exist. Returns false with [source] intact and nothing of ours
     * left at [target] if any step fails; never ends with neither copy.
     *
     * Into the trash ([intoUserFolder] false, [target] a fresh random name): atomic rename, else copy to a
     * unique `.part` file, verify size and SHA-256, rename into place, then delete [source].
     * Into a user folder (restore): rename would silently replace a file created at the last moment, so a hard
     * link (which fails if the name is taken) is tried first, else an exclusive-create copy straight to [target].
     */
    private fun transfer(source: Path, target: Path, intoUserFolder: Boolean): Boolean {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return false
        if (!intoUserFolder) {
            try {
                ops.atomicMove(source, target)
                return true
            } catch (_: AtomicMoveNotSupportedException) {
                // Different volumes or no rename support: copy and verify below.
            } catch (_: IOException) {
                return !Files.exists(source, LinkOption.NOFOLLOW_LINKS) && Files.exists(target, LinkOption.NOFOLLOW_LINKS)
            }
        } else {
            try {
                ops.link(target, source)
                return deleteSourceKeepingOne(source, target)
            } catch (_: FileAlreadyExistsException) {
                return false
            } catch (_: IOException) {
                // Filesystem without hard links (typical for Android shared storage): copy below.
            } catch (_: UnsupportedOperationException) {
                // Same.
            }
        }
        val staging = if (intoUserFolder) target else uniquePart(target)
        try {
            // Files.copy without REPLACE_EXISTING creates exclusively: it fails rather than overwrite.
            ops.copy(source, staging)
        } catch (_: FileAlreadyExistsException) {
            return false // Someone else's file took the name: not ours to remove.
        } catch (_: IOException) {
            // The name was free and creation is exclusive, so anything left there is our partial copy.
            runCatching { Files.deleteIfExists(staging) }
            return false
        }
        try {
            if (Files.size(staging) != Files.size(source) || hash(staging) != hash(source)) {
                Files.deleteIfExists(staging)
                return false
            }
            if (staging != target) Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: IOException) {
            runCatching { Files.deleteIfExists(staging) }
            return false
        }
        return deleteSourceKeepingOne(source, target)
    }

    /**
     * Deletes [source] now that a verified [target] exists. If that fails while [source] is still there, the
     * extra [target] is removed instead; if [source] is gone anyway, [target] is the copy and stays.
     */
    private fun deleteSourceKeepingOne(source: Path, target: Path): Boolean = try {
        ops.delete(source)
        true
    } catch (_: IOException) {
        if (Files.exists(source, LinkOption.NOFOLLOW_LINKS)) {
            runCatching { Files.deleteIfExists(target) }
            false
        } else {
            true
        }
    }

    private fun sizeOrNull(path: Path): Long? = try {
        if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) Files.size(path) else null
    } catch (_: IOException) {
        null
    }

    private fun modifiedMillis(file: File): Long? = try {
        Files.getLastModifiedTime(file.toPath(), LinkOption.NOFOLLOW_LINKS).toMillis()
    } catch (_: IOException) {
        null
    }

    private fun hash(path: Path): String = Files.newInputStream(path).use { ContentHasher.fullHash(it) }

    /** A fresh `<target>.<random>.part` name next to [target] (only used inside the trash). */
    private fun uniquePart(target: Path): Path {
        while (true) {
            val candidate = target.resolveSibling("${target.fileName}.${java.lang.Long.toHexString(random.nextLong())}.part")
            if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) return candidate
        }
    }

    /** `.part` files a crash may have left for [trashed], inside the trash only. */
    private fun leftoverParts(trashed: Path): List<Path> {
        val dir = trashed.parent ?: return emptyList()
        if (!isInsideTrash(dir)) return emptyList()
        val prefix = trashed.fileName.toString() + "."
        return dir.toFile().listFiles().orEmpty()
            .filter { it.name.startsWith(prefix) && it.name.endsWith(".part") }
            .map { it.toPath() }
    }

    private fun uniqueTrashPath(dir: Path): Path {
        while (true) {
            val candidate = dir.resolve("${clock()}-${java.lang.Long.toHexString(random.nextLong())}")
            if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) return candidate
        }
    }

    private fun ensureTrashDir(dir: File) {
        Files.createDirectories(dir.toPath())
        // Keeps media scanners out even on systems that index dot-folders.
        val noMedia = dir.toPath().resolve(".nomedia")
        if (!Files.exists(noMedia, LinkOption.NOFOLLOW_LINKS)) {
            try {
                Files.createFile(noMedia)
            } catch (_: FileAlreadyExistsException) {
                // Created concurrently.
            }
        }
    }

    private fun isAllowed(path: Path): Boolean {
        if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return false
        if (isInsideTrash(path)) return false
        return isUnderAllowedRoot(path)
    }

    /**
     * True when [path], with every link resolved, lies under an allowed root and under no protected root. For a
     * path that does not exist yet pass its nearest [existing] ancestor, whose resolved form is checked instead
     * (the rest of the path is plain names, created by us).
     */
    private fun isUnderAllowedRoot(path: Path, existing: Path = path): Boolean {
        val resolvedAncestor = realOrNull(existing) ?: return false
        val real = resolvedAncestor.resolve(existing.toAbsolutePath().normalize().relativize(path.toAbsolutePath().normalize()))
        val allowed = allowedRoots().mapNotNull { realOrNull(it.toPath()) }
        if (allowed.none { real.isWithin(it) && !it.isWithin(real) }) return false
        val protected = protectedRoots().mapNotNull { realOrNull(it.toPath()) }
        return protected.none { real.isWithin(it) }
    }

    /** By name (any case) on the path as given and, where it exists, with links resolved. */
    private fun isInsideTrash(path: Path): Boolean {
        if (path.toAbsolutePath().normalize().hasSegment(TRASH_DIR_NAME)) return true
        val existing = generateSequence(path.toAbsolutePath().normalize()) { it.parent }.firstOrNull { Files.exists(it) }
        return existing?.let(::realOrNull)?.hasSegment(TRASH_DIR_NAME) == true
    }

    private fun realOrNull(path: Path): Path? = try {
        path.toRealPath()
    } catch (_: IOException) {
        null
    }

    companion object {
        const val TRASH_DIR_NAME = app.slidetodelete.data.files.APP_TRASH_DIR_NAME
    }
}
