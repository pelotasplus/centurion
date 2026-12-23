package pl.pelotasplus.centurion.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import pl.pelotasplus.centurion.audio.MusicManifest
import pl.pelotasplus.centurion.audio.MusicOutput
import pl.pelotasplus.centurion.audio.SONGS
import pl.pelotasplus.centurion.audioprep.prepareChecked
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.ui.JavaSoundOutput
import pl.pelotasplus.centurion.ui.MadeMusic
import pl.pelotasplus.centurion.ui.MusicMaker
import pl.pelotasplus.centurion.ui.checkMusicFolder
import java.io.File
import java.io.IOException

/** Makes the songs of [dataDir] into [musicDir]. [output] plays them; it is made on the caller's thread. */
class AudioPrepMusicMaker(
    private val musicDir: File,
    private val dataDir: File,
    private val output: (File) -> MusicOutput = { JavaSoundOutput(it) },
) : MusicMaker {
    override suspend fun make(data: LoadResult.Ready, progress: (done: Int, of: Int) -> Unit): MadeMusic {
        val result = runCatching { runInterruptible(Dispatchers.IO) { render(data, progress) } }
        // First: a write that the cancelling broke off looks like a failure.
        currentCoroutineContext().ensureActive()
        val manifest = result.getOrElse { return MadeMusic.Failed(explain(it)) }
        return MadeMusic.Ready(manifest, output(musicDir))
    }

    private fun render(data: LoadResult.Ready, progress: (done: Int, of: Int) -> Unit): MusicManifest {
        var done = 0
        prepareChecked(data, dataDir, musicDir) { progress(++done, SONGS.size) }?.let { throw NotMade(it) }
        // Another game that makes its music here now has taken the list away again.
        return checkMusicFolder(musicDir).second ?: throw NotMade("The music files were changed meanwhile. Try again.")
    }

    /** [message] is for the player. */
    private class NotMade(message: String) : Exception(message)

    private fun explain(problem: Throwable): String = when (problem) {
        is NotMade -> problem.message.orEmpty()
        is IOException -> "The music could not be made: $problem"
        is OutOfMemoryError -> "There is not enough memory to make the music."
        is RuntimeException -> {
            problem.printStackTrace()
            "The music cannot be made from these game files."
        }
        else -> throw problem
    }
}
