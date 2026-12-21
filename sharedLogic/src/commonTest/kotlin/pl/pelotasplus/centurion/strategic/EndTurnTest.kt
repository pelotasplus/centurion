package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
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

    /**
     * Event 0 (`1EB9..`), the listing's proven vector (THE STORM, `captures/slice6/storm`): RNG 8FC3/2DC7 at `1EB9`
     * → rand(100) 4, rand(19) 0, rand(10) 9: pct 10 + 9 = 19 (event 1's pct ≤ 9); fleet I 30/20/12 at 33, no legion →
     * 25/17/10 and "…The navy is caught at sea!  10 ships are lost.". `0F02[0]` (listing: rep 1, 0, 0) pays nothing.
     */
    @Test
    fun stormAtSea() {
        val (m, s, turn) = stormPose(30, 20, 12)
        m.drive(clicks = 1) { turn.run { event(0) } }
        assertEquals(listOf(25, 17, 10), (0 until 3).map { s.ships(0, it) })
        val text = "Storms rage across Mare Nostrum!!  The\nnavy is caught at sea!  10 ships are lost."
        assertEquals(text, m.ds.cstr(MESSAGE))
        assertEquals(0xFFFF, m.ds.u16(EVENTS_DONE))
        assertEquals(listOf("event 0"), turn.trace)
        assertEquals(listOf(100, 50), listOf(s.treasury, s.prestige))
    }

    /** Event 0 sinking nothing (fleet I's own 4/3/4: n·19/100 rounds to 0): no box, no trace, nothing paid; `EDC[0]` still FFFF. */
    @Test
    fun stormAtSeaNothingLost() {
        val (m, s, turn) = stormPose(4, 3, 4)
        m.ds.w8(EVENT_TABLE + 2, 0x23) // not the listing's 0: proves applyEvent is skipped
        m.drive(clicks = 0) { turn.run { event(0) } }
        assertEquals(listOf(4, 3, 4), (0 until 3).map { s.ships(0, it) })
        assertEquals(0xFFFF, m.ds.u16(EVENTS_DONE))
        assertEquals(emptyList(), turn.trace)
        assertEquals(listOf(100, 50), listOf(s.treasury, s.prestige))
    }

    private fun stormPose(vararg ships: Int): Triple<pl.pelotasplus.centurion.machine.GameMachine, GameState, EndTurn> {
        val m = SyntheticMap.machine()
        val ds = m.ds
        val s = GameState(ds)
        listOf("Storms rage across Mare Nostrum!!  The\nnavy ", " ships are lost.", "is caught at sea!  ", "rides at anchor but ")
            .forEachIndexed { i, t ->
                ds.w16(0x0F3C + 2 * i, STORM_TEXTS + 0x40 * i)
                ds.strcpy(STORM_TEXTS + 0x40 * i, t)
            }
        ds.w8(EVENT_TABLE, 1)
        ds.w16(EVENTS_DONE, 0)
        SyntheticMap.fleet(ds, 0, 33)
        s.setFleetLegion(0, NONE)
        ships.forEachIndexed { t, n -> s.setShips(0, t, n) }
        s.treasury = 100
        s.prestige = 50
        m.rng.seed(0x8FC3, 0x2DC7)
        return Triple(m, s, EndTurn(m, RecordingHooks()))
    }

    private companion object {
        const val STORM_TEXTS = 0x7600
    }
}
