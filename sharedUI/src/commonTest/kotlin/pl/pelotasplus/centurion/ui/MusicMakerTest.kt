package pl.pelotasplus.centurion.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import pl.pelotasplus.centurion.audio.MusicManifest
import pl.pelotasplus.centurion.audio.MusicOutput
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.audio.SONGS
import pl.pelotasplus.centurion.audio.TrackInfo
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Works until the test calls [finish]. */
internal class FakeMusicMaker : MusicMaker {
    var runs = 0
        private set
    var cancelled = false
        private set
    lateinit var progress: (Int, Int) -> Unit
        private set
    private var result = CompletableDeferred<MadeMusic>()

    override suspend fun make(data: LoadResult.Ready, progress: (done: Int, of: Int) -> Unit): MadeMusic {
        runs++
        this.progress = progress
        result = CompletableDeferred()
        var ended = false
        try {
            return result.await().also { ended = true }
        } finally {
            cancelled = !ended
        }
    }

    fun finish(output: MusicOutput) = finish(MadeMusic.Ready(allSongs, output))
    fun finish(made: MadeMusic) { result.complete(made) }

    companion object {
        val allSongs = MusicManifest(SONGS.map { TrackInfo(it.id, "${it.name}.wav", 1, null) })
    }
}

class MusicMakerTest {
    private val noData = object : DataSource {
        override fun list() = emptyList<String>()
        override fun read(name: String): ByteArray? = null
    }
    private val maker = FakeMusicMaker()
    private val output = RecordingOutput()
    private val music = MusicPlayer(MusicStatus.Missing, null, null)

    // All of it runs at once, in the calls of the test.
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private fun state(player: MusicPlayer = music, maker: MusicMaker? = this.maker, scope: CoroutineScope? = this.scope) =
        ShellState(noData, "x", LoadResult.Ready(emptyMap()), music = player, maker = maker, scope = scope)

    private fun session() = TestSessions.session(
        { TestSessions.keypadDs().apply { w8(GameMachine.SOUND_ON_DS, 0xFF) } }, music,
    )

    @Test
    fun progressIsShown() {
        val state = state()
        assertNull(state.musicWork)
        state.makeMusic()
        assertEquals(MusicWork.Running(0, 17), state.musicWork)
        maker.progress(5, 17)
        assertEquals(MusicWork.Running(5, 17), state.musicWork)
    }

    @Test
    fun theButtonStartsOnlyOneRun() {
        val state = state()
        assertTrue(state.offersMusic)
        state.makeMusic()
        assertFalse(state.offersMusic)
        state.makeMusic()
        assertEquals(1, maker.runs)
        maker.finish(output)
        assertFalse(state.offersMusic)
        state.makeMusic()
        assertEquals(1, maker.runs, "nor when the music is there")
    }

    @Test
    fun aFailureLeavesTheButtonAndSilence() {
        for (status in listOf(MusicStatus.Missing, MusicStatus.Unusable)) {
            val player = MusicPlayer(status, null, null)
            val state = state(player)
            player.play(1)
            state.makeMusic()
            maker.finish(MadeMusic.Failed("disk full"))
            assertEquals(MusicWork.Failed("disk full"), state.musicWork)
            assertEquals(status, state.musicStatus)
            assertTrue(state.offersMusic)
            state.makeMusic()
            assertEquals(MusicWork.Running(0, 17), state.musicWork, "the button works again")
            maker.finish(output)
            assertNull(state.musicWork)
            assertEquals(listOf("start 1"), output.take())
        }
    }

    @Test
    fun leavingTheAppCancelsTheRun() {
        val state = state()
        state.makeMusic()
        assertFalse(maker.cancelled)
        scope.cancel()
        assertTrue(maker.cancelled)
        maker.finish(output)
        assertNull(state.musicWork)
        assertEquals(MusicStatus.Missing, state.musicStatus)
        assertEquals(emptyList(), output.take())
    }

    @Test
    fun theStatusChangesWhenTheMusicIsReady() {
        val state = state()
        music.play(3)
        state.makeMusic()
        maker.progress(17, 17)
        assertEquals(MusicStatus.Missing, state.musicStatus)
        maker.finish(output)
        assertEquals(MusicStatus.Ready, state.musicStatus)
        assertNull(state.musicWork)
        assertEquals(listOf("start 3"), output.take())
    }

