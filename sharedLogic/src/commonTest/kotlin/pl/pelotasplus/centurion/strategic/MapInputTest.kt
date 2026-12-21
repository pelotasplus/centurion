package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.boot.waitKey
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.ScanCodes
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.timing.GameScheduler
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame

class MapInputTest {
    private fun machine(noMouse: Boolean = false) = GameMachine(
        SyntheticBoot.ds().also { MainStartup.apply(it, BootOptions(biosTicks = 4, noMouse = noMouse)) },
        SyntheticBoot.assets(),
    )

    private class Run { var event: MapEvent? = null; var at = -1L; var b2After = -1 }

    /** Starts `waitInput` at tick 0; after it returns, one more poll records `DS:00B2`. */
    private fun waitInput(m: GameMachine): Run {
        val r = Run()
        m.start {
            r.event = waitInput(m)
            r.at = m.ticks
            m.mouse.poll()
            r.b2After = m.ds.u16(MouseDriver.BUTTONS)
        }
        return r
    }

    @Test
    fun leftClickReturnsLeft() {
        val m = machine()
        val r = waitInput(m)
        m.post(GameAction.PointerButton(1, true))
        m.tick(); m.tick()
        assertEquals(MapEvent.Left, r.event)
        assertEquals(0, m.ds.u8(C07F))
    }

    @Test
    fun rightClickReturnsRight() {
        val m = machine()
        val r = waitInput(m)
        m.post(GameAction.PointerButton(2, true))
        m.tick(); m.tick()
        assertEquals(MapEvent.Right, r.event)
    }

    @Test
    fun middleOnlyReturnsKeyWithZero() {
        // 35BF..35DA: C07F = 0, neither bit 0 nor bit 1 -> al = 0.
        val m = machine()
        m.ds.w8(C07F, 0x55)
        val r = waitInput(m)
        m.post(GameAction.PointerButton(3, true))
        m.tick(); m.tick()
        assertEquals(MapEvent.Key, r.event)
        assertEquals(0, m.ds.u8(C07F))
    }

    @Test
    fun keyStoresC07F() {
        val m = machine()
        val r = waitInput(m)
        m.post(GameAction.Char('e'.code))
        m.tick()
        assertEquals(MapEvent.Key, r.event)
        assertEquals(0x65, m.ds.u8(C07F))
    }

    @Test
    fun waitReleaseBlocksWhileHeld() {
        val m = machine()
        var started = -1L
        var returned = -1L
        m.post(GameAction.PointerButton(1, true))
        m.start {
            nextTickAndPoll(m)
            started = m.ticks
            waitRelease(m)
            returned = m.ticks
        }
        m.tick() // press applied, B2 = 1
        m.tick(); m.tick() // held for the polls at started+0..2
        m.post(GameAction.PointerButton(1, false))
        m.tick() // release applied at started+3
        assertEquals(-1L, returned)
        m.tick()
        assertEquals(started + 4, returned)
    }

    @Test
    fun waitClickWaitsReleaseThenClickThenRelease() {
        val m = machine()
        var done = -1L
        m.start { waitClick(m); done = m.ticks }
        m.post(GameAction.PointerButton(1, true)) // tick 1
        m.post(GameAction.PointerButton(1, false)) // tick 2
        repeat(3) { m.tick() }
        assertEquals(3L, done)
    }

    @Test
    fun Q_INPUT_04() {
        // Press and release posted in one host frame: down on tick 1, up on tick 2; 359B still sees the press.
        val m = machine()
        val r = waitInput(m)
        m.post(GameAction.PointerButton(1, true)); m.post(GameAction.PointerButton(1, false))
        m.tick(); m.tick()
        assertEquals(MapEvent.Left, r.event)
    }

    @Test
    fun Q_INPUT_02_noMouse_spaceIsLeftAndNextPollClearsIt() {
        val m = machine(noMouse = true)
        val r = waitInput(m)
        m.post(GameAction.Char(' '.code))
        m.tick(); m.tick()
        assertEquals(MapEvent.Left, r.event)
        assertEquals(0, m.ds.u8(C07F))
        assertEquals(0, r.b2After)
    }

    @Test
    fun Q_INPUT_02_noMouse_insertIsLeft() {
        // 03AA maps Insert to 0x10; 363F: B2 = 1.
        val m = machine(noMouse = true)
        val r = waitInput(m)
        m.post(GameAction.Key(0x52, 0, true)); m.post(GameAction.Key(0x52, 0, false))
        m.tick(); m.tick()
        assertEquals(MapEvent.Left, r.event)
    }

