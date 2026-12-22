package pl.pelotasplus.centurion.race

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.input.ActionInjector
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.PcKeyboard
import pl.pelotasplus.centurion.input.ScanCodes
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.state.DsImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Q-RACE-06 input plumbing: relative pointer movement for hosts that cannot warp the OS cursor. */
class PointerDeltaTest {
    private fun ds() = SyntheticBoot.ds().also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }

    private fun DsImage.range(minX: Int, minY: Int, maxX: Int, maxY: Int) {
        w16(0xBC, minX); w16(0xBE, minY); w16(0xC0, maxX); w16(0xC2, maxY)
    }

    private fun machine(relative: Boolean = true) = GameMachine(ds().apply { range(0, 0, 319, 199) }, SyntheticBoot.assets())
        .apply { mouse.setPosition(160, 100); relativePointer = relative }

    private fun MouseDriver.at() = x to y

    @Test
    fun hostDeltaMovesFromTheCurrentPosition() {
        val m = MouseDriver(ds().apply { range(0, 0, 319, 199) })
        m.setPosition(160, 100)
        m.hostDelta(-4, 7)
        m.hostDelta(-4, 7)
        assertEquals(152 to 114, m.at())
    }

    @Test
    fun hostDeltaClampsToTheDsRange() {
        val m = MouseDriver(ds().apply { range(20, 30, 300, 180) })
        m.setPosition(160, 100)
        m.hostDelta(500, 500)
        assertEquals(300 to 180, m.at())
        m.hostDelta(-500, -500)
        assertEquals(20 to 30, m.at())
    }

    @Test
    fun hostDeltaReachesDsOnlyOnPoll() {
        val ds = ds().apply { range(0, 0, 319, 199) }
        val m = MouseDriver(ds)
        m.setPosition(160, 100)
        m.hostDelta(-4, 3)
        assertEquals(160 to 100, ds.u16(0xB6) to ds.u16(0xB8))
        m.poll()
        assertEquals(156 to 103, ds.u16(0xB6) to ds.u16(0xB8))
    }

    @Test
    fun injectorRoutesPointerDeltaToTheMouse() {
        val ds = ds().apply { range(0, 0, 319, 199) }
        val mouse = MouseDriver(ds).apply { setPosition(160, 100) }
        ActionInjector(PcKeyboard(ds), mouse).apply(GameAction.PointerDelta(5, -6))
        assertEquals(165 to 94, mouse.at())
    }

    @Test
    fun relativePointerIsOffByDefaultAndDeltasAreIgnored() {
        val m = machine(relative = false)
        assertFalse(GameMachine(ds(), SyntheticBoot.assets()).relativePointer)
        m.post(GameAction.PointerDelta(9, 9))
        m.tick()
        assertEquals(160 to 100, m.mouse.at())
        m.post(GameAction.PointerDelta(9, 9))
        m.relativePointer = true
        m.tick()
        assertEquals(160 to 100, m.mouse.at())
    }

    @Test
    fun ignoredDeltaLeavesAPendingMoveAlone() {
        val m = machine(relative = false)
        m.post(GameAction.PointerMove(50, 60))
        m.post(GameAction.PointerDelta(9, 9))
        m.tick()
        assertEquals(50 to 60, m.mouse.at())
    }

    @Test
    fun switchingRelativePointerOffDropsThePendingDelta() {
        val m = machine()
        m.post(GameAction.PointerDelta(9, 9))
        m.relativePointer = false
        m.relativePointer = true
        m.tick()
        assertEquals(160 to 100, m.mouse.at())
    }

    @Test
    fun switchingRelativePointerOffKeepsPendingMoveAndReleases() {
        val m = machine()
        m.keyboard.press(ScanCodes.KP4_LEFT, 0, 0)
        m.post(GameAction.PointerMove(50, 60))
        m.post(GameAction.Key(ScanCodes.KP4_LEFT, 0, pressed = false))
        m.relativePointer = false
        m.tick()
        assertEquals(50 to 60, m.mouse.at())
        assertEquals(0, m.ds.u8(0xA2))
    }

    /** What was typed on the track is not for the menu or box after it. */
    @Test
    fun switchingRelativePointerOffDropsKeysTypedAndQueued() {
        val presses = listOf(
            GameAction.Key(ScanCodes.of('d')!!, 'd'.code, pressed = true), GameAction.Direction(2, pressed = true),
            GameAction.Char('x'.code), GameAction.Hotkey('X'), GameAction.Confirm, GameAction.Skip, GameAction.Cancel, GameAction.Backspace,
        )
        for (a in presses) {
            val m = machine()
            m.post(a)
            m.tick()
            m.post(a)
            m.relativePointer = false
            m.tick()
            assertEquals(0, m.keyboard.pending(), "$a")
            m.post(GameAction.Confirm)
            m.tick()
            assertEquals(0x0D, m.keyboard.read(), "after $a")
        }
    }

    /** Off already: what is typed stays, so other screens are untouched. */
    @Test
    fun settingRelativePointerOffAgainKeepsKeys() {
        val m = machine(relative = false)
        m.post(GameAction.Char('x'.code))
        m.post(GameAction.Confirm)
        m.tick()
        m.relativePointer = false
        m.tick()
        assertEquals(listOf('x'.code, 0x0D), List(2) { m.keyboard.read() })
    }

    @Test
    fun settingRelativePointerOnAgainKeepsThePendingDelta() {
        val m = machine()
        m.post(GameAction.PointerDelta(9, 8))
        m.relativePointer = true
        m.tick()
        assertEquals(169 to 108, m.mouse.at())
    }

    @Test
    fun deltasInOneTickAreSummedBeforeClamping() {
        val m = machine()
        m.post(GameAction.PointerDelta(400, -400))
        m.post(GameAction.PointerDelta(-400, 400))
        m.tick()
        assertEquals(160 to 100, m.mouse.at())
        m.post(GameAction.PointerDelta(400, -400))
        m.post(GameAction.PointerDelta(-390, 395))
        m.tick()
        assertEquals(170 to 95, m.mouse.at())
    }

    @Test
    fun aDeltaIsAppliedOnce() {
        val m = machine()
        m.post(GameAction.PointerDelta(3, 5))
        m.tick(); m.tick()
        assertEquals(163 to 105, m.mouse.at())
    }

    @Test
    fun aVerticalOnlyDeltaIsApplied() {
        val m = machine()
        m.post(GameAction.PointerDelta(0, 5))
        m.tick()
        assertEquals(160 to 105, m.mouse.at())
    }

    @Test
    fun moveDropsEarlierDeltasAndLaterOnesAddToIt() {
        val m = machine()
        m.post(GameAction.PointerDelta(70, 70))
        m.post(GameAction.PointerMove(50, 60))
        m.tick()
        assertEquals(50 to 60, m.mouse.at())
        m.post(GameAction.PointerDelta(70, 70))
        m.post(GameAction.PointerMove(80, 90))
        m.post(GameAction.PointerDelta(-3, 2))
        m.tick()
        assertEquals(77 to 92, m.mouse.at())
    }

    /** (54, 65) needs the move before the delta; the press lands in the same tick, its release in the next. */
    @Test
    fun tickAppliesMoveThenDeltaThenOneEvent() {
        val m = machine()
        val seen = mutableListOf<List<Int>>()
        m.start {
            repeat(2) {
                nextTick()
                m.mouse.poll()
                seen += listOf(m.ds.u16(0xB2), m.ds.u16(0xB6), m.ds.u16(0xB8))
            }
        }
        m.post(GameAction.PointerButton(1, true))
        m.post(GameAction.PointerButton(1, false))
        m.post(GameAction.PointerMove(50, 60))
        m.post(GameAction.PointerDelta(4, 5))
        m.tick(); m.tick()
        assertEquals(listOf(listOf(1, 54, 65), listOf(0, 54, 65)), seen)
    }

    /** `ov4:CF3F` recentres past x = 300; a small move left must then read as left. */
    @Test
    fun qRace06DeltaCountsFromTheGamesRecentre() {
        val m = machine()
        val seen = mutableListOf<Int>()
        m.start {
            while (true) {
                nextTick()
                m.mouse.poll()
                seen += m.ds.u16(0xB6)
                if (m.ds.u16(0xB6) > 300) m.mouse.setPosition(160, 100)
            }
        }
        m.post(GameAction.PointerDelta(145, 0))
        m.tick()
        m.post(GameAction.PointerDelta(-4, 0))
        m.tick()
        assertEquals(listOf(305, 156), seen)
    }

    @Test
    fun clearPendingPointerDeltaDropsOnlyTheDelta() {
        val m = machine()
        m.post(GameAction.PointerMove(50, 60))
        m.post(GameAction.PointerDelta(9, 9))
        m.clearPendingPointerDelta()
        m.tick()
        assertEquals(50 to 60, m.mouse.at())
        m.post(GameAction.PointerDelta(2, 3))
        m.tick()
        assertEquals(52 to 63, m.mouse.at())
    }
}
