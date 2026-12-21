package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.NEGO_MENU
import pl.pelotasplus.centurion.strategic.NegoWait
import pl.pelotasplus.centurion.strategic.Parley
import pl.pelotasplus.centurion.strategic.banner
import pl.pelotasplus.centurion.strategic.moveLegion
import pl.pelotasplus.centurion.strategic.waitInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Negotiation replays against `tools/nego.py check` (plan 3e appendix A) and quirk tests. */
class NegoReplayTest {
    private fun vector(name: String) = NEGO_VECTORS.first { it.name == name }

    /** armenia1, armenia2, armenia3, band-drop: 0 problems, expected traces, outcomes and waits. */
    @Test
    fun talks() {
        for (name in listOf("armenia1", "armenia2", "armenia3", "band-drop")) {
            val v = vector(name)
            val r = replayNego(v) ?: return
            assertEquals(emptyList(), r.problems, name)
            val expectedWaits = listOf(NegoWait.Click) + List(v.choices.size) { NegoWait.Menu } +
                if (name == "armenia2") listOf(NegoWait.Click) else emptyList()
            assertEquals(expectedWaits, r.waits, "$name waits")
        }
    }

    /** refused-war, war-lost: 0 problems (incl. battle entry 0 bytes), landBattle(20,0,255) called. */
    @Test
    fun wars() {
        for (name in listOf("refused-war", "war-lost")) {
            val v = vector(name)
            val r = replayNego(v) ?: return
            assertEquals(emptyList(), r.problems, name)
            assertTrue("landBattle(20,0,255)" in r.hooks.calls, "$name calls: ${r.hooks.calls}")
            assertEquals(listOf(NegoWait.Click) + List(v.choices.size) { NegoWait.Menu }, r.waits, "$name waits")
        }
    }

    /** revolt, revolt-won through 3c's enterProvince: 0 problems, no parley, landBattle(20,0,255), waits empty. */
    @Test
    fun revolts() {
        for (name in listOf("revolt", "revolt-won")) {
            val v = vector(name)
            val r = replayNego(v) ?: return
            assertEquals(emptyList(), r.problems, name)
            assertTrue(r.hooks.calls.none { it.startsWith("parley") }, "$name calls: ${r.hooks.calls}")
            assertTrue("landBattle(20,0,255)" in r.hooks.calls, "$name calls: ${r.hooks.calls}")
            assertEquals(emptyList(), r.waits, "$name waits")
        }
    }

    /**
     * docs/quirks.md Q-NEGO-05 (armenia1 setup): after Diplomatic at state 1, `'d'` on the second tick of the 72-tick
     * pause ends the pause that tick and is eaten (state-4 menu still waits 30 ticks later); clicks 1 3 3 match after.
     */
    @Test
    fun Q_NEGO_05_pauseEatsHotkey() {
        val v = vector("armenia1")
        val before = capture(v.before) ?: return
        val after = capture(v.after) ?: return
        val hooks = NegoHooks()
        var done = false
        val m = mapHandoff { run ->
            run.m.ds.copyState(before)
            banner(run.m, v.panel)
            moveLegion(run.m, 0, hooks)
            done = true
            waitInput(run.m)
        }?.m ?: return

        fun tickUntil(limit: Int = 4000, cond: () -> Boolean) {
            var n = 0
            while (!cond()) {
                assertTrue(n++ < limit, "stalled")
                m.tick()
            }
        }

        val d = MenuDesc(m.ds, NEGO_MENU)
        fun clickItem(item: Int) {
            val i = item - 1
            m.click(d.x1 + d.boxX1(i) + 1, d.y1 + d.boxY1(i) + 1)
        }

        m.clickAnchor(v.prov)
        tickUntil { hooks.parleys.lastOrNull()?.waiting == NegoWait.Click }
        val parley = hooks.parleys.single()
        m.click(d.x1 + d.boxX1(0) + 1, d.y1 + d.boxY1(0) + 1)
        tickUntil { parley.waiting == NegoWait.Menu }

        // Pick Diplomatic (item 2, index 1) and stop on the tick the 72-tick pause begins.
        val x = d.x1 + d.boxX1(1) + 1
        val y = d.y1 + d.boxY1(1) + 1
        m.post(GameAction.PointerMove(x, y))
        m.post(GameAction.PointerButton(1, true))
        m.tick()
        m.post(GameAction.PointerButton(1, false))
        tickUntil { parley.waiting == null }
        val pickTick = m.ticks

        // Second tick of the 72-tick pause: 'd' ends the pause on this tick and is consumed.
        m.post(GameAction.Char('d'.code))
        m.tick()
        assertEquals(NegoWait.Menu, parley.waiting, "pause ends on the 'd' tick")
        assertTrue(m.ticks - pickTick < 72, "next menu came in ${m.ticks - pickTick} ticks")
        assertEquals(2, parley.trace.size)

        // State-4 menu still waits 30 ticks later (hotkey 'd' for Diplomatic was eaten).
        repeat(30) { m.tick() }
        assertEquals(NegoWait.Menu, parley.waiting, "state-4 menu still waiting")
        assertEquals(2, parley.trace.size)

        // Continue with clicks 1, 3, 3 and match armenia1-after.
        for (item in listOf(1, 3, 3)) {
            tickUntil { parley.waiting == NegoWait.Menu }
            clickItem(item)
        }
        tickUntil { done }
        assertEquals(emptyList(), m.ds.stateEquals(after))
        assertEquals(v.outcome, parley.outcome)
        assertEquals(v.lines, parley.trace)
    }