    @Test
    fun Q_INPUT_02_noMouse_enterAndPlusAreRight() {
        for (a in listOf(GameAction.Confirm, GameAction.Char('+'.code))) {
            val m = machine(noMouse = true)
            val r = waitInput(m)
            m.post(a)
            m.tick(); m.tick()
            assertEquals(MapEvent.Right, r.event, a.toString())
            assertEquals(0, r.b2After)
        }
    }

    @Test
    fun Q_INPUT_02_noMouse() {
        // quirks.md Q-INPUT-02: from (125,114) hold Right 4 ticks -> x 141 (2 steps of 8).
        val m = pointerAt(125, 114)
        waitInput(m)
        m.post(GameAction.Direction(1, true))
        repeat(4) { m.tick() }
        assertEquals(141 to 114, m.ds.u16(B6) to m.ds.u16(B8))
    }

    @Test
    fun Q_INPUT_02_noMouse_ctrlStepsOnePixel() {
        // 3661: A4 & 0x14 (Ctrl or Scroll Lock) -> 1 px.
        val m = pointerAt(125, 114)
        waitInput(m)
        m.post(GameAction.Key(ScanCodes.KP6_RIGHT, 0, true, biosFlags = 0x04))
        repeat(4) { m.tick() }
        assertEquals(127 to 114, m.ds.u16(B6) to m.ds.u16(B8))
    }

    @Test
    fun Q_INPUT_02_noMouse_upLeftSteps() {
        // 366D: bit 8 negates the y step, bit 2 the x step.
        val m = pointerAt(125, 114)
        waitInput(m)
        m.post(GameAction.Direction(8, true)); m.post(GameAction.Direction(2, true))
        repeat(3) { m.tick() } // up from tick 1, left from tick 2; one step at tick 2
        assertEquals(117 to 106, m.ds.u16(B6) to m.ds.u16(B8))
    }

    @Test
    fun Q_INPUT_02_noMouse_xClampedAt0x137() {
        // 36B3: x <= DS:00C0, set to 0x137 by 494A.
        val m = pointerAt(0x130, 114)
        waitInput(m)
        m.post(GameAction.Direction(1, true))
        repeat(4) { m.tick() }
        assertEquals(0x137, m.ds.u16(B6))
    }

    @Test
    fun Q_INPUT_02_noMouse_yClampedAtTop() {
        // 3699: y >= DS:00BE (0).
        val m = pointerAt(125, 3)
        waitInput(m)
        m.post(GameAction.Direction(8, true))
        repeat(2) { m.tick() }
        assertEquals(0, m.ds.u16(B8))
    }

    @Test
    fun Q_INPUT_02_noMouse_tapAfterReleaseStepsOnce() {
        // 36D6: A5 == 0 (first make after a break: 0xFE + 1 + 1) -> A2 ^= A3 drops the key after one step.
        val m = pointerAt(125, 114)
        waitInput(m)
        m.post(GameAction.Direction(1, true)); m.post(GameAction.Direction(1, false)) // A5 = 1, then 0xFF
        m.post(GameAction.Direction(1, true)) // A5 = 0
        repeat(8) { m.tick() }
        assertEquals(133, m.ds.u16(B6))
        assertEquals(0, m.ds.u8(0xA2))
    }

    @Test
    fun mouseKeyWithDriverReturnsKeyAndLeavesPointer() {
        // 3616: DS:00BA != 0 -> return the key, no click, no keypad move.
        val m = machine()
        m.post(GameAction.Confirm)
        m.tick()
        assertEquals(0x0D, m.mouseKey())
        assertEquals(0, m.ds.u16(MouseDriver.BUTTONS))
    }

    @Test
    fun oneIterationPerTick() {
        val m = machine()
        val r = waitInput(m)
        repeat(4) { m.tick() }
        m.post(GameAction.PointerMove(200, 50))
        m.tick()
        assertEquals(200 to 50, m.ds.u16(B6) to m.ds.u16(B8))
        repeat(5) { m.tick() }
        assertEquals(10L, m.ticks)
        assertEquals(10L, m.scheduler.currentTick)
        assertNull(r.event)
        assertFalse(m.scheduler.isFinished)
    }

    /** Starts `pause(m, n)` at tick 0; the tick it returned at, or -1. */
    private fun pause(m: GameMachine, n: Int): () -> Long {
        var at = -1L
        m.start { pause(m, n); at = m.ticks }
        return { at }
    }

    private fun GameMachine.tickTo(t: Long) { while (ticks < t) tick() }

    @Test
    fun pauseRunsOut() {
        val m = machine()
        val at = pause(m, 72)
        m.tickTo(71)
        assertEquals(-1L, at())
        m.tick()
        assertEquals(72L, at())
        val z = machine()
        assertEquals(0L, pause(z, 0)())
    }

