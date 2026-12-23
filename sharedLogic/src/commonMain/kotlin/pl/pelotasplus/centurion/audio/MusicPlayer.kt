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

private const val WAV_HEADER = 44L

/** [sizeOf] gives the length of a file in the music folder, null if it is absent. The manifest comes with Ready only. */
fun checkMusic(manifestText: String?, sizeOf: (String) -> Long?): Pair<MusicStatus, MusicManifest?> {
    if (manifestText == null) return MusicStatus.Missing to null
    val manifest = MusicManifest.parse(manifestText)
    val fits = manifest != null && manifest.tracks.all { sizeOf(it.file) == WAV_HEADER + 2L * it.frames }
    return if (fits) MusicStatus.Ready to manifest else MusicStatus.Unusable to null
}

/**
 * Plays the songs the game asks for on [output], which it owns. With any status but Ready, and after [close],
 * it calls no output. Not thread-safe: all calls come from the game's thread. It only listens to the game and
 * never changes it.
 */
class MusicPlayer(val status: MusicStatus, manifest: MusicManifest?, output: MusicOutput?) : MusicSink {
    private val tracks = manifest?.tracks.orEmpty().associateBy { it.song }
    private var output = output.takeIf { status == MusicStatus.Ready }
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

    /** A song that is not in the manifest is silence. */
    override fun play(song: Int) {
        val track = tracks[song] ?: return stop()
        output?.start(track)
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
        fun silent() = MusicPlayer(MusicStatus.Unsupported, null, null)
    }
}
