package pl.pelotasplus.centurion.audio

import kotlin.math.roundToInt

/**
 * Plays one song at a time, at [MUSIC_RATE]. Not thread-safe: all calls come from one thread, the output's.
 *
 * Every change of [gain], [paused] and song fades over [FADE] frames. A change during a fade goes on from the
 * level reached. A new song waits until the old one is silent, then starts from its beginning at the full level;
 * the two never overlap. Another [start] or [stop] during that fade does not lengthen it, and only the last
 * one counts: the song that was waiting is never heard.
 *
 * There is no fade where nothing is heard: a song that has not begun, is silent or has ended gives way at once,
 * and a song started while paused begins at the full level on resume.
 */
class TrackMixer {
    private var current: MusicSource? = null

    /** A frame of [current] was played. */
    private var begun = false

    /** [current] fades out to give way to [next], or to silence. */
    private var cutting = false
    private var next: MusicSource? = null

    /** The level of the next frame. It goes from [fadeFrom] to [target] in the [fadeLeft] frames to come. */
    private var level = 1f
    private var fadeFrom = 1f
    private var target = 1f
    private var fadeLeft = 0

    /** The song fades out, then stands still. */
    var paused = false
        set(value) {
            field = value
            retarget()
        }

    /** 0..1, other values are clipped. At 0 the song runs on unheard. */
    var gain = 1f
        set(value) {
            field = if (value > 0f) minOf(value, 1f) else 0f // NaN is 0
            retarget()
        }

    /**
     * Nothing sounds and nothing moves until the next call of another function: [render] need not be called.
     * A song at gain 0 is not idle, as it runs on.
     */
    val idle: Boolean get() = current == null || paused && silent

    private val silent get() = level == 0f && fadeLeft == 0

    fun start(song: MusicSource) = change(song)

    fun stop() = change(null)

    /** Writes the next [count] frames to [out], and silence behind them. */
    fun render(out: ShortArray, count: Int = out.size) {
        for (i in 0 until count) out[i] = frame()
        out.fill(0, count, out.size)
    }

    private fun change(song: MusicSource?) {
        if (current == null || !begun || level == 0f) return begin(song)
        cutting = true
        next = song
        retarget()
    }

    private fun begin(song: MusicSource?) {
        current = song?.takeUnless { it.ended }
        next = null
        cutting = false
        begun = false
        retarget()
    }

    private fun retarget() {
        val wanted = if (paused || cutting) 0f else gain
        if (current == null || !begun) {
            level = wanted
            fadeLeft = 0
        } else if (wanted != target) {
            fadeFrom = level
            fadeLeft = if (level == wanted) 0 else FADE
        }
        target = wanted
    }

    private fun frame(): Short {
        val song = current ?: return 0
        if (paused && silent) return 0
        val sample = (song.next() * level).roundToInt().toShort()
        begun = true
        if (fadeLeft > 0) {
            fadeLeft--
            level = target + (fadeFrom - target) * fadeLeft / FADE
        }
        if (song.ended || cutting && fadeLeft == 0) begin(next)
        return sample
    }

    companion object {
        /** 5 ms. */
        const val FADE = 240
    }
}
