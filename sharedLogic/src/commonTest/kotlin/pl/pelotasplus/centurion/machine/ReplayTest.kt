package pl.pelotasplus.centurion.machine

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.boot.boot
import pl.pelotasplus.centurion.input.GameAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ReplayTest {
    private fun machine() = GameMachine(SyntheticBoot.ds().also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }, SyntheticBoot.assets())

    @Test
    fun twoRunsSameSnapshot() {
        val log = listOf(
            5L to GameAction.PointerMove(40, 30),
            10L to GameAction.Char('a'.code),
            11L to GameAction.Char('b'.code),
            12L to GameAction.Confirm,
            150L to GameAction.PointerMove(200, 120),
            150L to GameAction.PointerMove(210, 125),
            300L to GameAction.Skip,
        )
        val a = runReplay(::machine, { boot(it) }, log, 400).snapshot()
        val b = runReplay(::machine, { boot(it) }, log, 400).snapshot()
        assertEquals(a, b)
        assertNotEquals(a, runReplay(::machine, { boot(it) }, log.filter { it.first !in 10L..12L }, 400).snapshot()) // the keys matter
    }

    @Test
    fun Q_INPUT_04_tapNeverDropped() {
        val m = machine()
        m.post(GameAction.PointerMove(160, 150))
        m.post(GameAction.PointerButton(1, true))
        m.post(GameAction.PointerButton(1, false))
        m.tick()
        assertEquals(1, m.mouse.buttons)
        m.tick()
        assertEquals(0, m.mouse.buttons)
    }
}
