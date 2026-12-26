package app.slidetodelete.feature.swipe

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import app.slidetodelete.R
import app.slidetodelete.data.swipe.SwipeDecision
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Short sounds for the swipe screen, off unless turned on in Settings. Interface sounds: they never take audio focus, so
 * music keeps playing, and stay silent while the phone is silent or on vibrate. The files are synthesised for this app.
 */
class SwipeSounds @Inject constructor(@ApplicationContext private val context: Context) {
    enum class Sound(val file: Int) { DELETE(R.raw.swipe_delete), KEEP(R.raw.swipe_keep), FINISH(R.raw.swipe_finish) }

    private var pool: SoundPool? = null
    private var ids: Map<Sound, Int> = emptyMap()

    /** Loads the sounds, or lets go of them. */
    fun setEnabled(enabled: Boolean) {
        if (!enabled) {
            release()
        } else if (pool == null) {
            val created = SoundPool.Builder()
                .setMaxStreams(2)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .build()
            ids = Sound.entries.associateWith { created.load(context, it.file, 1) }
            pool = created
        }
    }

    /** Does nothing while disabled, still loading, or while the phone is not in normal ring mode. */
    fun play(sound: Sound) {
        val pool = pool ?: return
        val id = ids[sound] ?: return
        if (context.getSystemService(AudioManager::class.java)?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        pool.play(id, 1f, 1f, 1, 0, 1f)
    }

    fun release() {
        pool?.release()
        pool = null
        ids = emptyMap()
    }

    companion object {
        /** Skipping makes no sound: nothing was decided. */
        fun forDecision(decision: SwipeDecision): Sound? = when (decision) {
            SwipeDecision.DELETE -> Sound.DELETE
            SwipeDecision.KEEP, SwipeDecision.FAVORITE, SwipeDecision.MOVE, SwipeDecision.SHRINK -> Sound.KEEP
            SwipeDecision.LATER -> null
        }
    }
}
