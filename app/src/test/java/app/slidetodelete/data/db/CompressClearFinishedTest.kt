package app.slidetodelete.data.db

import app.slidetodelete.data.compress.CandidateEstimator
import app.slidetodelete.data.compress.CompressionSettings
import app.slidetodelete.data.compress.OutputNaming
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * "Clear" on the Compress screen forgets finished queue records, including done ones whose original was kept. The
 * original must still not be offered again afterwards: candidates are matched against the copies in the library.
 */
class CompressClearFinishedTest {

    private val db = SchemaDb(12)

    @After fun tearDown() = db.close()

    private fun job(id: Long, mediaId: Long, state: String, original: String) = db.exec(
        "INSERT INTO compress_job (id, media_id, media_type, uri, display_name, original_size_bytes, original_modified_seconds, preset, " +
            "max_dimension, state, estimated_bytes, original_state, attempts, created_at_millis, updated_at_millis) VALUES " +
            "($id, $mediaId, 'IMAGE', 'content://m/$mediaId', 'IMG_$mediaId.jpg', 8000000, 0, 'identical', 'original', '$state', 6000000, '$original', 1, 0, 0)",
    )

    private fun copies(): Set<String> =
        db.query(app.slidetodelete.data.swipe.SqlQuery(CompressSql.COMPRESSED_COPIES, emptyList())) {
            OutputNaming.copyKey(if (isNull(0)) null else getText(0), getText(1))
        }.filterNotNull().toSet()

    private fun item(id: Long, name: String) =
        MediaItem(id, MediaType.IMAGE, "content://m/$id", name, 8_000_000, null, 0, 0, null, null, "DCIM/Camera/", "image/jpeg", 4000, 3000, null)

    @Test fun keptOriginalsAreNotOfferedAgainAfterClearing() {
        db.media(1, size = 8_000_000, name = "IMG_1.jpg") // compressed, original kept
        db.media(2, size = 6_000_000, name = "IMG_1_compressed.jpg") // its copy
        db.media(3, size = 8_000_000, name = "IMG_3.jpg") // never compressed
        db.media(4, size = 8_000_000, name = "IMG_4.jpg") // waiting for the trash request
        db.media(5, size = 6_000_000, name = "IMG_4_compressed.jpg")
        job(1, mediaId = 1, state = "DONE", original = "KEPT")
        job(2, mediaId = 3, state = "SKIPPED", original = "UNTOUCHED")
        job(3, mediaId = 4, state = "DONE", original = "AWAITING_TRASH")

        db.exec(CompressSql.CLEAR_FINISHED)

        // The kept record is gone (as before); the one still waiting for the trash stays.
        assertEquals(listOf(3L), db.longs("SELECT id FROM compress_job"))
        // Yet the kept original is recognised through its copy, and so is the waiting one.
        val items = listOf(item(1, "IMG_1.jpg"), item(3, "IMG_3.jpg"), item(4, "IMG_4.jpg"))
        val ranked = CandidateEstimator.rank(items, CompressionSettings(), hevc = true, copied = copies())
        assertEquals(listOf(3L), ranked.map { it.item.id })
    }

    @Test fun theCopyQueryMatchesTheSuffixLiterally() {
        db.media(1, name = "IMG_1_compressed.jpg")
        db.media(2, name = "IMG_2xcompressed.jpg") // "_" is not a wildcard here
        db.media(3, name = "IMG_3_compressed (1).jpg") // MediaStore renamed it after a clash
        db.media(4, name = "notes.jpg")
        assertEquals(
            setOf(OutputNaming.originalKey("DCIM/Camera/", "IMG_1.jpg"), OutputNaming.originalKey("DCIM/Camera/", "IMG_3.jpg")),
            copies(),
        )
    }
}
