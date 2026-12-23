package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.MusicManifest
import pl.pelotasplus.centurion.audio.MusicOutput
import pl.pelotasplus.centurion.data.LoadResult

/** Makes the music out of the game files, on the platforms that can. */
interface MusicMaker {
    /**
     * [progress] may come from another thread. When cancelled it ends only after its last write, and leaves no set
     * that looks complete.
     */
    suspend fun make(data: LoadResult.Ready, progress: (done: Int, of: Int) -> Unit): MadeMusic
}

sealed interface MadeMusic {
    /** [output] belongs to the caller. */
    class Ready(val manifest: MusicManifest, val output: MusicOutput) : MadeMusic

    /** [message]: one line for the player. */
    data class Failed(val message: String) : MadeMusic
}

/** The making of the music, as Settings shows it. */
sealed interface MusicWork {
    data class Running(val done: Int, val of: Int) : MusicWork
    data class Failed(val message: String) : MusicWork
}
