package app.slidetodelete.data.media

import app.slidetodelete.data.smart.ChatMediaClassifier

/** MediaStore's audio flags for one file. [isRecording] is only reported on Android 12+ (null below). */
data class AudioFlags(
    val isMusic: Boolean = false,
    val isRecording: Boolean? = null,
    val isPodcast: Boolean = false,
    val isAudiobook: Boolean = false,
    val isRingtone: Boolean = false,
    val isNotification: Boolean = false,
    val isAlarm: Boolean = false,
)

/**
 * Sorts an audio file into an [AudioKind] from MediaStore's flags and its folder. Pure, so the rules are unit-tested.
 *
 * Order matters: the folder of a chat app wins over every flag (MediaStore marks voice notes as music on some
 * devices), then system tones, then recordings (flag or recorder folder), then podcasts and audiobooks, then music.
 */
object AudioClassifier {

    /** Folders voice recorders and call recorders write to, matched case-insensitively anywhere in the path. */
    private val RECORDER_SEGMENTS = listOf(
        "recordings/", "recording/", "voice recorder/", "voicerecorder/", "sounds/", "call/", "callrecord", "call recordings/",
        "recorder/", "soundrecorder/", "voice memos/", "audiorecorder/",
    )

    /** Chat audio folders the chat-media rules do not cover (they focus on photos and videos). */
    private val CHAT_AUDIO_PREFIXES = listOf(
        "music/telegram/", "telegram/telegram audio/", "telegram/telegram voice/", "music/whatsapp/", "music/signal/",
        "music/viber/",
    )

    private val TONE_FOLDERS = listOf("ringtones/", "notifications/", "alarms/")

    fun classify(flags: AudioFlags, relativePath: String?, mimeType: String?): AudioKind {
        val path = relativePath?.trimStart('/')?.lowercase()?.let { if (it.endsWith('/')) it else "$it/" }.orEmpty()
        if (isChat(relativePath, mimeType, path)) return AudioKind.CHAT
        if (flags.isRingtone || flags.isNotification || flags.isAlarm || TONE_FOLDERS.any { path.startsWith(it) }) return AudioKind.TONE
        if (flags.isRecording == true || RECORDER_SEGMENTS.any { it in path }) return AudioKind.RECORDING
        if (flags.isPodcast || flags.isAudiobook || path.startsWith("podcasts/") || path.startsWith("audiobooks/")) return AudioKind.PODCAST
        if (flags.isMusic || path.startsWith("music/")) return AudioKind.MUSIC
        return AudioKind.OTHER
    }

    private fun isChat(relativePath: String?, mimeType: String?, lowerPath: String): Boolean =
        ChatMediaClassifier.classify(relativePath, mimeType, isVideo = false) != null ||
            CHAT_AUDIO_PREFIXES.any { lowerPath.startsWith(it) }
}
