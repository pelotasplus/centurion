package pl.pelotasplus.centurion.ui

import androidx.compose.ui.input.key.Key
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.strategic.MapOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

class GameSessionTest {
    private fun session() = TestSessions.session(TestSessions::keypadDs)

    private val up = GameAction.Key(0x48, 0, pressed = true)
    private val a = GameAction.Key(0x1E, 0x61, pressed = true)

    @Test
    fun stallIsCappedAtFiveTicks() {
        val s = session()
        s.onFrame(0)
        s.onFrame(1000)
        assertEquals(5, s.machine.ticks)
        assertEquals(5, s.frameVersion)
    }

    @Test
    fun integerMillisDeltasDoNotDrift() {
        val s = session()
        for (ms in 0L..10_000L step 16) s.onFrame(ms)
        // 10 s at 1193182/16383 Hz.
        assertEquals(728, s.machine.ticks)
    }

    @Test
    fun helpOpenFreezesTicksAndDropsInput() {
        val s = session()
        s.setPaused(GameSession.Pause.HelpOpen, true)
        s.onFrame(0); s.onFrame(100)
        assertEquals(0, s.machine.ticks)
        s.hostKey(a)
        s.setPaused(GameSession.Pause.HelpOpen, false)
        s.onFrame(200); s.onFrame(214)
        assertTrue(s.machine.ticks > 0)
        assertEquals(0, s.machine.keyboard.pending())
    }

    @Test
    fun focusLossReleasesHeldKeys() {
        val s = session()
        s.hostKey(up)
        s.onFrame(0); s.onFrame(14)
        assertEquals(1, s.machine.ticks)
        assertEquals(8, s.machine.ds.u8(0xA2))
        s.setPaused(GameSession.Pause.FocusLost, true)
        s.onFrame(100)
        assertEquals(1, s.machine.ticks)
        s.setPaused(GameSession.Pause.FocusLost, false)
        s.onFrame(114); s.onFrame(128)
        assertEquals(2, s.machine.ticks)
        assertEquals(0, s.machine.ds.u8(0xA2))
    }

    @Test
    fun pausedWallTimeNeverCounts() {
        val s = session()
        s.onFrame(0); s.onFrame(14)
        assertEquals(1, s.machine.ticks)
        // Minimized: no frames while paused.
        s.setPaused(GameSession.Pause.FocusLost, true)
        s.setPaused(GameSession.Pause.FocusLost, false)
        s.onFrame(10_000)
        assertEquals(1, s.machine.ticks)
        s.onFrame(10_014)
        assertEquals(2, s.machine.ticks)
        // Frames running while paused: the last paused frame's gap is not counted either.
        // A gap above one tick (13.7 ms) would run a tick if the last paused frame were counted.
        s.setPaused(GameSession.Pause.UserPaused, true)
        s.onFrame(20_000)
        s.setPaused(GameSession.Pause.UserPaused, false)
        s.onFrame(20_020)
        assertEquals(2, s.machine.ticks)
        s.onFrame(20_034)
        assertEquals(3, s.machine.ticks)
    }

    @Test
    fun pauseHoldsUntilEveryReasonClears() {
        val s = session()
        s.setPaused(GameSession.Pause.HelpOpen, true)
        s.setPaused(GameSession.Pause.FocusLost, true)
        s.setPaused(GameSession.Pause.HelpOpen, false)
        assertTrue(s.paused)
        s.onFrame(0); s.onFrame(100)
        s.hostKey(a)
        assertEquals(0, s.machine.ticks)
        s.togglePaused(GameSession.Pause.UserPaused)
        s.setPaused(GameSession.Pause.FocusLost, false)
        assertEquals(setOf(GameSession.Pause.UserPaused), s.pauses)
        s.togglePaused(GameSession.Pause.UserPaused)
        assertFalse(s.paused)
        s.onFrame(200); s.onFrame(214)
        assertEquals(1, s.machine.ticks)
        assertEquals(0, s.machine.keyboard.pending())
    }

