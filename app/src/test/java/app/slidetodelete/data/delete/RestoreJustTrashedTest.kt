package app.slidetodelete.data.delete

import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.FileTrashEntity
import app.slidetodelete.data.db.StagedFileEntity
import app.slidetodelete.data.db.TrashRecordState
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.stats.FreedSource
import org.junit.Assert.assertEquals
import org.junit.Test

class RestoreJustTrashedTest {
    private fun trashed(id: Long) = TrashedItem(id, MediaType.IMAGE, "content://$id", "$id.jpg", 10L, null)

    private fun record(id: Long, name: String, at: Long, source: FreedSource = FreedSource.FILES, parent: String = "/d") =
        FileTrashEntity(id, FileBackend.LOCAL, TrashRecordState.TRASHED, null, parent, name, "/t/$id", 5L, at, source)

    private val staged = StagedFileEntity("/d/a.pdf", FileBackend.LOCAL, null, "/d", "a.pdf", 5L, 1L, 2L, "smart:downloads")

    @Test fun onlyThisCommitsMediaIsPicked() =
        assertEquals(listOf(2L, 3L), RestoreJustTrashed.media(listOf(trashed(1), trashed(2), trashed(3)), setOf(2L, 3L, 9L)).map { it.id })

    @Test fun onlyThisCommitsFilesArePicked() {
        val records = listOf(
            record(1, "a.pdf", at = 100),
            record(2, "a.pdf", at = 50), // an earlier copy with the same name
            record(3, "b.pdf", at = 100),
            record(4, "a.pdf", at = 100, source = FreedSource.MOVED),
            record(5, "a.pdf", at = 100, parent = "/other"),
        )
        assertEquals(listOf(1L), RestoreJustTrashed.files(records, listOf(staged), sinceMillis = 100).map { it.id })
    }
}
