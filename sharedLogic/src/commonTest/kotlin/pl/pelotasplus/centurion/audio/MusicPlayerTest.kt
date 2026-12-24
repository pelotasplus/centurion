package pl.pelotasplus.centurion.audio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MusicPlayerTest {
    private class RecordingOutput : MusicOutput {
        val calls = mutableListOf<String>()

        override fun start(song: MusicSource) { calls += "start ${(song as Named).name}" }
        override fun stop() { calls += "stop" }
        override fun setPaused(on: Boolean) { calls += "paused $on" }
        override fun setGain(gain: Float) { calls += "gain ${(gain * 10_000).toInt()}" }
        override fun close() { calls += "close" }

        /** The calls since the last time. */
        fun take() = calls.toList().also { calls.clear() }
    }

    private class Named(val name: String) : MusicSource {
        override val ended = false
        override fun next(): Short = 0
    }

    private val output = RecordingOutput()
    private val songs = { id: Int -> SONGS.getOrNull(id)?.let { Named(it.name) } }
    private val player = MusicPlayer(songs, output)

    @Test
    fun playStartsTheRightSong() {
        for (song in SONGS) player.play(song.id)
        assertEquals(SONGS.map { "start ${it.name}" }, output.take())
        player.stop()
        assertEquals(listOf("stop"), output.take())
    }

    /** That the output is silent until then is `TrackMixerTest.startWhilePausedIsSilentUntilResume`. */
    @Test
    fun aSongChangedWhilePausedStartsOnResume() {
        player.play(1)
        player.paused = true
        player.play(2)
        assertEquals(listOf("start CN2", "paused true", "start CN3A"), output.take())
        player.paused = false
        assertEquals(listOf("paused false"), output.take())
    }

    @Test
    fun volumeAndMuteGiveOneGain() {
        assertEquals(100, player.volume)
        player.volume = 50
        player.volume = 0
        player.volume = 100
        assertEquals(listOf("gain 2500", "gain 0", "gain 10000"), output.take())
        player.muted = true
        player.volume = 50
        assertEquals(listOf("gain 0"), output.take())
        player.muted = false
        assertEquals(listOf("gain 2500"), output.take())
        player.volume = 101
        assertEquals(100, player.volume)
        player.volume = -1
        assertEquals(0, player.volume)
        assertEquals(listOf("gain 10000", "gain 0"), output.take())
    }

    @Test
    fun resetKeepsTheVolumeOnly() {
        player.volume = 50
        player.play(1)
        player.paused = true
        player.muted = true
        output.take()
        player.reset()
        assertEquals(listOf("stop", "paused false", "gain 2500"), output.take())
        assertFalse(player.paused)
        assertFalse(player.muted)
        assertEquals(50, player.volume)
    }

    @Test
    fun nothingIsSentAfterClose() {
        player.close()
        assertEquals(listOf("close"), output.take())
        useAll(player)
        assertEquals(emptyList(), output.take())
    }

    @Test
    fun withoutAnOutputNothingHappens() {
        assertTrue(player.canPlay)
        val silent = MusicPlayer.silent()
        assertFalse(silent.canPlay)
        useAll(silent)
        assertEquals(30, silent.volume) // the settings are kept all the same
        silent.close()
    }

    @Test
    fun anUnknownSongIsSilence() {
        player.play(17)
        player.play(-1)
        assertEquals(listOf("stop", "stop"), output.take())
    }

    private fun useAll(player: MusicPlayer) {
        player.play(1)
        player.paused = true
        player.muted = true
        player.volume = 30
        player.stop()
        player.reset()
    }
}