    @Test
    fun letterboxPressIsDroppedButReleaseDelivered() {
        val p = PointerButtons()
        assertEquals(emptyList(), p.update(1, inside = false))
        assertEquals(emptyList(), p.update(1, inside = true))
        assertEquals(listOf(GameAction.PointerButton(1, false)), p.update(0, inside = true))
        assertEquals(listOf(GameAction.PointerButton(2, true)), p.update(2, inside = true))
        assertEquals(listOf(GameAction.PointerButton(2, false)), p.update(0, inside = false))
    }

    @Test
    fun letterboxClickDoesNotSkipAttract() {
        val s = session()
        s.machine.context = InputContext.Attract
        val p = PointerButtons()
        p.update(1, inside = false).forEach(s::hostPointer)
        p.update(0, inside = false).forEach(s::hostPointer)
        s.onFrame(0); s.onFrame(14)
        assertEquals(0, s.machine.keyboard.pending())
    }

    @Test
    fun heldKeysReleaseOnePerTickAfterResume() {
        val s = session()
        s.hostKey(up)
        s.hostKey(GameAction.Key(0x4B, 0, pressed = true))
        s.onFrame(0); s.onFrame(14); s.onFrame(28)
        assertEquals(0x0A, s.machine.ds.u8(0xA2))
        s.setPaused(GameSession.Pause.FocusLost, true)
        s.setPaused(GameSession.Pause.FocusLost, false)
        s.onFrame(100); s.onFrame(114)
        assertEquals(0x02, s.machine.ds.u8(0xA2))
        s.onFrame(128)
        assertEquals(0x00, s.machine.ds.u8(0xA2))
    }

    @Test
    fun pointerButtonsMultiButtonTransitions() {
        val p = PointerButtons()
        assertEquals(listOf(GameAction.PointerButton(1, true), GameAction.PointerButton(2, true)), p.update(3, inside = true))
        assertEquals(listOf(GameAction.PointerButton(2, false)), p.update(1, inside = true))
        assertEquals(listOf(GameAction.PointerButton(1, false), GameAction.PointerButton(2, true)), p.update(2, inside = true))
    }

    @Test
    fun biosAsciiForModifiedKeys() {
        assertEquals(HostInput.Game(GameAction.Key(0x0F, 0, true, 0x02)), HostKeys.map(Key.Tab, 0, true, shift = true))
        assertEquals(HostInput.Game(GameAction.Key(0x39, 0x20, true, 0x04)), HostKeys.map(Key.Spacebar, ' '.code, true, ctrl = true))
        assertEquals(HostInput.Game(GameAction.Key(0x4F, 0, true, 0x28)), HostKeys.map(Key.NumPad1, '1'.code, true, alt = true))
        assertEquals(HostInput.Game(GameAction.Key(0x4F, 0, true, 0x24)), HostKeys.map(Key.NumPad1, '1'.code, true, ctrl = true))
        assertEquals(HostInput.Game(GameAction.Key(0x4E, 0, true, 0x08)), HostKeys.map(Key.NumPadAdd, '+'.code, true, alt = true))
    }

    @Test
    fun pointerButtonsClearedOnFocusLossPressAgain() {
        val p = PointerButtons()
        p.update(1, inside = true)
        // Release missed while unfocused.
        p.clear()
        assertEquals(listOf(GameAction.PointerButton(1, true)), p.update(1, inside = true))
    }

    @Test
    fun verticalLetterbox() {
        // 400x800 -> 400x300 image at y=250.
        val r = CanvasMapping.destRect(400f, 800f)
        assertEquals(0f, r.left); assertEquals(250f, r.top); assertEquals(400f, r.width); assertEquals(300f, r.height)
        assertEquals(0 to 0, CanvasMapping.toGame(0f, 250f, 400f, 800f))
        assertEquals(319 to 199, CanvasMapping.toGame(399.99f, 549.99f, 400f, 800f))
        assertNull(CanvasMapping.toGame(10f, 249.5f, 400f, 800f))
        assertNull(CanvasMapping.toGame(10f, 550f, 400f, 800f))
    }

