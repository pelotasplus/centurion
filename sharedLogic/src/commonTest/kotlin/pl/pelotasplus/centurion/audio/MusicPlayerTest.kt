package pl.pelotasplus.centurion.audio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class MusicPlayerTest {
    private class RecordingOutput : MusicOutput {
        val calls = mutableListOf<String>()

        override fun start(track: TrackInfo) { calls += "start ${track.file}" }
        override fun stop() { calls += "stop" }
        override fun setPaused(on: Boolean) { calls += "paused $on" }
        override fun setGain(gain: Float) { calls += "gain ${(gain * 10_000).toInt()}" }
        override fun close() { calls += "close" }

        /** The calls since the last time. */
        fun take() = calls.toList().also { calls.clear() }
    }

    private val manifest = MusicManifest(SONGS.map { TrackInfo(it.id, "${it.name}.wav", 1000 + it.id, null) })
    private val output = RecordingOutput()
    private val player = MusicPlayer(MusicStatus.Ready, manifest, output)

    @Test
    fun playStartsTheRightTrack() {
        for (song in SONGS) player.play(song.id)
        assertEquals(SONGS.map { "start ${it.name}.wav" }, output.take())
        player.stop()
        assertEquals(listOf("stop"), output.take())
    }

    /** That the output is silent until then is `TrackMixerTest.startWhilePausedIsSilentUntilResume`. */
    @Test
    fun aSongChangedWhilePausedStartsOnResume() {
        player.play(1)
        player.paused = true
        player.play(2)
        assertEquals(listOf("start CN2.wav", "paused true", "start CN3A.wav"), output.take())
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
    fun anUnusableFolderSaysWhy() {
        val text = manifest.format()
        val sizes = manifest.tracks.associate { it.file to 44L + 2 * it.frames }
        val (status, tracks) = checkMusic(text, sizes::get)
        assertEquals(MusicStatus.Ready, status)
        assertEquals(manifest.tracks, tracks?.tracks)

        fun assertRefused(why: MusicStatus, text: String?, sizes: Map<String, Long>) {
            val (refused, none) = checkMusic(text, sizes::get)
            assertEquals(why, refused)
            assertNull(none)
        }
        assertRefused(MusicStatus.Missing, null, sizes)
        assertRefused(MusicStatus.Unusable, text.replaceFirst("centurion-music 1", "centurion-music 2"), sizes)
        assertRefused(MusicStatus.Unusable, MusicManifest(manifest.tracks.dropLast(1)).format(), sizes)
        assertRefused(MusicStatus.Unusable, text, sizes + ("CN6.wav" to sizes.getValue("CN6.wav") - 2))
        assertRefused(MusicStatus.Unusable, text, sizes + ("CN6.wav" to sizes.getValue("CN6.wav") + 2))
        assertRefused(MusicStatus.Unusable, text, sizes - "CN9D.wav")
    }

    @Test
    fun aVeryLongTrackIsMeasuredRight() {
        val long = MusicManifest(manifest.tracks.map { it.copy(frames = Int.MAX_VALUE) })
        assertEquals(MusicStatus.Ready, checkMusic(long.format()) { 44 + 2L * Int.MAX_VALUE }.first)
    }

    @Test
    fun withoutMusicNothingHappens() {
        for (status in listOf(MusicStatus.Missing, MusicStatus.Unusable, MusicStatus.Unsupported)) {
            val none = MusicPlayer(status, manifest, output)
            useAll(none)
            none.close()
            assertEquals(status, none.status)
        }
        assertEquals(emptyList(), output.take())

        val silent = MusicPlayer.silent()
        assertEquals(MusicStatus.Unsupported, silent.status)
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
