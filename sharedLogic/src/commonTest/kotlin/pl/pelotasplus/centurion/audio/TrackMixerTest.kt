package pl.pelotasplus.centurion.audio

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val FADE = 240

class TrackMixerTest {
    /** Sample *i* is *i*. */
    private fun ramp(frames: Int, loopStart: Int? = null) = Pcm(ShortArray(frames) { it.toShort() }, loopStart)

    private fun flat(level: Int, frames: Int = 1000, loopStart: Int? = 0) =
        Pcm(ShortArray(frames) { level.toShort() }, loopStart)

    /** The array is full of old samples, which must not come through. */
    private fun TrackMixer.frames(count: Int) = ShortArray(count) { 77 }.also { render(it) }.map { it.toInt() }

    private fun assertSilence(heard: List<Int>) = assertTrue(heard.all { it == 0 }, "not silent: $heard")

    /** [heard] goes on from the sample [before] without a jump. */
    private fun assertNoStep(before: Int, heard: List<Int>, limit: Int) =
        (listOf(before) + heard).zipWithNext().forEachIndexed { i, (a, b) ->
            assertTrue(abs(a - b) <= limit, "a step from $a to $b at frame $i")
        }

    @Test
    fun aLoopRepeatsWithoutAGap() {
        val total = 1000 + 10 * 600
        val expected = List(total) { if (it < 1000) it else 400 + (it - 1000) % 600 }
        for (block in listOf(7, 64, 1000)) {
            val mixer = TrackMixer().apply { start(ramp(1000, loopStart = 400)) }
            val heard = List((total + block - 1) / block) { mixer.frames(block) }.flatten().take(total)
            assertEquals(expected, heard, "blocks of $block")
        }
    }

    @Test
    fun aLoopOfAFewFramesRepeats() {
        val whole = TrackMixer().apply { start(ramp(3, loopStart = 0)) }
        assertEquals(listOf(0, 1, 2, 0, 1, 2, 0), whole.frames(7))
        val last = TrackMixer().apply { start(ramp(3, loopStart = 2)) }
        assertEquals(listOf(0, 1, 2, 2, 2), last.frames(5))
    }

    @Test
    fun aSongThatEndsIsFollowedBySilence() {
        val mixer = TrackMixer()
        assertTrue(mixer.idle)
        assertSilence(mixer.frames(10))
        mixer.start(ramp(100))
        assertFalse(mixer.idle)
        assertEquals(List(100) { it } + List(50) { 0 }, mixer.frames(150))
        assertTrue(mixer.idle)
        assertSilence(mixer.frames(10))
    }

    @Test
    fun anEmptyTrackIsSilence() {
        val mixer = TrackMixer()
        for (loopStart in listOf(null, 0)) {
            mixer.start(Pcm(ShortArray(0), loopStart))
            assertTrue(mixer.idle)
            assertSilence(mixer.frames(10))
        }
        mixer.start(flat(1000))
        mixer.frames(10)
        mixer.start(Pcm(ShortArray(0), 0))
        assertTrue(mixer.frames(FADE).last() > 0)
        assertTrue(mixer.idle)
        assertSilence(mixer.frames(10))
    }

    @Test
    fun aLoopStartOutsideTheTrackIsNone() {
        for (loopStart in listOf(-1, 3, 4)) {
            val mixer = TrackMixer().apply { start(ramp(3, loopStart)) }
            assertEquals(listOf(0, 1, 2, 0, 0), mixer.frames(5))
            assertTrue(mixer.idle)
        }
    }

    @Test
    fun countSaysHowManyFramesAreRendered() {
        val mixer = TrackMixer().apply { start(ramp(100)) }
        val out = ShortArray(5) { 77 }
        mixer.render(out, 0)
        assertContentEquals(shortArrayOf(0, 0, 0, 0, 0), out)
        out.fill(77)
        mixer.render(out, 3)
        assertContentEquals(shortArrayOf(0, 1, 2, 0, 0), out)
        assertEquals(listOf(3, 4), mixer.frames(2))
        mixer.render(ShortArray(0))
        assertEquals(listOf(5), mixer.frames(1))
    }

    @Test
    fun pauseKeepsThePlace() {
        val mixer = TrackMixer().apply { start(ramp(20_000)) }
        mixer.frames(10_000)
        mixer.paused = true
        assertFalse(mixer.idle)
        val out = mixer.frames(FADE)
        assertEquals(10_000, out.first())
        assertNoStep(10_000, out, 50)
        assertFalse(out.contains(0))
        assertTrue(mixer.idle)
        assertSilence(mixer.frames(5000))
        mixer.paused = false
        assertFalse(mixer.idle)
        assertNoStep(0, mixer.frames(FADE), 50)
        assertEquals(List(10) { 10_000 + 2 * FADE + it }, mixer.frames(10))
    }

    @Test
    fun anInterruptedFadeGoesOnFromItsLevel() {
        val mixer = TrackMixer().apply { start(flat(24_000)) }
        mixer.frames(10)
        mixer.paused = true
        val down = mixer.frames(120)
        assertEquals(24_000 - 119 * 100, down.last())
        mixer.paused = false
        val up = mixer.frames(FADE + 1)
        assertEquals(12_000, up.first())
        assertNoStep(down.last(), up, 101)
        assertEquals(24_000, up.last())
        mixer.gain = 0.5f
        val softer = mixer.frames(60)
        mixer.gain = 0.25f
        val softest = mixer.frames(FADE + 1)
        assertNoStep(softer.last(), softest, 101)
        assertEquals(6000, softest.last())
    }

