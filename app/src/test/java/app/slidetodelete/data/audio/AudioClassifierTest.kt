package app.slidetodelete.data.audio

import app.slidetodelete.data.media.AudioClassifier
import app.slidetodelete.data.media.AudioFlags
import app.slidetodelete.data.media.AudioKind
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioClassifierTest {

    private fun kind(path: String?, flags: AudioFlags = AudioFlags(), mime: String? = "audio/mpeg") = AudioClassifier.classify(flags, path, mime)

    @Test fun chatFoldersWinOverEveryFlag() {
        // Scoped-storage WhatsApp voice notes, flagged as music by some devices.
        assertEquals(AudioKind.CHAT, kind("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/202451/", AudioFlags(isMusic = true)))
        assertEquals(AudioKind.CHAT, kind("WhatsApp/Media/WhatsApp Audio/"))
        assertEquals(AudioKind.CHAT, kind("Music/Telegram/"))
        assertEquals(AudioKind.CHAT, kind("Telegram/Telegram Audio/", AudioFlags(isRecording = true)))
    }

    @Test fun systemTonesByFlagOrFolder() {
        assertEquals(AudioKind.TONE, kind("Ringtones/", AudioFlags(isRingtone = true)))
        assertEquals(AudioKind.TONE, kind("Media/", AudioFlags(isAlarm = true)))
        assertEquals(AudioKind.TONE, kind("Notifications/"))
    }

    @Test fun recordingsByFlagOnAndroid12OrRecorderFolder() {
        assertEquals(AudioKind.RECORDING, kind("Music/", AudioFlags(isMusic = true, isRecording = true)))
        assertEquals(AudioKind.RECORDING, kind("Recordings/Voice Recorder/", AudioFlags(isRecording = null)))
        assertEquals(AudioKind.RECORDING, kind("Recordings/Call/"))
        assertEquals(AudioKind.RECORDING, kind("Music/SoundRecorder/"))
    }

    @Test fun podcastsAudiobooksMusicAndOther() {
        assertEquals(AudioKind.PODCAST, kind("Podcasts/"))
        assertEquals(AudioKind.PODCAST, kind("Download/", AudioFlags(isAudiobook = true)))
        assertEquals(AudioKind.MUSIC, kind("Download/", AudioFlags(isMusic = true)))
        assertEquals(AudioKind.MUSIC, kind("Music/Album/"))
        assertEquals(AudioKind.OTHER, kind("Download/"))
        assertEquals(AudioKind.OTHER, kind(null))
    }
}