    @Test
    fun theButtonNeedsAMakerAndAScope() {
        assertFalse(state(maker = null).offersMusic)
        assertFalse(state(scope = null).offersMusic)
        assertFalse(state(MusicPlayer.silent()).offersMusic, "nothing could play it")
        assertFalse(state(output.player()).offersMusic)
        state(scope = null).makeMusic()
        assertEquals(0, maker.runs)
    }

    /** What pauses the game when the music arrives, and whether it is heard at once. */
    @Test
    fun theMusicStartsUnderSettingsButNotUnderHelpOrDebug() {
        for ((panels, heard) in listOf<Pair<List<ShellState.() -> Unit>, Boolean>>(
            listOf<ShellState.() -> Unit>({ toggleSettings() }) to true,
            listOf<ShellState.() -> Unit>({ toggleSettings() }, { toggleHelp() }) to false,
            listOf<ShellState.() -> Unit>({ toggleSettings() }, { debugFromSettings() }) to false,
        )) {
            val music = MusicPlayer(MusicStatus.Missing, null, null)
            val state = state(music)
            val s = TestSessions.session({ TestSessions.keypadDs().apply { w8(GameMachine.SOUND_ON_DS, 0xFF) } }, music)
            music.play(1)
            state.makeMusic()
            panels.forEach { state.it() }
            s.syncOverlays(state)
            maker.finish(output)
            assertEquals(if (heard) listOf("start 1") else listOf("paused true", "start 1"), output.take())
            if (state.helpOpen) state.toggleHelp()
            if (state.debugOpen) state.toggleDebug()
            s.syncOverlays(state)
            assertEquals(if (heard) emptyList() else listOf("paused false"), output.take())
        }
    }

    @Test
    fun ctrlSAndVolumeZeroHoldForTheNewMusic() {
        val ctrlS = GameAction.Key(0x1F, 0x13, pressed = true, biosFlags = HostKeys.FLAG_CTRL)
        val state = state()
        val s = session()
        music.play(1)
        s.onFrame(0)
        s.hostKey(ctrlS)
        s.onFrame(14)
        state.makeMusic()
        maker.finish(output)
        assertEquals(listOf("gain 0.0", "start 1"), output.take(), "Ctrl+S")
        assertTrue(music.muted)

        val quiet = MusicPlayer(MusicStatus.Missing, null, null)
        val other = state(quiet)
        other.changeMusicVolume(0)
        quiet.play(1)
        other.makeMusic()
        maker.finish(output)
        assertEquals(listOf("gain 0.0", "start 1"), output.take(), "volume 0")
        other.changeMusicVolume(100)
        assertEquals(listOf("gain 1.0"), output.take())
    }

    /** Restart, or New Game: the player and the run live on, and the new game's song is the one to start. */
    @Test
    fun aRestartMeanwhileKeepsTheRun() {
        val state = state()
        session()
        music.play(1)
        state.makeMusic()
        session()
        music.play(0)
        assertEquals(MusicWork.Running(0, 17), state.musicWork)
        maker.finish(output)
        assertEquals(1, maker.runs)
        assertEquals(listOf("start 0"), output.take())
    }

    @Test
    fun eachStateOfTheWorkHasItsText() {
        fun line(status: MusicStatus, work: MusicWork? = null, canMake: Boolean = true) = musicLine(status, soundOn = true, volume = 70, work, canMake)
        assertEquals("No music yet. It is made from your game files and takes 55 MB.", line(MusicStatus.Missing))
        assertEquals("The music files cannot be used.", line(MusicStatus.Unusable))
        assertEquals("No music on this platform yet.", line(MusicStatus.Unsupported))
        for (status in listOf(MusicStatus.Missing, MusicStatus.Unusable)) {
            assertEquals("Making the music: 5 of 17", line(status, MusicWork.Running(5, 17)))
            assertEquals("disk full", line(status, MusicWork.Failed("disk full")))
        }
        assertEquals("Music volume: 70%", line(MusicStatus.Ready))
    }
}