    @Test
    fun shellKeyRepeatIgnored() {
        val f = KeyRepeatFilter()
        assertTrue(f.firstPress(Key.F1, true))
        assertFalse(f.firstPress(Key.F1, true))
        assertTrue(f.firstPress(Key.F2, true))
        assertFalse(f.firstPress(Key.F1, false))
        assertTrue(f.firstPress(Key.F1, true))
        f.clear()
        assertTrue(f.firstPress(Key.F2, true))
    }

    /** Held, a taken key repeats; if its release was lost, the next press comes later and counts. */
    @Test
    fun aTakenKeyIsForgottenWhenNoRepeatComes() {
        val clock = TestTimeSource()
        val f = KeyRepeatFilter(clock)
        assertTrue(f.firstPress(Key.F, true))
        f.take(Key.F)
        repeat(5) {
            clock += 2000.milliseconds // the slowest first repeat a system offers is a little shorter
            assertFalse(f.firstPress(Key.F, true))
            assertTrue(f.isTaken(Key.F))
        }
        clock += 3000.milliseconds
        assertTrue(f.firstPress(Key.F, true))
        assertFalse(f.isTaken(Key.F))

        // Other keys have no such limit.
        clock += 5000.milliseconds
        assertFalse(f.firstPress(Key.F, true))
    }

    @Test
    fun numpadNavigationKeysAreKeypadScans() {
        val cases = mapOf(
            Key.NumPadDirectionUp to 0x48, Key.NumPadDirectionDown to 0x50,
            Key.NumPadDirectionLeft to 0x4B, Key.NumPadDirectionRight to 0x4D,
            Key.NumPadMoveHome to 0x47, Key.NumPadMoveEnd to 0x4F,
            Key.NumPadPageUp to 0x49, Key.NumPadPageDown to 0x51,
            Key.NumPadInsert to 0x52, Key.NumPadDelete to 0x53,
        )
        for ((k, scan) in cases) assertEquals(HostInput.Game(GameAction.Key(scan, 0, true)), HostKeys.map(k, 0xFFFF, true), "$k")
    }

    @Test
    fun releasedKeyIsNotReleasedAgainOnPause() {
        val s = session()
        s.hostKey(up)
        s.hostKey(up.copy(pressed = false))
        s.setPaused(GameSession.Pause.UserPaused, true)
        s.setPaused(GameSession.Pause.UserPaused, false)
        s.onFrame(0); s.onFrame(1000)
        assertEquals(0, s.machine.ds.u8(0xA2))
        // press, release, nothing more: counter A5 went 1 then FE+1.
        assertEquals(0xFF, s.machine.ds.u8(0xA5))
    }

    @Test
    fun pointerPressSkipsInAttractAndIsReleasedOnPause() {
        val s = session()
        s.machine.context = InputContext.Attract
        s.hostPointer(GameAction.PointerMove(10, 20))
        s.hostPointer(GameAction.PointerButton(1, true))
        s.onFrame(0); s.onFrame(14)
        assertEquals(1, s.machine.mouse.buttons)
        assertEquals(0x0D, s.machine.keyboard.read())
        s.setPaused(GameSession.Pause.FocusLost, true)
        s.setPaused(GameSession.Pause.FocusLost, false)
        s.onFrame(28); s.onFrame(42)
        assertEquals(0, s.machine.mouse.buttons)
    }

    @Test
    fun canvasMappingCorners() {
        // 800x400 -> 533x400 image at x=133.
        val r = CanvasMapping.destRect(800f, 400f)
        assertEquals(133f, r.left); assertEquals(0f, r.top); assertEquals(533f, r.width); assertEquals(400f, r.height)
        assertEquals(0 to 0, CanvasMapping.toGame(r.left, r.top, 800f, 400f))
        assertEquals(319 to 199, CanvasMapping.toGame(r.right - 0.01f, r.bottom - 0.01f, 800f, 400f))
        assertNull(CanvasMapping.toGame(r.left - 0.5f, 10f, 800f, 400f))
        assertNull(CanvasMapping.toGame(r.right, 10f, 800f, 400f))
        assertNull(CanvasMapping.toGame(10f, 10f, 0f, 0f))
    }

