package app.slidetodelete.feature.audio

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.slidetodelete.R
import app.slidetodelete.data.audio.AudioCategory
import app.slidetodelete.data.audio.AudioSort
import app.slidetodelete.data.media.AudioKind
import app.slidetodelete.data.media.MediaItem

/** What a list row or card calls an audio file: its tagged title, else the file name. */
fun MediaItem.audioTitle(): String = title?.takeIf { it.isNotBlank() } ?: displayName

@DrawableRes
fun audioKindIcon(kind: AudioKind?): Int = when (kind) {
    AudioKind.RECORDING -> R.drawable.ic_mic
    AudioKind.CHAT -> R.drawable.ic_chat
    AudioKind.PODCAST -> R.drawable.ic_headphones
    AudioKind.TONE -> R.drawable.ic_notifications
    AudioKind.MUSIC, AudioKind.OTHER, null -> R.drawable.ic_music_note
}

@DrawableRes
fun AudioCategory.icon(): Int = if (this == AudioCategory.DUPLICATES) R.drawable.ic_content_copy else audioKindIcon(kind)

@StringRes
fun AudioCategory.label(): Int = when (this) {
    AudioCategory.MUSIC -> R.string.audio_kind_music
    AudioCategory.RECORDINGS -> R.string.audio_kind_recordings
    AudioCategory.CHAT -> R.string.audio_kind_chat
    AudioCategory.PODCASTS -> R.string.audio_kind_podcasts
    AudioCategory.TONES -> R.string.audio_kind_tones
    AudioCategory.OTHER -> R.string.audio_kind_other
    AudioCategory.DUPLICATES -> R.string.audio_kind_duplicates
}

@StringRes
fun AudioSort.label(): Int = when (this) {
    AudioSort.SIZE -> R.string.audio_sort_size
    AudioSort.DATE -> R.string.audio_sort_date
    AudioSort.DURATION -> R.string.audio_sort_duration
    AudioSort.NAME -> R.string.audio_sort_name
}
