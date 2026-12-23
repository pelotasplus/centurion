package pl.pelotasplus.centurion.audioprep

import pl.pelotasplus.centurion.audio.MUSIC_RATE
import pl.pelotasplus.centurion.audio.TICK_SECONDS
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrackTest {
    @Test
    fun theConstantOffsetIsGone() {
        val length = SongLength(150, loops = false)
        val track = finishTrack(raw(length) { 1000.0 }, length)
        val afterOneSecond = track.pcm.samples.drop(MUSIC_RATE)
        assertTrue(afterOneSecond.size > MUSIC_RATE)
        assertTrue(afterOneSecond.all { abs(it.toInt()) < 5 }, "max ${afterOneSecond.maxOf { abs(it.toInt()) }}")
    }

    @Test
    fun aToneKeepsPitchAndLevel() {
        val length = SongLength(150, loops = false)
        val track = finishTrack(raw(length, tone(1000.0, 3000.0)), length)
        val second = track.pcm.samples.copyOfRange(MUSIC_RATE / 2, MUSIC_RATE * 3 / 2)

        assertEquals(1000.0, frequency(second), 1.0)
        assertEquals(9000.0, sqrt(2 * second.sumOf { it.toDouble() * it } / second.size), 90.0)
        // The high-pass adds 2% for a moment as the tone sets in.
        assertEquals(9000.0, track.peak.toDouble(), 225.0)
        assertEquals(0, track.clipped)
    }

    @Test
    fun theLoopJointHasNoStep() {
        val length = SongLength(101, loops = true)
        // Half a period is left over: without a blend the tone would jump from crest to trough.
        val hertz = 475.5 / (length.loopTicks * TICK_SECONDS)
        val pcm = finishTrack(raw(length, tone(hertz, 3000.0)), length).pcm
        val loopStart = assertNotNull(pcm.loopStart)
        assertEquals((101 * TICK_SECONDS * MUSIC_RATE).roundToInt(), loopStart)
        assertEquals((201 * TICK_SECONDS * MUSIC_RATE).roundToInt(), pcm.samples.size)

        val largestStep = 9000 * 2 * sin(PI * hertz / MUSIC_RATE)
        fun plain(frame: Int) = 9000 * sin(2 * PI * hertz * frame / MUSIC_RATE)
        assertTrue(abs(plain(loopStart) - plain(pcm.samples.size - 1)) > 2 * largestStep, "the tone proves nothing")

        val step = abs(pcm.samples[loopStart] - pcm.samples.last())
        assertTrue(step <= largestStep + 1, "step $step, the tone's own $largestStep")
        assertEquals(pcm.samples[loopStart - 1], pcm.samples.last(), "the end is the place before the loop")
        val middle = pcm.samples.size - 480
        assertTrue(abs(pcm.samples[middle] - plain(middle)) > 4500, "the blend takes 20 ms")
        // Nor does the blend begin with one.
        val steps = pcm.samples.toList().takeLast(2000).zipWithNext { a, b -> abs(b - a) }
        assertTrue(steps.max() <= largestStep * 1.02, "step ${steps.max()} in the blend")
    }

    @Test
    fun anEndingSongKeepsItsTail() {
        val length = SongLength(20, loops = false)
        val pcm = finishTrack(raw(length, tone(1000.0, 3000.0)), length).pcm
        assertNull(pcm.loopStart)
        assertEquals((57 * TICK_SECONDS * MUSIC_RATE).roundToInt(), pcm.samples.size)
        assertEquals(9000.0, pcm.samples.takeLast(480).maxOf { it.toInt() }.toDouble(), 90.0)
    }

    @Test
    fun clippingIsCounted() {
        val length = SongLength(150, loops = false)
        val track = finishTrack(raw(length, tone(1000.0, 20000.0)), length)
        val atTheLimit = track.pcm.samples.count { it == Short.MAX_VALUE || it == Short.MIN_VALUE }
        assertTrue(atTheLimit > MUSIC_RATE / 2)
        assertEquals(atTheLimit.toDouble(), track.clipped.toDouble(), 5.0) // a sample may just reach the limit
        assertEquals(60000.0, track.peak.toDouble(), 1500.0)
    }

    private fun raw(length: SongLength, value: (Double) -> Double): ShortArray =
        ShortArray(samplesFor(streamTicks(length))) { value(it / RAW_RATE).roundToInt().toShort() }

    private fun tone(hertz: Double, amplitude: Double): (Double) -> Double =
        { seconds -> amplitude * sin(2 * PI * hertz * seconds) }

    /** From the first to the last upward zero crossing. */
    private fun frequency(samples: ShortArray): Double {
        val crossings = (1 until samples.size).filter { samples[it - 1] < 0 && samples[it] >= 0 }
            .map { it - samples[it].toDouble() / (samples[it] - samples[it - 1]) }
        return (crossings.size - 1) * MUSIC_RATE / (crossings.last() - crossings.first())
    }

    private companion object {
        const val RAW_RATE = 3579545.0 / 72
    }
}
