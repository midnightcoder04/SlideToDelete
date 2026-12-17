package app.slidetodelete.data.smart

/** Messaging apps whose media folders are recognised. Persisted by name only in smart-set keys. */
enum class ChatApp(val packages: List<String>, val folderPrefixes: List<String>) {
    // Business before WhatsApp: "WhatsApp Business/" must not match the plain WhatsApp prefix.
    WHATSAPP_BUSINESS(listOf("com.whatsapp.w4b"), listOf("WhatsApp Business/")),
    WHATSAPP(listOf("com.whatsapp"), listOf("WhatsApp/")),
    TELEGRAM(
        listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.messenger.beta", "org.telegram.plus"),
        listOf("Telegram/", "Pictures/Telegram/", "Movies/Telegram/", "Download/Telegram/"),
    ),
    SIGNAL(listOf("org.thoughtcrime.securesms"), listOf("Signal/", "Pictures/Signal/", "Movies/Signal/")),
    VIBER(listOf("com.viber.voip"), listOf("Viber/", "Pictures/Viber/", "Movies/Viber/")),
    MESSENGER(listOf("com.facebook.orca"), listOf("Pictures/Messenger/", "Movies/Messenger/")),
    WECHAT(listOf("com.tencent.mm"), listOf("Pictures/WeiXin/", "Pictures/WeChat/", "tencent/MicroMsg/WeiXin/")),
    LINE(listOf("jp.naver.line.android"), listOf("Pictures/LINE/", "Pictures/LINE MOVIE/", "Movies/LINE/")),
    DISCORD(listOf("com.discord"), listOf("Pictures/Discord/", "Movies/Discord/")),
    SNAPCHAT(listOf("com.snapchat.android"), listOf("Snapchat/", "Pictures/Snapchat/", "Movies/Snapchat/")),
    INSTAGRAM(listOf("com.instagram.android"), listOf("Pictures/Instagram/", "Movies/Instagram/")),
}

enum class ChatMediaType { IMAGE, VIDEO, GIF }

/** SENT/RECEIVED only where the app's folder layout says so (WhatsApp's `Sent/` sub-folders); otherwise UNKNOWN. */
enum class ChatDirection { SENT, RECEIVED, UNKNOWN }

data class ChatMedia(val app: ChatApp, val type: ChatMediaType, val direction: ChatDirection)

/**
 * Recognises chat-app media from its MediaStore relative path, both the legacy top-level folders
 * (`WhatsApp/Media/...`) and the scoped-storage locations under `Android/media/<package>/`. Pure, so the folder
 * rules are unit-tested.
 */
object ChatMediaClassifier {
    private const val ANDROID_MEDIA = "android/media/"

    fun classify(relativePath: String?, mimeType: String?, isVideo: Boolean): ChatMedia? {
        val path = relativePath?.trimStart('/')?.let { if (it.endsWith('/')) it else "$it/" } ?: return null
        var rest = path
        var app: ChatApp? = null
        if (path.lowercase().startsWith(ANDROID_MEDIA)) {
            val afterMedia = path.substring(ANDROID_MEDIA.length)
            val pkg = afterMedia.substringBefore('/')
            app = ChatApp.entries.firstOrNull { a -> a.packages.any { it.equals(pkg, ignoreCase = true) } } ?: return null
            rest = afterMedia.substringAfter('/', "")
        }
        val byFolder = ChatApp.entries.firstOrNull { a -> a.folderPrefixes.any { rest.startsWith(it, ignoreCase = true) } }
        val resolved = app ?: byFolder ?: return null
        val lower = rest.lowercase()
        val type = when {
            mimeType.equals("image/gif", ignoreCase = true) || "animated gifs/" in lower -> ChatMediaType.GIF
            isVideo -> ChatMediaType.VIDEO
            else -> ChatMediaType.IMAGE
        }
        val direction = when (resolved) {
            ChatApp.WHATSAPP, ChatApp.WHATSAPP_BUSINESS ->
                if (lower.contains("/sent/")) ChatDirection.SENT else if (lower.contains("/media/")) ChatDirection.RECEIVED else ChatDirection.UNKNOWN
            else -> ChatDirection.UNKNOWN
        }
        return ChatMedia(resolved, type, direction)
    }
}
