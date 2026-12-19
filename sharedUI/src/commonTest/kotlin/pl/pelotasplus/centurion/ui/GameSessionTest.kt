package pl.pelotasplus.centurion.ui

import androidx.compose.ui.input.key.Key
import pl.pelotasplus.centurion.boot.BootAssets
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.DsImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GameSessionTest {
    private val assets = object : BootAssets {
        private val pic = Picture(1, 1, 0, 0, 0, 0, ByteArray(1), true)
        override val cmap = ByteArray(750)
        override val places = ByteArray(66 * 20)
        override val romulus = pic
        override val title = pic
        override val world = pic
        override val mmenu = emptyList<Picture>()
        override val init = emptyList<Picture>()
        override val init2 = emptyList<Picture>()
    }

    /** DS with the shipped keypad table and mouse range only; an idle script. */
    private fun session(): GameSession = GameSession(
        LoadResult.Ready(emptyMap()),
        BootOptions(biosTicks = 4),
        machineFactory = { _, _ ->
            val ds = DsImage()
            listOf(0x0A, 0x08, 0x09, 0x04, 0x02, 0x80, 0x01, 0x01, 0x06, 0x04, 0x05).forEachIndexed { i, b -> ds.w8(0xA6 + i, b) }
            ds.w16(0xBA, 0xFFFF); ds.w16(0xC0, 0x13F); ds.w16(0xC2, 0xC7)
            GameMachine(ds, assets)
        },
        script = { while (true) nextTick() },
    )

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
        s.setPaused(GameSession.Pause.UserPaused, true)
        s.onFrame(20_000)
        s.setPaused(GameSession.Pause.UserPaused, false)
        s.onFrame(20_010); s.onFrame(20_024)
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
}