    @Test
    fun hostKeysMapping() {
        assertEquals(HostInput.Game(GameAction.Key(0x48, 0, true)), HostKeys.map(Key.DirectionUp, 0, true))
        assertEquals(HostInput.Game(GameAction.Key(0x1E, 0x61, true)), HostKeys.map(Key.A, 'a'.code, true))
        assertEquals(HostInput.Game(GameAction.Key(0x1E, 0x41, true, 0x02)), HostKeys.map(Key.A, 'A'.code, true, shift = true))
        assertEquals(HostInput.Game(GameAction.Key(0x1E, 0x41, true, 0x40)), HostKeys.map(Key.A, 'A'.code, true))
        assertEquals(HostInput.Game(GameAction.Key(0x1F, 0x13, true, 0x04)), HostKeys.map(Key.S, 's'.code, true, ctrl = true))
        assertEquals(HostInput.Game(GameAction.Key(0x1F, 0, true, 0x08)), HostKeys.map(Key.S, 's'.code, true, alt = true))
        assertEquals(HostInput.Game(GameAction.Key(0x02, '!'.code, true, 0x02)), HostKeys.map(Key.One, 0, true, shift = true))
        assertEquals(HostInput.Game(GameAction.Key(0x1C, 0x0D, true)), HostKeys.map(Key.Enter, 0, true))
        assertEquals(HostInput.Game(GameAction.Key(0x01, 0x1B, true)), HostKeys.map(Key.Escape, 0, true))
        assertEquals(HostInput.Game(GameAction.Key(0x52, 0, true)), HostKeys.map(Key.Insert, 0, true))
        assertEquals(HostInput.Game(GameAction.Key(0x47, 0, true)), HostKeys.map(Key.MoveHome, 0, true))
        assertEquals(HostInput.Game(GameAction.Key(0x51, 0, true)), HostKeys.map(Key.PageDown, 0, true))
        assertEquals(HostInput.Game(GameAction.Key(0x4F, 0, true)), HostKeys.map(Key.NumPad1, 0, true))
        assertEquals(HostInput.Game(GameAction.Key(0x4F, '1'.code, true, 0x20)), HostKeys.map(Key.NumPad1, '1'.code, true))
        assertEquals(HostInput.Game(GameAction.Key(0x4C, 0, true)), HostKeys.map(Key.NumPad5, 0, true))
        assertEquals(HostInput.Game(GameAction.Key(0x4E, '+'.code, true)), HostKeys.map(Key.NumPadAdd, '+'.code, true))
        assertEquals(HostInput.Game(GameAction.Key(0x4A, '-'.code, true)), HostKeys.map(Key.NumPadSubtract, '-'.code, true))
        assertEquals(HostInput.Game(GameAction.Key(0x1E, 0, false)), HostKeys.map(Key.A, 0, false))
        assertEquals(HostInput.Shell(ShellAction.Help), HostKeys.map(Key.F1, 0, true))
        assertEquals(HostInput.Shell(ShellAction.Settings), HostKeys.map(Key.F2, 0, true))
        assertEquals(HostInput.Shell(ShellAction.Debug), HostKeys.map(Key.F12, 0, true))
        assertNull(HostKeys.map(Key.F1, 0, false))
    }

    @Test
    fun Q_EXIT_01_gameOverStopsTicks() {
        val fresh = session()
        assertNull(fresh.outcome)
        assertEquals(0, fresh.machine.ticks)
        val s = GameSession(
            LoadResult.Ready(emptyMap()),
            BootOptions(biosTicks = 4),
            machineFactory = { _, _ -> GameMachine(TestSessions.keypadDs(), TestSessions.assets) },
            script = { BootOutcome.GameOver(MapOutcome.Quit) },
        )
        assertEquals(BootOutcome.GameOver(MapOutcome.Quit), s.outcome)
        s.onFrame(0); s.onFrame(1000)
        assertEquals(0, s.machine.ticks)
    }

