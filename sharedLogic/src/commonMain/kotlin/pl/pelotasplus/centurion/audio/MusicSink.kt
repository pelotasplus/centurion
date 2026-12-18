package pl.pelotasplus.centurion.audio

/** Song cues `017f:5D29(n)` / `5D20`; preload/free (`5D73`, `5E1A`) are no-ops. */
interface MusicSink {
    fun play(song: Int)
    fun stop()

    object None : MusicSink {
        override fun play(song: Int) {}
        override fun stop() {}
    }
}
