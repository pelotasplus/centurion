package pl.pelotasplus.centurion.audio

/**
 * For a device that takes blocks of sound with the time to play each. [pump] keeps it supplied for the next [AHEAD]
 * frames, so a change is heard that much later at most, and a pause of the caller that long is not heard at all.
 *
 * [now]: the device's clock, in frames at [MUSIC_RATE]; it may stand still. [play]: a block and the frame it starts at;
 * the array is used again. All calls come from one thread.
 */
class MusicSchedule(private val now: () -> Long, private val play: (block: ShortArray, at: Long) -> Unit) : MusicOutput {
    private val mixer = TrackMixer()
    private val block = ShortArray(BLOCK)

    /** The end of what the device has. */
    private var until = 0L
    private var closed = false

    override fun start(song: MusicSource) = mixer.start(song)
    override fun stop() = mixer.stop()
    override fun setPaused(on: Boolean) { mixer.paused = on }
    override fun setGain(gain: Float) { mixer.gain = gain }
    override fun close() { closed = true }

    /** To be called more often than every [AHEAD] frames. */
    fun pump() {
        if (closed) return
        val now = now()
        while (!mixer.idle && until < now + AHEAD) {
            // First, or late: a little ahead, or the start of the block is already over when it arrives.
            if (until <= now) until = now + LEAD
            mixer.render(block)
            play(block, until)
            until += BLOCK
        }
    }

    companion object {
        /** 20 ms. */
        const val BLOCK = MUSIC_RATE / 50

        /** 200 ms. */
        const val AHEAD = MUSIC_RATE / 5

        /** 10 ms. */
        const val LEAD = MUSIC_RATE / 100
    }
}
