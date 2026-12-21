package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.state.GameState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** End Turn `09BA` / revolt `0D13` on [SyntheticMap] with [RecordingHooks]. */
class EndTurnTest {
    /**
     * `0D84` `imul byte [unrest]` is signed: province 7 (status 2, unrest −10 = 0xF6, awe −100 = 0x9C, loyalty 1:
     * s8(0xF6 − 0x9C) = 90 > 1), manpower 1000, no legion there → `+04` = 20·(−10) + 1000 = 800 (unsigned 0xF6
     * would give 5920), `+06` 0, status 0, `+1B` FF; the "lost" box is dismissed with one click.
     */
    @Test
    fun revoltNativesSigned() {
        val m = SyntheticMap.machine()
        val s = GameState(m.ds)
        val p = 7
        s.setProvinceStatus(p, 2)
        s.setUnrest(p, 0xF6)
        m.ds.w8(GameState.PROVINCES + 32 * p + 0x11, 0x9C)
        s.setLoyalty(p, 1)
        s.setManpower(p, 1000)
        s.setNativeInfantry(p, 1234)
        s.setNativeCavalry(p, 55)
        repeat(LEGION_SLOTS) { s.setLegionLoc(it, NONE) }
        assertTrue(s.revoltDue(p))
        val hooks = RecordingHooks()
        val turn = EndTurn(m, hooks)
        var done = false
        m.start {
            with(turn) { revolt(p) }
            done = true
        }
        m.tick()
        var clicks = 0
        while (!done) {
            assertTrue(clicks++ < 3, "revolt stalled")
            m.post(GameAction.PointerMove(160, 100))
            m.post(GameAction.PointerButton(1, true))
            m.tick()
            m.post(GameAction.PointerButton(1, false))
            repeat(3) { m.tick() }
        }
        assertEquals(1, clicks)
        assertEquals(800, s.nativeInfantry(p))
        assertEquals(0, s.nativeCavalry(p))
        assertEquals(0, s.provinceStatus(p))
        assertEquals(0xFF, s.revolt(p))
        assertEquals(emptyList(), hooks.calls)
        assertEquals(listOf("revolt: province 7 lost"), turn.trace)
    }
}