    private fun endingSession(ticks: Int) = GameSession(
        LoadResult.Ready(emptyMap()),
        BootOptions(biosTicks = 4),
        machineFactory = { _, _ -> GameMachine(TestSessions.keypadDs(), TestSessions.assets) },
        script = {
            repeat(ticks) { nextTick() }
            BootOutcome.GameOver(MapOutcome.Quit)
        },
    )

    @Test
    fun Q_EXIT_01_ticksStopMidFrameWhenTheScriptEnds() {
        val s = endingSession(2)
        s.hostKey(up)
        s.hostKey(up.copy(pressed = false))
        s.hostPointer(GameAction.PointerButton(1, true))
        // One frame worth 5 ticks; the script ends on the 2nd.
        s.onFrame(0); s.onFrame(1000)
        assertEquals(BootOutcome.GameOver(MapOutcome.Quit), s.outcome)
        assertEquals(2, s.machine.ticks)
        assertEquals(2, s.frameVersion)
        // The third queued event was never applied.
        assertEquals(0, s.machine.mouse.buttons)
    }

    @Test
    fun Q_EXIT_01_hostInputDroppedAfterGameOver() {
        val s = endingSession(0)
        assertEquals(BootOutcome.GameOver(MapOutcome.Quit), s.outcome)
        s.hostKey(a)
        s.hostPointer(GameAction.PointerButton(1, true))
        s.post(GameAction.Key(0x1C, 0x0D, pressed = true))
        s.setPaused(GameSession.Pause.FocusLost, true)
        assertTrue(s.machine.inputIdle)
    }

    @Test
    fun Q_INPUT_03_longPressRightClick() {
        val t = TouchPress()
        assertEquals(emptyList(), t.press(1000, inside = true))
        assertEquals(1500L, t.dueAt)
        assertEquals(emptyList(), t.poll(1499))
        assertEquals(listOf(GameAction.PointerButton(2, true), GameAction.PointerButton(2, false)), t.poll(1500))
        assertNull(t.dueAt)
        assertEquals(emptyList(), t.release(2000))
        // A 100 ms tap.
        t.press(3000, inside = true)
        assertEquals(listOf(GameAction.PointerButton(1, true), GameAction.PointerButton(1, false)), t.release(3100))
        // Held past 500 ms with no event in between: the release fires the right click.
        t.press(4000, inside = true)
        assertEquals(listOf(GameAction.PointerButton(2, true), GameAction.PointerButton(2, false)), t.release(4600))
    }

    @Test
    fun touchPressOutsideTheImageIsDropped() {
        val t = TouchPress()
        assertEquals(emptyList(), t.press(0, inside = false))
        assertNull(t.dueAt)
        assertEquals(emptyList(), t.release(100))
        assertEquals(emptyList(), t.release(900))
    }

    @Test
    fun rightClickToggleResetsAfterOneTap() {
        val t = TouchPress()
        t.rightNext = true
        t.press(0, inside = true)
        assertEquals(listOf(GameAction.PointerButton(2, true), GameAction.PointerButton(2, false)), t.release(100))
        assertFalse(t.rightNext)
        t.press(200, inside = true)
        assertEquals(listOf(GameAction.PointerButton(1, true), GameAction.PointerButton(1, false)), t.release(300))
    }

    @Test
    fun touchPressClearedOnPauseFiresNothing() {
        val t = TouchPress()
        t.press(0, inside = true)
        t.clear()
        assertNull(t.dueAt)
        assertEquals(emptyList(), t.poll(600))
        assertEquals(emptyList(), t.release(700))
    }

    @Test
    fun pointerMovesOnlyWhenTheGamePixelChanges() {
        val f = PointerMoves()
        assertEquals(GameAction.PointerMove(10, 20), f.update(10 to 20))
        assertNull(f.update(10 to 20))
        assertNull(f.update(null))
        assertEquals(GameAction.PointerMove(11, 20), f.update(11 to 20))
    }
}
