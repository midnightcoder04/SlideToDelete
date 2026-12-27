package app.slidetodelete.data.smart

import app.slidetodelete.data.analysis.ImageSignals
import app.slidetodelete.data.analysis.Synthetic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimilarityClustererTest {

    private val clusterer = SimilarityClusterer()

    private fun hashOf(argb: IntArray, w: Int = 200, h: Int = 150) = ImageSignals.analyze(argb, w, h).dhash!!

    @Test fun burstOfNearIdenticalShotsClusters() {
        val base = Synthetic.waves()
        val photos = (0 until 4).map { i ->
            PhotoSignature(10L + i, hashOf(Synthetic.noisy(base, 200, 150, 8, seed = i)), timeMillis = 1_000_000L + i * 400)
        }
        assertEquals(listOf(listOf(10L, 11L, 12L, 13L)), clusterer.cluster(photos))
    }

    @Test fun visuallyDifferentPhotosTakenTogetherDoNotCluster() {
        val photos = Synthetic.distinct().mapIndexed { i, img -> PhotoSignature(i.toLong(), hashOf(img), timeMillis = 5_000L + i * 1000) }
        assertTrue(clusterer.cluster(photos).isEmpty())
    }

    @Test fun samePictureFarApartInTimeDoesNotCluster() {
        val h = hashOf(Synthetic.waves())
        val photos = listOf(PhotoSignature(1, h, 0), PhotoSignature(2, h, 24 * 3_600_000L))
        assertTrue(clusterer.cluster(photos).isEmpty())
    }

    @Test fun looserDistanceOnlyInsideTheBurstWindow() {
        val a = 0L
        val b = (1L shl 8) - 1 // 8 bits apart
        assertEquals(listOf(listOf(1L, 2L)), clusterer.cluster(listOf(PhotoSignature(1, a, 0), PhotoSignature(2, b, 5_000))))
        // Same distance a minute apart is outside the stricter similar-shot limit.
        assertTrue(clusterer.cluster(listOf(PhotoSignature(1, a, 0), PhotoSignature(2, b, 60_000))).isEmpty())
        // A small distance a minute apart still clusters.
        val c = 0b111L
        assertEquals(listOf(listOf(1L, 2L)), clusterer.cluster(listOf(PhotoSignature(1, a, 0), PhotoSignature(2, c, 60_000))))
    }

    @Test fun driftCannotChainUnrelatedShots() {
        // Each step is 6 bits from the previous one, but the ends end up 18 bits apart.
        val h0 = 0L
        val h1 = (1L shl 6) - 1
        val h2 = (1L shl 12) - 1
        val h3 = (1L shl 18) - 1
        val photos = listOf(h0, h1, h2, h3).mapIndexed { i, h -> PhotoSignature(i.toLong(), h, i * 2_000L) }
        val groups = clusterer.cluster(photos)
        groups.forEach { group ->
            val hashes = group.map { id -> photos.first { it.id == id }.dhash }
            for (x in hashes) for (y in hashes) assertTrue(ImageSignals.hamming(x, y) <= 12)
        }
        assertFalse(groups.any { 0L in it && 3L in it })
    }

    @Test fun interleavedSubjectsFormSeparateGroups() {
        val a = hashOf(Synthetic.waves())
        val b = hashOf(Synthetic.checkerboard(25))
        val photos = listOf(
            PhotoSignature(1, a, 0), PhotoSignature(2, b, 1000), PhotoSignature(3, a, 2000), PhotoSignature(4, b, 3000),
        )
        assertEquals(listOf(listOf(1L, 3L), listOf(2L, 4L)), clusterer.cluster(photos))
    }
}

class KeeperRulesTest {

    private fun c(id: Long, path: String?, added: Long = 100, name: String = "IMG_$id.jpg") =
        KeeperCandidate(id, path, name, added, added * 1000)

    @Test fun cameraFolderWinsOverOlderCopies() {
        val keeper = KeeperRules.chooseKeeper(
            listOf(c(1, "Download/", added = 10), c(2, "DCIM/Camera/", added = 50), c(3, "Pictures/WhatsApp/", added = 5)),
        )
        assertEquals(2L, keeper)
    }

    @Test fun thenOldestThenShortestPathThenLowestId() {
        assertEquals(3L, KeeperRules.chooseKeeper(listOf(c(1, "Download/", 20), c(3, "Pictures/Saved/", 10))))
        assertEquals(
            5L,
            KeeperRules.chooseKeeper(listOf(c(4, "Pictures/Some/Deep/Folder/", 10), c(5, "Pictures/", 10))),
        )
        assertEquals(6L, KeeperRules.chooseKeeper(listOf(c(7, "Pictures/", 10), c(6, "Pictures/", 10))))
    }

