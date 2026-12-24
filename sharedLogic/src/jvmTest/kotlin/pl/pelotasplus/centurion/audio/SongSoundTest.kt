package pl.pelotasplus.centurion.audio

import pl.pelotasplus.centurion.jvm.readyOrSkip
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The game's own songs as they are heard. Needs `CENTURION_DATA_DIR`. */
class SongSoundTest {
    /** [frames]: the whole song, or the first run and one loop of it. */
    private class Expected(val frames: Int, val loops: Boolean, val peak: Int)

    private val expected = listOf(
        Expected(4506684, false, 19250),
        Expected(1781452, true, 12508),
        Expected(525934, false, 23867),
        Expected(2097803, true, 13289),
        Expected(332828, false, 24655),
        Expected(3071900, true, 21126),
        Expected(1959399, true, 25655),
        Expected(2047714, true, 11693),
        Expected(2294204, true, 9947),
        Expected(216832, false, 13326),
        Expected(1911946, true, 23471),
        Expected(280102, false, 31187),
        Expected(2208525, true, 26555),
        Expected(1531007, true, 8945),
        Expected(1147431, true, 15238),
        Expected(918077, true, 17354),
        Expected(765174, true, 15356),
    )

    @Test
    fun allSongsHaveTheirLengthAndLoudness() {
        val songs = GameSongs(readyOrSkip() ?: return)
        val failures = SONGS.parallelStream().map { (id, name) ->
            runCatching {
                val song = assertNotNull(songs.song(id))
                val want = expected[id]
                var peak = 0
                for (frame in 0 until want.frames) {
                    assertEquals(false, song.ended, "ended at $frame")
                    peak = maxOf(peak, abs(song.next().toInt()))
                }
                assertEquals(!want.loops, song.ended)
                assertEquals(true, abs(peak - want.peak) <= 3, "peak $peak")
            }.exceptionOrNull()?.let { "$name: ${it.message}" }
        }.toList().filterNotNull()
        assertEquals(emptyList(), failures)
    }

    @Test
    fun aSongThatDoesNotExistIsNone() {
        val songs = GameSongs(readyOrSkip() ?: return)
        for (id in listOf(-1, 17)) assertNull(songs.song(id))
    }
}