    /** `61C5`: Esc in the parley menu does nothing; item 2 then matches armenia3-after. */
    @Test
    fun escIgnored() {
        val v = vector("armenia3")
        var checked = false
        val r = replayNego(v) { w, _ ->
            if (w == NegoWait.Menu) {
                val parley = hooks.parleys.single()
                m.esc()
                repeat(10) { m.tick() }
                assertEquals(NegoWait.Menu, parley.waiting)
                checked = true
            }
        } ?: return
        assertTrue(checked)
        assertEquals(emptyList(), r.problems)
        assertEquals(listOf(NegoWait.Click, NegoWait.Menu), r.waits)
    }

    /** Keys-only parley (`noMouse = true`): armenia1 matches DS and leader trace. */
    @Test
    fun noMouseParley() {
        val v = vector("armenia1")
        val r = replayNego(v, noMouse = true) ?: return
        assertEquals(emptyList(), r.problems)
        assertEquals(v.lines, r.hooks.parleys.single().trace)
        assertEquals(listOf(NegoWait.Click) + List(v.choices.size) { NegoWait.Menu }, r.waits)
    }

    /**
     * docs/quirks.md Q-NEGO-02 / Q-NEGO-03: Carthago (p 1) at popularity 102 (band 3), not weaker (6000+250 vs
     * 4000+600), opening 1 -> Diplomatic (code 40) -> state 13 (past TEXTA's 13 strings -> ""), menu from DS bytes
     * `424D..424F` (codes 0, 4, 5 -> actions FF, 1, 0), Withdraw ends cleanly with Carthago still status 0.
     */
    @Test
    fun Q_NEGO_03_carthagoBand3() {
        val before = capture("slice20/nego/refused-before.bin") ?: return
        var result: Int? = null
        lateinit var parley: Parley
        val m = mapHandoff { run ->
            val m = run.m
            m.ds.copyState(before)
            val gs = GameState(m.ds)
            assertEquals(listOf(6000, 250, 4000, 600), listOf(gs.infantry(0), gs.cavalry(0), gs.nativeInfantry(1), gs.nativeCavalry(1)))
            assertEquals(listOf(5, 20, 0), listOf(gs.rank, gs.unrest(1), gs.provinceStatus(1)))
            gs.popularity = 102
            parley = Parley(m, 1, 0, NegoHooks())
            result = with(parley) { talk() }
            waitInput(m)
        }?.m ?: return

        val waits = mutableListOf<NegoWait>()
        val d = MenuDesc(m.ds, NEGO_MENU)
        fun nextWait(): NegoWait {
            var n = 0
            while (parley.waiting == null) {
                assertTrue(n++ < 4000, "stalled waiting for next parley wait")
                m.tick()
            }
            return parley.waiting!!.also { waits += it }
        }

        // Click (scouts)
        assertEquals(NegoWait.Click, nextWait())
        m.click(d.x1 + d.boxX1(0) + 1, d.y1 + d.boxY1(0) + 1)

        // Menu item 2 (Diplomatic, code 40, state 1 -> 13)
        assertEquals(NegoWait.Menu, nextWait())
        m.click(d.x1 + d.boxX1(1) + 1, d.y1 + d.boxY1(1) + 1)

        // State-13 menu
        assertEquals(NegoWait.Menu, nextWait())
        assertEquals(3, d.count)
        assertEquals(listOf(0, 4, 5), (0..2).map { m.ds.u8(0x424D + it) })
        assertEquals(listOf(m.ds.cstr(m.ds.u16(0x4226)), "Go to War", "Withdraw"), (0..2).map { d.label(it) })
        m.click(d.x1 + d.boxX1(2) + 1, d.y1 + d.boxY1(2) + 1)

        var n = 0
        while (result == null) {
            assertTrue(n++ < 4000, "stalled waiting for talk() to return")
            m.tick()
        }
        assertEquals(listOf("Hail, General! Do you seek a parley before the battle?", ""), parley.trace)
        assertEquals(listOf(NegoWait.Click, NegoWait.Menu, NegoWait.Menu), waits)
        assertEquals("withdraw", parley.outcome)
        assertEquals(0, result)
        assertEquals(0, GameState(m.ds).provinceStatus(1))
    }
}
