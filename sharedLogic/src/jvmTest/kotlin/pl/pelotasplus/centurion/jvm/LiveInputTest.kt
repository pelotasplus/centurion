package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.ScanCodes
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** [GameMachine.live]: the player steers by held directions. */
class LiveInputTest {
    private fun machine() = GameMachine(
        SyntheticBoot.ds().also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }, SyntheticBoot.assets(),
    )

    @Test
    fun liveOffDropsQueuedPresses() {
        val presses = listOf(
            GameAction.Key(ScanCodes.of('d')!!, 'd'.code, pressed = true), GameAction.Direction(8, pressed = true),
            GameAction.Confirm, GameAction.Cancel, GameAction.PointerButton(1, pressed = true),
        )
        for (a in presses) {
            val m = machine()
            m.live = true
            m.post(GameAction.Direction(4, pressed = true))
            m.post(GameAction.PointerButton(2, pressed = true))
            m.post(GameAction.Char('x'.code))
            repeat(3) { m.tick() }
            assertEquals(listOf(4, 2), listOf(m.ds.u8(0xA2), m.mouse.buttons), "$a")
            m.post(a)
            m.post(GameAction.Direction(4, pressed = false))
            m.live = false
            assertEquals(0 to 0, m.keyboard.pending() to m.mouse.buttons, "$a: at once")
            repeat(3) { m.tick() }
            assertEquals(listOf(0, 0, 0), listOf(m.ds.u8(0xA2), m.keyboard.pending(), m.mouse.buttons), "$a: only the release is left")
            // What comes after it counts, also when it is switched off again.
            m.post(GameAction.Confirm)
            m.live = false
            m.tick()
            assertEquals(0x0D, m.keyboard.read(), "$a")
        }
    }

    @Test
    fun relativePointerSetsLive() {
        val m = machine()
        assertFalse(m.live)
        m.relativePointer = true
        assertTrue(m.live)
        m.relativePointer = false
        assertFalse(m.live)
        // The bout steers by keys alone.
        m.live = true
        assertFalse(m.relativePointer)
        val at = m.mouse.x to m.mouse.y
        m.post(GameAction.PointerDelta(9, 9))
        m.tick()
        assertEquals(at, m.mouse.x to m.mouse.y)
    }
}