    @Test fun cameraFolderVariants() {
        assertTrue(KeeperRules.isCameraFolder("DCIM/Camera/"))
        assertTrue(KeeperRules.isCameraFolder("dcim/camera/"))
        assertTrue(KeeperRules.isCameraFolder("DCIM/100ANDRO/"))
        assertTrue(KeeperRules.isCameraFolder("DCIM/100MEDIA"))
        assertFalse(KeeperRules.isCameraFolder("DCIM/Screenshots/"))
        assertFalse(KeeperRules.isCameraFolder("Pictures/Camera/"))
        assertFalse(KeeperRules.isCameraFolder(null))
    }

    @Test fun bestIsSharpestThenLargest() {
        assertEquals(
            2L,
            KeeperRules.chooseBest(listOf(QualityCandidate(1, 50.0, 100), QualityCandidate(2, 80.0, 10), QualityCandidate(3, null, 1000))),
        )
        assertEquals(3L, KeeperRules.chooseBest(listOf(QualityCandidate(1, 50.0, 100), QualityCandidate(3, 50.0, 200))))
        // Nearly equal scores: the larger original, not the smaller copy that scores a little higher.
        assertEquals(5L, KeeperRules.chooseBest(listOf(QualityCandidate(4, 1150.0, 100), QualityCandidate(5, 1126.0, 200))))
        assertEquals(1L, KeeperRules.chooseBest(listOf(QualityCandidate(4, null, 1), QualityCandidate(1, null, 1))))
    }
}

class ChatMediaClassifierTest {

    private fun of(path: String?, mime: String? = "image/jpeg", video: Boolean = false) = ChatMediaClassifier.classify(path, mime, video)

    @Test fun whatsAppLegacyAndScopedLocations() {
        assertEquals(ChatMedia(ChatApp.WHATSAPP, ChatMediaType.IMAGE, ChatDirection.RECEIVED), of("WhatsApp/Media/WhatsApp Images/"))
        assertEquals(ChatMedia(ChatApp.WHATSAPP, ChatMediaType.IMAGE, ChatDirection.SENT), of("WhatsApp/Media/WhatsApp Images/Sent/"))
        assertEquals(
            ChatMedia(ChatApp.WHATSAPP, ChatMediaType.VIDEO, ChatDirection.SENT),
            of("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/Sent/", "video/mp4", video = true),
        )
        // WhatsApp stores GIFs as MP4 in "Animated Gifs".
        assertEquals(
            ChatMediaType.GIF,
            of("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Animated Gifs/", "video/mp4", video = true)?.type,
        )
    }

    @Test fun whatsAppBusinessIsNotPlainWhatsApp() {
        assertEquals(ChatApp.WHATSAPP_BUSINESS, of("Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Images/")?.app)
        assertEquals(ChatApp.WHATSAPP_BUSINESS, of("WhatsApp Business/Media/WhatsApp Business Images/Sent/")?.app)
        assertEquals(ChatDirection.SENT, of("WhatsApp Business/Media/WhatsApp Business Images/Sent/")?.direction)
    }

    @Test fun otherApps() {
        assertEquals(ChatMedia(ChatApp.TELEGRAM, ChatMediaType.IMAGE, ChatDirection.UNKNOWN), of("Pictures/Telegram/"))
        assertEquals(ChatApp.TELEGRAM, of("Telegram/Telegram Images/")?.app)
        assertEquals(ChatApp.TELEGRAM, of("Android/media/org.telegram.messenger/Telegram/Telegram Video/", "video/mp4", true)?.app)
        assertEquals(ChatMediaType.GIF, of("Telegram/Telegram Images/", "image/gif")?.type)
        assertEquals(ChatApp.SIGNAL, of("Pictures/Signal/")?.app)
        assertEquals(ChatApp.VIBER, of("Pictures/Viber/")?.app)
        assertEquals(ChatApp.MESSENGER, of("Pictures/Messenger/")?.app)
        assertEquals(ChatApp.WECHAT, of("Pictures/WeiXin/")?.app)
        assertEquals(ChatApp.SNAPCHAT, of("Android/media/com.snapchat.android/Snapchat/")?.app)
    }

    @Test fun ordinaryFoldersAreNotChatMedia() {
        assertNull(of("DCIM/Camera/"))
        assertNull(of("Pictures/Screenshots/"))
        assertNull(of("Download/"))
        assertNull(of("Android/media/com.example.other/Images/"))
        assertNull(of("Pictures/TelegramFan/")) // prefix must match a whole folder
        assertNull(of(null))
    }
}
