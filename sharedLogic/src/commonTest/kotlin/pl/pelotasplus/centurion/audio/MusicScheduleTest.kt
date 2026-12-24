package pl.pelotasplus.centurion.audio

import pl.pelotasplus.centurion.audio.MusicSchedule.Companion.AHEAD
import pl.pelotasplus.centurion.audio.MusicSchedule.Companion.BLOCK
import pl.pelotasplus.centurion.audio.MusicSchedule.Companion.LEAD
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MusicScheduleTest {
    private var now = 0L
    private val played = mutableListOf<Pair<Long, List<Short>>>()
    private val schedule = MusicSchedule({ now }) { block, at -> played += at to block.toList() }

    /** Counts up, [length] frames long. */
    private class Count(private val length: Int = Int.MAX_VALUE) : MusicSource {
        private var at = 0
        override val ended get() = at == length
        override fun next(): Short = (at++ % 1000 + 1).toShort()
    }

    private fun samples() = played.flatMap { it.second }
    private val end get() = played.last().first + BLOCK

    @Test
    fun blocksFollowWithoutAGap() {
        schedule.start(Count())
        repeat(100) {
            schedule.pump()
            assertTrue(end in now + AHEAD until now + AHEAD + BLOCK, "supplied at $now")
            now += 2400 + it % 3
        }
        played.zipWithNext { a, b -> assertEquals(a.first + BLOCK, b.first) }
        assertEquals(List(samples().size) { (it % 1000 + 1).toShort() }, samples())
    }

    /** As before the player's first click, until which a browser keeps its sound back. */
    @Test
    fun aClockThatStandsStillGetsNoMore() {
        schedule.start(Count())
        schedule.pump()
        assertEquals(LEAD.toLong(), played[0].first, "not at once: the clock may start before it arrives")
        val first = played.size
        repeat(10) { schedule.pump() }
        assertEquals(first, played.size)
    }

    @Test
    fun aLateCallGoesOnWithoutLosingSound() {
        schedule.start(Count())
        schedule.pump()
        val before = played.size
        now = 3L * AHEAD
        schedule.pump()
        assertEquals(now + LEAD, played[before].first)
        assertEquals(List(samples().size) { (it % 1000 + 1).toShort() }, samples())
    }

    @Test
    fun nothingIsSentWhileNothingPlays() {
        schedule.pump()
        assertEquals(0, played.size)
        schedule.start(Count(length = 100))
        schedule.pump()
        assertEquals(1, played.size, "a short song")
        schedule.setPaused(true)
        schedule.start(Count())
        schedule.pump()
        assertEquals(1, played.size, "paused")
        schedule.setPaused(false)
        schedule.close()
        schedule.pump()
        assertEquals(1, played.size, "closed")
    }

    @Test
    fun aPauseIsSilentAfterWhatTheDeviceHas() {
        schedule.start(Count())
        schedule.pump()
        schedule.setPaused(true)
        repeat(5) { now += 2400; schedule.pump() }
        assertEquals(0, samples().last())
        val paused = played.size
        now += 100_000
        schedule.pump()
        assertEquals(paused, played.size)
        schedule.setPaused(false)
        schedule.pump()
        assertTrue(played.size > paused && played[paused].first == now + LEAD)
    }
}
