@file:Suppress("DEPRECATION")

package pl.pelotasplus.centurion.timing

import pl.pelotasplus.centurion.input.GameAction
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SchedulerTest {
    // --- VirtualClock ---

    @Test
    fun clock100msIs7Ticks() {
        val c = VirtualClock(maxTicksPerFrame = 7)
        assertEquals(7, c.advanceMillis(100))
        assertEquals(7L, c.tick)
    }

    @Test
    fun clockDefaultCapAppliesTo100ms() {
        assertEquals(5, VirtualClock().advanceMillis(100))
    }

    @Test
    fun clockCapsAndDiscardsBacklog() {
        val c = VirtualClock(maxTicksPerFrame = 5)
        assertEquals(5, c.advanceMillis(1000))
        assertEquals(0, c.advanceMillis(0))
        assertEquals(0, c.advanceMillis(1)) // backlog dropped, not carried
        assertEquals(5L, c.tick)
    }

    @Test
    fun clockSurvivesLongMaxMillis() {
        val c = VirtualClock(maxTicksPerFrame = 5)
        assertEquals(5, c.advanceMillis(Long.MAX_VALUE))
        assertEquals(0, c.advanceMillis(1))
    }

    @Test
    fun clockExactCapKeepsRemainder() {
        val c = VirtualClock(maxTicksPerFrame = 7)
        assertEquals(7, c.advanceMillis(100)) // 7.28 -> not over cap, 0.28 carried
        assertEquals(1, c.advanceMillis(10)) // 0.28 + 0.73
    }

    @Test
    fun clockRejectsOverflowingDenominator() {
        assertFailsWith<IllegalArgumentException> { VirtualClock(denominator = Long.MAX_VALUE / 1000 + 1) }
    }

    @Test
    fun clockRemainderAccumulates() {
        val c = VirtualClock(maxTicksPerFrame = 1000)
        var sum = 0
        repeat(1000) { sum += c.advanceMillis(1) }
        // 1000 ms = 72.83 ticks -> 72 whole, remainder carried
        assertEquals(72, sum)
        assertEquals(1, c.advanceMillis(3)) // 0.83 + 0.218 > 1
        assertEquals(73L, c.tick)
    }

    @Test
    fun clockOneMsAloneIsZero() {
        assertEquals(0, VirtualClock().advanceMillis(1))
    }

    @Test
    fun clockPausedReturnsZeroAndKeepsAccumulator() {
        val c = VirtualClock()
        assertEquals(0, c.advanceMillis(10)) // 0.728 ticks pending
        c.paused(true)
        assertEquals(0, c.advanceMillis(1000))
        c.paused(false)
        assertEquals(1, c.advanceMillis(5)) // 0.728 + 0.364
        assertEquals(1L, c.tick)
    }

    @Test
    fun clockNegativeIsZero() {
        val c = VirtualClock(maxTicksPerFrame = 10)
        assertEquals(0, c.advanceMillis(-500))
        assertEquals(7, c.advanceMillis(100))
    }

    // --- GameScheduler ---

    @Test
    fun actionInputRoundTrips() {
        val s = GameScheduler()
        var got: GameInput? = null
        s.start { got = awaitInput() }
        s.submit(GameInput.Action(GameAction.Confirm))
        assertEquals(GameInput.Action(GameAction.Confirm), got)
        assertTrue(s.isFinished)
    }

    @Test
    fun scriptRunsWaitsAndConsumesInput() {
        val log = mutableListOf<String>()
        val s = GameScheduler()
        var got: GameInput? = null
        s.start {
            log += "A"
            waitTicks(2)
            log += "B"
            got = awaitInput()
            log += "C"
        }
        assertEquals(listOf("A"), log)
        s.tick(1)
        assertEquals(listOf("A"), log)
        s.tick(1)
        assertEquals(listOf("A", "B"), log)
        assertTrue(s.isWaitingForInput())
        assertFalse(s.isFinished)
        s.submit(GameInput.Key(1))
        assertEquals(listOf("A", "B", "C"), log)
        assertEquals(GameInput.Key(1), got)
        assertTrue(s.isFinished)
        assertFalse(s.isWaitingForInput())
        assertEquals(2L, s.currentTick)
    }

    @Test
    fun waitTicksZeroDoesNotSuspend() {
        val log = mutableListOf<String>()
        val s = GameScheduler()
        s.start {
            waitTicks(0)
            waitTicks(-3)
            log += "done"
        }
        assertEquals(listOf("done"), log)
        assertTrue(s.isFinished)
    }

    @Test
    fun waitTicksZeroOutsideScriptThrows() {
        val s = GameScheduler()
        var result: Result<Unit>? = null
        suspend { s.waitTicks(0) }.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
        assertIs<IllegalStateException>(result?.exceptionOrNull())
    }

    @Test
    fun negativeTickThrows() {
        assertFailsWith<IllegalArgumentException> { GameScheduler().tick(-1) }
    }

    @Test
    fun multiTickAbortsOnScriptFailure() {
        val s = GameScheduler()
        s.start {
            waitTicks(1)
            error("boom")
        }
        assertFailsWith<IllegalStateException> { s.tick(5) }
        assertEquals(1L, s.currentTick)
    }

    @Test
    fun multiTickCallResumesChainedWaits() {
        val log = mutableListOf<Long>()
        val s = GameScheduler()
        s.start {
            waitTicks(1); log += currentTick
            waitTicks(1); log += currentTick
            waitTicks(3); log += currentTick
        }
        s.tick(2)
        assertEquals(listOf(1L, 2L), log)
        s.tick(2)
        assertEquals(listOf(1L, 2L), log)
        s.tick(1)
        assertEquals(listOf(1L, 2L, 5L), log)
        assertTrue(s.isFinished)
    }

    @Test
    fun ticksAfterFinishStillAdvance() {
        val s = GameScheduler()
        s.start { waitTicks(1) }
        s.tick(3)
        assertTrue(s.isFinished)
        assertEquals(3L, s.currentTick)
    }

    @Test
    fun inputSubmittedBeforeAwaitIsQueuedFifo() {
        val got = mutableListOf<GameInput>()
        val s = GameScheduler()
        s.submit(GameInput.Key(1)) // before start
        s.start {
            waitTicks(1)
            repeat(3) { got += awaitInput() }
        }
        s.submit(GameInput.Key(2)) // while waiting on ticks
        assertTrue(got.isEmpty())
        s.tick()
        assertEquals(listOf<GameInput>(GameInput.Key(1), GameInput.Key(2)), got)
        assertTrue(s.isWaitingForInput())
        s.submit(GameInput.Key(3))
        assertEquals(listOf<GameInput>(GameInput.Key(1), GameInput.Key(2), GameInput.Key(3)), got)
        assertTrue(s.isFinished)
    }

    @Test
    fun ticksDoNotResumeInputWaiter() {
        val s = GameScheduler()
        s.start { awaitInput() }
        s.tick(10)
        assertTrue(s.isWaitingForInput())
        assertFalse(s.isFinished)
    }

    @Test
    fun submitAfterFinishedIsIgnored() {
        val s = GameScheduler()
        s.start { }
        assertTrue(s.isFinished)
        s.submit(GameInput.Key(9))
        assertTrue(s.isFinished)
    }

    @Test
    fun startTwiceThrows() {
        val s = GameScheduler()
        s.start { waitTicks(1) }
        assertFailsWith<IllegalStateException> { s.start { } }
    }

    @Test
    fun throwingScriptRethrowsFromTick() {
        val s = GameScheduler()
        s.start {
            waitTicks(1)
            error("boom")
        }
        val e = assertFailsWith<IllegalStateException> { s.tick() }
        assertEquals("boom", e.message)
        assertTrue(s.isFinished)
        s.tick() // failure reported once
    }

    @Test
    fun throwingScriptRethrowsFromStartAndSubmit() {
        val s1 = GameScheduler()
        assertFailsWith<IllegalArgumentException> { s1.start { throw IllegalArgumentException("x") } }
        assertTrue(s1.isFinished)

        val s2 = GameScheduler()
        s2.start { awaitInput(); throw IllegalArgumentException("y") }
        assertFailsWith<IllegalArgumentException> { s2.submit(GameInput.Key(0)) }
        assertTrue(s2.isFinished)
    }

    @Test
    fun reentrantCallsFromScriptThrow() {
        val s = GameScheduler()
        val caught = mutableListOf<Throwable>()
        s.start {
            runCatching { tick() }.exceptionOrNull()?.let { caught += it }
            runCatching { submit(GameInput.Key(1)) }.exceptionOrNull()?.let { caught += it }
            waitTicks(1)
        }
        assertEquals(2, caught.size)
        assertTrue(caught.all { it is IllegalStateException })
        assertEquals(0L, s.currentTick)
        s.tick()
        assertTrue(s.isFinished)
    }

    @Test
    fun foreignSuspensionFailsLoudly() {
        val s = GameScheduler()
        var leaked: Continuation<Unit>? = null
        assertFailsWith<IllegalStateException> {
            s.start { suspendCoroutine<Unit> { leaked = it } }
        }
        assertTrue(s.isFinished)
        assertTrue(leaked != null)
    }

    @Test
    fun pausedClockDrivesNoSchedulerTicks() {
        val clock = VirtualClock(maxTicksPerFrame = 10)
        val s = GameScheduler()
        s.start { waitTicks(1) }
        clock.paused(true)
        s.tick(clock.advanceMillis(1000))
        assertFalse(s.isFinished)
        clock.paused(false)
        s.tick(clock.advanceMillis(100))
        assertTrue(s.isFinished)
        assertEquals(7L, s.currentTick)
    }
}
