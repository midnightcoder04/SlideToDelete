package app.slidetodelete.data.delete

import app.slidetodelete.data.db.FileTrashEntity
import app.slidetodelete.data.db.StagedFileEntity
import app.slidetodelete.data.stats.FreedSource

/** Picks what one Review commit put into the trash, for "Restore these" right after it. Never anything older. */
object RestoreJustTrashed {

    fun media(trash: List<TrashedItem>, removedIds: Set<Long>): List<TrashedItem> = trash.filter { it.id in removedIds }

    /** App-trash records of [committed] files, trashed at or after [sinceMillis] (when the commit started). */
    fun files(records: List<FileTrashEntity>, committed: List<StagedFileEntity>, sinceMillis: Long): List<FileTrashEntity> {
        val wanted = committed.mapTo(HashSet()) { Triple(it.parentLocation, it.displayName, it.sizeBytes) }
        return records.filter {
            it.source == FreedSource.FILES && it.trashedAtMillis >= sinceMillis &&
                Triple(it.originalParent, it.originalName, it.sizeBytes) in wanted
        }
    }
}
