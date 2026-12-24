package pl.pelotasplus.centurion.audio

/**
 * The sound device of a platform. It starts silent, not paused, with gain 1. Pause and gain hold for the songs
 * to come, also while none plays. Calls return at once and never throw.
 */
interface MusicOutput {
    /** Replaces the song that plays. */
    fun start(song: MusicSource)
    fun stop()

    /** The song stands still. */
    fun setPaused(on: Boolean)

    /** 0..1. At 0 the song runs on. */
    fun setGain(gain: Float)
    fun close()
}

/**
 * Plays the songs the game asks for on [output], which it owns; null: silence, as after [close]. [songs] gives
 * each by its number, from the beginning. Not thread-safe: all calls come from the game's thread. It only listens
 * to the game and never changes it.
 */
class MusicPlayer(private val songs: (Int) -> MusicSource?, private var output: MusicOutput?) : MusicSink {
    /** This platform can play music. */
    val canPlay = output != null
    private var gain = 1f

    var paused = false
        set(value) {
            if (field == value) return
            field = value
            output?.setPaused(value)
        }

    var muted = false
        set(value) {
            field = value
            updateGain()
        }

    /** 0..100, other values are clipped. */
    var volume = 100
        set(value) {
            field = value.coerceIn(0, 100)
            updateGain()
        }

    /** A song that does not exist is silence. */
    override fun play(song: Int) {
        val output = output ?: return
        songs(song)?.let(output::start) ?: output.stop()
    }

    override fun stop() {
        output?.stop()
    }

    /** For a new game: silence, not paused and not muted. The volume stays. */
    fun reset() {
        stop()
        paused = false
        muted = false
    }

    fun close() {
        output?.close()
        output = null
    }

    private fun updateGain() {
        val part = volume / 100f
        val wanted = if (muted) 0f else part * part
        if (wanted == gain) return
        gain = wanted
        output?.setGain(wanted)
    }

    companion object {
        fun silent() = MusicPlayer({ null }, null)
    }
}