    @Test
    fun Q_AUDIO_05_mutedMusicRunsOn() {
        val mixer = TrackMixer().apply { start(Pcm(ShortArray(60_000) { (it % 30_000).toShort() }, 0)) }
        mixer.frames(1000)
        mixer.gain = 0f
        assertNoStep(1000, mixer.frames(FADE), 20)
        assertFalse(mixer.idle, "the output must go on")
        assertSilence(mixer.frames(48_000 - FADE))
        mixer.gain = 1f
        assertNoStep(0, mixer.frames(FADE), 100)
        assertEquals((1000 + 48_000 + FADE) % 30_000, mixer.frames(1).single())
    }

    @Test
    fun aMutedSongThatIsPausedStandsStill() {
        val mixer = TrackMixer().apply { start(ramp(5000)) }
        mixer.gain = 0f
        assertSilence(mixer.frames(1000))
        mixer.paused = true
        assertTrue(mixer.idle)
        assertSilence(mixer.frames(1000))
        mixer.gain = 1f
        assertSilence(mixer.frames(1000))
        mixer.paused = false
        mixer.frames(FADE)
        assertEquals(1000 + FADE, mixer.frames(1).single())
    }

    @Test
    fun aMutedSongEnds() {
        val mixer = TrackMixer().apply { start(ramp(100)) }
        mixer.gain = 0f
        assertFalse(mixer.idle)
        assertSilence(mixer.frames(100))
        assertTrue(mixer.idle)
    }

    @Test
    fun theGainIsHeldBetweenSongsAndStaysInRange() {
        val mixer = TrackMixer().apply { gain = 0.5f }
        mixer.start(flat(1000))
        assertEquals(500, mixer.frames(1).single())
        for ((asked, used) in listOf(2f to 1f, -1f to 0f, Float.NaN to 0f)) {
            mixer.gain = asked
            assertEquals(used, mixer.gain)
        }
    }

    @Test
    fun Q_AUDIO_07_aNewSongCutsTheOldOneInFiveMilliseconds() {
        val mixer = TrackMixer().apply { start(flat(24_000)) }
        mixer.frames(500)
        mixer.start(ramp(1000))
        assertEquals(List(FADE) { 24_000 - 100 * it }, mixer.frames(FADE))
        assertEquals(List(100) { it }, mixer.frames(100))
    }

    @Test
    fun stopFadesOutToo() {
        val mixer = TrackMixer().apply { start(flat(24_000)) }
        mixer.frames(500)
        mixer.stop()
        assertFalse(mixer.idle)
        assertEquals(List(FADE) { 24_000 - 100 * it }, mixer.frames(FADE))
        assertTrue(mixer.idle)
        assertSilence(mixer.frames(100))
    }

    @Test
    fun aSecondChangeDuringTheFadeWins() {
        val mixer = TrackMixer().apply { start(flat(24_000)) }
        mixer.frames(500)
        mixer.start(flat(-9999))
        val heard = mixer.frames(100).toMutableList()
        mixer.start(ramp(1000))
        heard += mixer.frames(FADE - 100)
        assertEquals(List(FADE) { 24_000 - 100 * it }, heard) // the first fade goes on, B is never heard
        assertEquals(List(100) { it }, mixer.frames(100))

        mixer.start(flat(-9999))
        mixer.frames(100)
        mixer.stop()
        assertTrue(mixer.frames(FADE - 100).all { it >= 0 })
        assertSilence(mixer.frames(100))
    }

    @Test
    fun aSongNotYetHeardIsReplacedAtOnce() {
        val mixer = TrackMixer()
        mixer.start(flat(-9999))
        mixer.start(ramp(1000))
        assertEquals(List(100) { it }, mixer.frames(100))
    }

    @Test
    fun aSongThatEndsDuringItsFadeGivesWayAtOnce() {
        val mixer = TrackMixer().apply { start(flat(24_000, frames = 100, loopStart = null)) }
        mixer.frames(50)
        mixer.start(ramp(1000))
        assertEquals(List(50) { 24_000 - 100 * it } + List(100) { it }, mixer.frames(150))
    }

    @Test
    fun pauseAndGainDuringACutHoldForTheNewSong() {
        val mixer = TrackMixer().apply { start(flat(24_000)) }
        mixer.frames(500)
        mixer.start(flat(1000))
        mixer.frames(100)
        mixer.gain = 0.5f
        mixer.paused = true
        assertEquals(List(FADE - 100) { 24_000 - 100 * (100 + it) }, mixer.frames(FADE - 100))
        assertSilence(mixer.frames(500))
        mixer.paused = false
        assertEquals(500, mixer.frames(1).single())
    }

    @Test
    fun startWhilePausedIsSilentUntilResume() {
        val mixer = TrackMixer().apply { start(flat(24_000)) }
        mixer.frames(500)
        mixer.paused = true
        mixer.frames(FADE)
        mixer.start(ramp(1000))
        assertTrue(mixer.idle)
        assertSilence(mixer.frames(1000))
        mixer.paused = false
        assertEquals(List(100) { it }, mixer.frames(100))
    }
}
