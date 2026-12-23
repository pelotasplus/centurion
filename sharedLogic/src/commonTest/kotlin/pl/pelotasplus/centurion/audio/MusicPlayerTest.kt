package pl.pelotasplus.centurion.audio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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

    @Test
    fun reloadPlaysTheSongTheGameWants() {
        val silent = MusicPlayer(MusicStatus.Missing, null, null)
        silent.play(1)
        silent.play(2)
        silent.play(2)
        silent.reload(manifest, output)
        assertEquals(MusicStatus.Ready, silent.status)
        assertEquals(listOf("start CN3A.wav"), output.take())
        silent.play(3)
        silent.stop()
        assertEquals(listOf("start ${SONGS[3].name}.wav", "stop"), output.take())
    }

    /** The player does not know that a song has ended: one that plays once begins again. */
    @Test
    fun reloadStartsASongThatPlaysOnceAgain() {
        player.play(1)
        val next = RecordingOutput()
        player.reload(manifest, next)
        assertEquals(listOf("start CN2.wav"), next.take())
    }

    @Test
    fun reloadAfterAStopIsSilent() {
        val endings = listOf<MusicPlayer.() -> Unit>({ stop() }, { reset() }, { play(17) }, { })
        for (end in endings) for (status in listOf(MusicStatus.Ready, MusicStatus.Missing)) {
            val player = MusicPlayer(status, manifest, RecordingOutput())
            if (end !== endings.last()) player.play(1)
            player.end()
            player.reload(manifest, output)
            assertEquals(emptyList(), output.take())
        }
    }

    /** The song comes last, so that nothing sounds before the pause and the gain hold. */
    @Test
    fun reloadKeepsVolumeMuteAndPause() {
        for (status in listOf(MusicStatus.Ready, MusicStatus.Missing)) {
            val player = MusicPlayer(status, manifest, RecordingOutput())
            player.volume = 50
            player.play(1)
            player.reload(manifest, output)
            assertEquals(listOf("gain 2500", "start CN2.wav"), output.take())

            player.muted = true
            player.paused = true
            val next = RecordingOutput()
            player.reload(manifest, next)
            assertEquals(listOf("gain 0", "paused true", "start CN2.wav"), next.take())
            assertTrue(player.muted && player.paused)
            assertEquals(50, player.volume)
            player.paused = false
            player.muted = false
            assertEquals(listOf("paused false", "gain 2500"), next.take())
            output.take()
        }
    }

    @Test
    fun reloadClosesTheOldOutput() {
        val second = RecordingOutput()
        val third = RecordingOutput()
        player.reload(manifest, second) // the first one has played nothing
        assertEquals(listOf("close"), output.take())
        player.play(1)
        player.reload(manifest, third)
        assertEquals(listOf("start CN2.wav", "close"), second.take())
        player.play(2)
        player.close()
        assertEquals(listOf("start CN2.wav", "start CN3A.wav", "close"), third.take())
        assertEquals(emptyList(), output.take() + second.take())
    }

    @Test
    fun reloadTakesTheNewManifest() {
        player.play(1)
        val renamed = MusicManifest(manifest.tracks.map { it.copy(file = "new-${it.file}") })
        val next = RecordingOutput()
        player.reload(renamed, next)
        assertEquals(listOf("start new-CN2.wav"), next.take())
    }

    @Test
    fun aClosedPlayerOnlyClosesWhatItIsGiven() {
        val closed = MusicPlayer(MusicStatus.Missing, null, null)
        closed.play(1)
        closed.close()
        closed.reload(manifest, output)
        useAll(closed)
        assertEquals(listOf("close"), output.take())
        assertEquals(MusicStatus.Missing, closed.status)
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
