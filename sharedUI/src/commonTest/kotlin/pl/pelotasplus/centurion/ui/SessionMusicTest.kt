package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.MusicManifest
import pl.pelotasplus.centurion.audio.MusicOutput
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.audio.SONGS
import pl.pelotasplus.centurion.audio.TrackInfo
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.timing.GameScheduler
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Notes what a [MusicPlayer] asks of its output. */
internal class RecordingOutput : MusicOutput {
    private val calls = mutableListOf<String>()

    override fun start(track: TrackInfo) { calls += "start ${track.song}" }
    override fun stop() { calls += "stop" }
    override fun setPaused(on: Boolean) { calls += "paused $on" }
    override fun setGain(gain: Float) { calls += "gain $gain" }
    override fun close() { calls += "close" }

    /** The calls since the last time. */
    fun take() = calls.toList().also { calls.clear() }

    fun player() = MusicPlayer(MusicStatus.Ready, MusicManifest(SONGS.map { TrackInfo(it.id, "${it.name}.wav", 1, null) }), this)
}

class SessionMusicTest {
    private val output = RecordingOutput()
    private val music = output.player()

    /** The sound is on and no song is current, as after the boot. */
    private fun ds() = TestSessions.keypadDs().apply {
        w8(GameMachine.SOUND_ON_DS, 0xFF)
        w8(GameMachine.CURRENT_SONG_DS, 0xFF)
    }

    private suspend fun GameScheduler.forever(): Nothing {
        while (true) nextTick()
    }

    private fun session(
        player: MusicPlayer = music,
        startPaused: Set<GameSession.Pause> = emptySet(),
        ds: DsImage = ds(),
        script: suspend GameScheduler.(GameMachine) -> BootOutcome = { m -> m.playSong(1); forever() },
    ) = GameSession(
        LoadResult.Ready(emptyMap()),
        BootOptions(biosTicks = 4),
        machineFactory = { _, _ -> GameMachine(ds, TestSessions.assets, player) },
        script = script,
        music = player,
        startPaused = startPaused,
    )

    @Test
    fun focusLossHelpAndDebugPauseTheMusic() {
        val s = session()
        assertEquals(listOf("stop", "start 1"), output.take())
        for (reason in GameSession.Pause.entries) {
            s.setPaused(reason, true)
            assertEquals(listOf("paused true"), output.take(), "$reason")
            s.setPaused(reason, false)
            assertEquals(listOf("paused false"), output.take(), "$reason")
        }
        s.setPaused(GameSession.Pause.FocusLost, true)
        s.setPaused(GameSession.Pause.HelpOpen, true)
        s.setPaused(GameSession.Pause.FocusLost, false)
        assertEquals(listOf("paused true"), output.take(), "one reason is left")
        s.setPaused(GameSession.Pause.HelpOpen, false)
        assertEquals(listOf("paused false"), output.take())
    }

    @Test
    fun ctrlSMutesAfterTheNextTick() {
        val s = session()
        output.take()
        val ctrlS = GameAction.Key(0x1F, 0x13, pressed = true, biosFlags = HostKeys.FLAG_CTRL)
        s.onFrame(0)
        for (gain in listOf("gain 0.0", "gain 1.0")) {
            s.hostKey(ctrlS)
            s.hostKey(ctrlS.copy(pressed = false))
            assertEquals(emptyList(), output.take(), "not before the tick")
            s.onFrame(s.machine.ticks * 14 + 14)
            assertEquals(listOf(gain), output.take())
            s.onFrame(s.machine.ticks * 14 + 14) // the release
        }
        assertEquals(emptyList(), output.take(), "the song runs on")
    }

    @Test
    fun theEndOfTheGameStopsTheMusic() {
        val s = session { m ->
            m.playSong(1)
            nextTick()
            BootOutcome.GameOver(MapOutcome.Quit)
        }
        s.onFrame(0)
        assertEquals(listOf("stop", "start 1"), output.take())
        s.onFrame(100)
        assertEquals(BootOutcome.GameOver(MapOutcome.Quit), s.outcome)
        assertEquals(listOf("stop"), output.take())
        s.onFrame(200)
        assertEquals(emptyList(), output.take(), "once")
    }

    @Test
    fun restartLeavesNoOldMusic() {
        val first = session()
        first.onFrame(0)
        first.machine.ds.w8(GameMachine.SOUND_ON_DS, 0)
        first.onFrame(14)
        first.setPaused(GameSession.Pause.HelpOpen, true)
        assertEquals(listOf("stop", "start 1", "gain 0.0", "paused true"), output.take())
        session()
        assertEquals(listOf("stop", "paused false", "gain 1.0", "start 1"), output.take())
        assertFalse(music.paused)
        assertFalse(music.muted)
    }

    /** A game that starts behind another window, or under an open panel: its first song waits. */
    @Test
    fun aSessionThatStartsPausedPlaysNothingUntilItResumes() {
        session()
        output.take()
        val s = session(startPaused = setOf(GameSession.Pause.FocusLost))
        assertTrue(s.paused)
        assertEquals(listOf("stop", "paused true", "start 1"), output.take())
        s.setPaused(GameSession.Pause.FocusLost, true) // the shell reports it as well
        s.onFrame(0); s.onFrame(1000)
        assertEquals(0, s.machine.ticks)
        assertEquals(emptyList(), output.take())
        s.setPaused(GameSession.Pause.FocusLost, false)
        assertEquals(listOf("paused false"), output.take())
        s.onFrame(2000); s.onFrame(2014)
        assertEquals(1, s.machine.ticks)
    }

    @Test
    fun musicNeverChangesTheGame() {
        fun play(player: MusicPlayer): ByteArray {
            val s = session(player, script = { m ->
                for (song in 0..20) { m.playSong(song); nextTick(); m.rng.next(6) }
                m.stopSong()
                forever()
            })
            s.onFrame(0)
            for (n in 1..40) {
                if (n == 10) s.togglePaused(GameSession.Pause.UserPaused)
                if (n == 20) s.togglePaused(GameSession.Pause.UserPaused)
                s.onFrame(n * 14L)
            }
            return ByteArray(0x10000) { s.machine.ds.u8(it).toByte() }
        }
        assertContentEquals(play(MusicPlayer.silent()), play(music))
        assertTrue(output.take().size > 17)
    }

    @Test
    fun aSessionIsSilentByDefault() {
        val s = GameSession(
            LoadResult.Ready(emptyMap()),
            BootOptions(biosTicks = 4),
            machineFactory = { _, _ -> GameMachine(ds(), TestSessions.assets) },
            script = { m -> m.playSong(1); forever() },
        )
        s.onFrame(0); s.onFrame(100)
        s.setPaused(GameSession.Pause.FocusLost, true)
        assertEquals(1, s.machine.ds.u8(GameMachine.CURRENT_SONG_DS), "the game plays on as ever")
        assertEquals(emptyList(), output.take())
    }
}
