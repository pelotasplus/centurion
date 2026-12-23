package pl.pelotasplus.centurion.audio

/**
 * The sound device of a platform. It starts silent, not paused, with gain 1. Pause and gain hold for the songs
 * to come, also while none plays. Calls return at once and never throw.
 */
interface MusicOutput {
    /** Replaces the song that plays. */
    fun start(track: TrackInfo)
    fun stop()

    /** The song stands still. */
    fun setPaused(on: Boolean)

    /** 0..1. At 0 the song runs on. */
    fun setGain(gain: Float)
    fun close()
}

sealed interface MusicStatus {
    data object Ready : MusicStatus

    /** No [MusicManifest.FILE]. */
    data object Missing : MusicStatus

    /** Another version, or files that do not fit. */
    data object Unusable : MusicStatus

    /** No player on this platform. */
    data object Unsupported : MusicStatus
}

/** [sizeOf] gives the length of a file in the music folder, null if it is absent. The manifest comes with Ready only. */
fun checkMusic(manifestText: String?, sizeOf: (String) -> Long?): Pair<MusicStatus, MusicManifest?> {
    if (manifestText == null) return MusicStatus.Missing to null
    val manifest = MusicManifest.parse(manifestText)
    val fits = manifest != null && manifest.tracks.all { sizeOf(it.file) == Wav.sizeOf(it.frames) }
    return if (fits) MusicStatus.Ready to manifest else MusicStatus.Unusable to null
}

/**
 * Plays the songs the game asks for on [output], which it owns. With any status but Ready, and after [close],
 * it calls no output. Not thread-safe: all calls come from the game's thread. It only listens to the game and
 * never changes it.
 */
class MusicPlayer(status: MusicStatus, manifest: MusicManifest?, output: MusicOutput?) : MusicSink {
    var status = status
        private set
    private var tracks = manifest.bySong()
    private var output = output.takeIf { status == MusicStatus.Ready }
    private var gain = 1f
    private var closed = false

    /** The song the game asked for last, also while there is no music; null after a stop. */
    private var wantedSong: Int? = null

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

    /** A song that is not in the manifest is silence. */
    override fun play(song: Int) {
        wantedSong = song
        val track = tracks[song]
        if (track != null) output?.start(track) else output?.stop()
    }

    override fun stop() {
        wantedSong = null
        output?.stop()
    }

    /** For a new game: silence, not paused and not muted. The volume stays. */
    fun reset() {
        stop()
        paused = false
        muted = false
    }

    /**
     * Goes on with new music: closes the old output and starts the song the game wants on [output], from its
     * beginning, also one that plays once and has ended. After [close] it only closes [output].
     */
    fun reload(manifest: MusicManifest, output: MusicOutput) {
        if (closed) return output.close()
        this.output?.close()
        this.output = output
        status = MusicStatus.Ready
        tracks = manifest.bySong()
        // The song last: nothing may sound before the gain and the pause hold.
        if (gain != 1f) output.setGain(gain)
        if (paused) output.setPaused(true)
        tracks[wantedSong]?.let(output::start)
    }

    fun close() {
        closed = true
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

    private fun MusicManifest?.bySong() = this?.tracks.orEmpty().associateBy { it.song }

    companion object {
        fun silent() = MusicPlayer(MusicStatus.Unsupported, null, null)
    }
}