    @Test
    fun pauseClickEnds() {
        val m = machine()
        val at = pause(m, 72)
        m.tickTo(9)
        m.post(GameAction.PointerButton(1, true))
        m.tick()
        assertEquals(10L, at())
    }

    @Test
    fun Q_NEGO_05_pauseEatsKey() {
        val m = machine()
        val at = pause(m, 72)
        m.tickTo(4)
        m.post(GameAction.Char('d'.code))
        m.tick()
        assertEquals(5L, at())
        assertEquals(0, m.keyboard.pending())
    }

    @Test
    fun Q_NEGO_05_noMouseSpace() {
        // 363F sets B2 = 1 and returns 0; the next pass's 0644 clears B2 before 0162 tests it.
        val m = machine(noMouse = true)
        val at = pause(m, 72)
        m.tickTo(4)
        m.post(GameAction.Char(' '.code))
        m.tickTo(71)
        assertEquals(-1L, at())
        m.tick()
        assertEquals(72L, at())
        assertEquals(0, m.ds.u16(MouseDriver.BUTTONS))
    }

    @Test
    fun pcKeyboardFlushClearsBufferedKeys() {
        val m = machine()
        m.keyboard.press(ScanCodes.A, 'a'.code, 0)
        m.keyboard.press(ScanCodes.of('b')!!, 'b'.code, 0)
        assertEquals(2, m.keyboard.pending())
        m.keyboard.flush()
        assertEquals(0, m.keyboard.pending())
        assertEquals(0, m.keyboard.read())
    }

    @Test
    fun waitSinceMark0WaitsExactTicksAcrossHighWord() {
        val m = machine()
        m.ds.w16(0x42, 0xFFFA)
        m.ds.w16(0x44, 0x0000)
        m.timer.mark0()
        var doneNow = -1L
        m.start {
            waitSinceMark0(m, 12)
            doneNow = m.timer.now
        }
        repeat(11) { m.tick() }
        assertEquals(0x00010005L, m.timer.now)
        assertEquals(-1L, doneNow)
        m.tick()
        assertEquals(0x00010006L, m.timer.now)
        assertEquals(0x00010006L, doneNow)
    }

    @Test
    fun waitKeyConsumesFirstAsciiKey() {
        val m = machine()
        var got = -1
        var at = -1L
        m.start {
            got = waitKey(m)
            at = m.ticks
        }
        m.tick(); m.tick()
        assertEquals(-1, got)
        m.post(GameAction.Char('x'.code))
        m.tick()
        assertEquals('x'.code, got)
        assertEquals(3L, at)
        assertEquals(0, m.keyboard.pending())
    }

    @Test
    fun gfxPresentBackAndFinishBack() {
        val m = machine()
        m.gfx.targetBack()
        m.display.back.set(17, 23, 0x42)
        m.gfx.targetScreen()
        assertSame(m.display.screen, m.display.target)
        m.gfx.presentBack()
        assertEquals(0x42, m.display.screen.get(17, 23))
        assertSame(m.display.back, m.display.target)

        // Alter CLIP_RECT, then finishBack() switches target to screen and restores CLIP_RECT from SCREEN_CLIP.
        m.ds.w16(CLIP_RECT, 10); m.ds.w16(CLIP_RECT + 2, 20)
        m.ds.w16(CLIP_RECT + 4, 100); m.ds.w16(CLIP_RECT + 6, 80)
        m.gfx.finishBack()
        assertSame(m.display.screen, m.display.target)
        assertEquals(listOf(0, 0, 319, 199), List(4) { m.ds.s16(CLIP_RECT + 2 * it) })

        // Synthetic DS with 9ABA == 0 leaves CLIP_RECT untouched.
        m.ds.w16(0x9ABA, 0)
        m.ds.w16(CLIP_RECT, 5); m.ds.w16(CLIP_RECT + 2, 6)
        m.ds.w16(CLIP_RECT + 4, 7); m.ds.w16(CLIP_RECT + 6, 8)
        m.gfx.targetBack()
        m.gfx.finishBack()
        assertSame(m.display.screen, m.display.target)
        assertEquals(listOf(5, 6, 7, 8), List(4) { m.ds.s16(CLIP_RECT + 2 * it) })
    }

    private fun pointerAt(x: Int, y: Int) = machine(noMouse = true).apply {
        // 494A ranges.
        mouse.setRangeX(0, 0x137); mouse.setRangeY(0, 0xB9)
        mouse.setPosition(x, y)
        timer.mark0()
    }

    private suspend fun GameScheduler.nextTickAndPoll(m: GameMachine) {
        waitTicks(1)
        m.mouse.poll()
    }

    private companion object {
        const val C07F = 0xC07F
        const val B6 = MouseDriver.POS_X
        const val B8 = MouseDriver.POS_Y
    }
}
