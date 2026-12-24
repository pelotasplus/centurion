package pl.pelotasplus.centurion.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveSongTest {
    @Test
    fun theConstantOffsetIsGone() {
        val afterOneSecond = heard(2 * MUSIC_RATE) { 1000.0 }.drop(MUSIC_RATE)
        assertTrue(afterOneSecond.all { abs(it) < 5 }, "max ${afterOneSecond.maxOf { abs(it) }}")
    }

    @Test
    fun aToneKeepsPitchAndLevel() {
        val all = heard(2 * MUSIC_RATE, tone(1000.0, 3000.0))
        val second = all.subList(MUSIC_RATE / 2, MUSIC_RATE * 3 / 2)
        assertEquals(1000.0, frequency(second), 1.0)
        assertEquals(9000.0, sqrt(2 * second.sumOf { it.toDouble() * it } / second.size), 90.0)
        // The high-pass adds 2% for a moment as the tone sets in.
        assertEquals(9000.0, all.maxOf { abs(it) }.toDouble(), 225.0)
    }

    @Test
    fun tooLoudIsTheLimit() {
        val loud = heard(MUSIC_RATE, tone(1000.0, 20_000.0))
        assertEquals(Short.MAX_VALUE.toInt(), loud.max())
        assertEquals(Short.MIN_VALUE.toInt(), loud.min())
    }

    /** The end mark is read on tick 4. */
    @Test
    fun aSongThatEndsKeepsItsTail() {
        val song = LiveSong(SyntheticAdLib.blob, SyntheticAdLib.song(listOf(3), 0xC3, 2, 0, 0x93, 60, 100, 3, 0xFC, 0x81))
        var frames = 0
        while (!song.ended) {
            song.next()
            assertTrue(frames++ < MUSIC_RATE, "no end")
        }
        assertEquals((41 * TICK_SECONDS * MUSIC_RATE).roundToInt(), frames)
    }

    @Test
    fun aSongThatLoopsNeverEnds() {
        val song = LiveSong(SyntheticAdLib.blob, SyntheticAdLib.song(listOf(3), 0x93, 60, 100, 3, 0xFC, 0x80))
        repeat(3 * MUSIC_RATE) {
            assertFalse(song.ended)
            song.next()
        }
    }

    private fun heard(frames: Int, value: (Double) -> Double): List<Int> {
        var sample = 0
        val sound = ChipSound { value(sample++ / RAW_RATE).roundToInt() }
        return List(frames) { sound.next().toInt() }
    }

    private fun tone(hertz: Double, amplitude: Double): (Double) -> Double =
        { seconds -> amplitude * sin(2 * PI * hertz * seconds) }

    /** From the first to the last upward zero crossing. */
    private fun frequency(samples: List<Int>): Double {
        val crossings = (1 until samples.size).filter { samples[it - 1] < 0 && samples[it] >= 0 }
            .map { it - samples[it].toDouble() / (samples[it] - samples[it - 1]) }
        return (crossings.size - 1) * MUSIC_RATE / (crossings.last() - crossings.first())
    }

    private companion object {
        const val RAW_RATE = 3579545.0 / 72
    }
}
