package pl.pelotasplus.centurion.machine

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.SyntheticBoot
import kotlin.test.Test
import kotlin.test.assertEquals

/** The one way to the music: `017f:5D29` (play) and `5D20` (stop), which compare with and write `DS:3EEE`. */
class SongPathTest {
    private val events = mutableListOf<String>()

    private val m = GameMachine(
        SyntheticBoot.ds().apply { w8(GameMachine.CURRENT_SONG_DS, 0xFF) }, // as in OVL0.OVL
        SyntheticBoot.assets(),
        object : MusicSink {
            override fun play(song: Int) { events += "play($song)" }
            override fun stop() { events += "stop" }
        },
    )

    @Test
    fun aSongAlreadyPlayingIsNotStartedAgain() {
        m.playSong(1)
        m.playSong(1)
        m.playSong(2)
        assertEquals(listOf("play(1)", "play(2)"), events)
        assertEquals(2, m.ds.u8(GameMachine.CURRENT_SONG_DS))
    }

    @Test
    fun aStopAllowsTheSameSongAgain() {
        m.playSong(1)
        m.stopSong()
        assertEquals(0xFF, m.ds.u8(GameMachine.CURRENT_SONG_DS))
        m.playSong(1)
        assertEquals(listOf("play(1)", "stop", "play(1)"), events)
    }

    /** docs/quirks.md Q-AUDIO-04: song 4 lasts 468 ticks; after its end `DS:3EEE` still says 4. */
    @Test
    fun Q_AUDIO_04_anEndedSongStaysSilent() {
        m.playSong(4)
        repeat(600) { m.tick() }
        m.playSong(4)
        assertEquals(listOf("play(4)"), events)
        assertEquals(4, m.ds.u8(GameMachine.CURRENT_SONG_DS))
    }
}
