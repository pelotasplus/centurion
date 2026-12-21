package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.anchor
import pl.pelotasplus.centurion.strategic.disbandLegion
import pl.pelotasplus.centurion.strategic.neighbours
import pl.pelotasplus.centurion.strategic.redrawMap
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Boarding `3AE4` and landing (`382A` `393D..397B`, `39F6..3A11`) through MAIN's right-click chain `08EF` (Task 9). */
class FleetFlowTest {
    private fun GameMachine.state() = GameState(ds)

    /** 0.CSV, legion 0 poked to Narbonensis (24) status 0, [poke], the map redrawn; MAIN's loop with [hooks]. */
    private fun narbonensisMap(hooks: Chain, poke: (GameMachine) -> Unit = {}) =
        mapLoop(hooks = hooks) { run ->
            run.loadSave("0.CSV")
            val s = run.m.state()
            s.setLegionLoc(0, 24)
            s.setLegionStatus(0, 0)
            poke(run.m)
            redrawMap(run.m, 0xFF)
        }?.m

    /** Pixels round the boarding mark, sprite #3 (hotspot (2,9)) at anchor(sea) − (3,4). */
    private fun GameMachine.boardingMark(sea: Int) = anchor(ds, sea).let { (x, y) -> rect(x - 15, y - 20, x + 5, y + 5) }

    private val prompt = "3900 Legionnaires must be left behind.\nBoard the Legion?"

    /**
     * Right click on Narbonensis -> `382A(0)`; a click off the anchor of Mare (33) -> `3AE4(33's fleet 0, 0, 24)`: `3A32`
     * fits 1300 places (Task 3 fitAndBoard), cut 3900 -> `9FDC` + `DS:1F28` into `AC60`, `5C20`.
     */
    private fun boardPrompted(hooks: Chain, poke: (GameMachine) -> Unit = {}): Pair<GameMachine, Pair<Int, Int>>? {
        val m = narbonensisMap(hooks, poke) ?: return null
        val s = m.state()
        assertEquals(listOf(4200, 250, 33, 0xFF), listOf(s.infantry(0), s.cavalry(0), s.fleetLoc(0), s.fleetLegion(0)))
        assertTrue(33 in neighbours(m.ds, 24))
        val mark = m.boardingMark(33)
        m.clickAnchor(24, 2)
        assertEquals(31, m.ds.u16(0x1B52))
        assertFalse(mark == m.boardingMark(33), "boarding mark")
        val sea = m.offAnchor(33)
        m.click(sea.first, sea.second)
        assertEquals(0, hooks.ended)
        return m to sea
    }

    /**
     * Yes -> `3B39..3BA0`: legion 0 inf 300, cav 250, Narbonensis manpower 2100 + 3900 = 6000, fleet 0 `+0A` 1300 / 11
     * = 118; `393D..397B`: fleet `+09` 0, legion `+11` 0, `+0E` 1, `+0C` 33; `[bp-4]` stays FF -> `494A(FF)`: no warp.
     */
    @Test
    fun boardWithCut() {
        val hooks = Chain()
        val (m, sea) = boardPrompted(hooks) ?: return
        assertEquals(prompt, m.ds.cstr(0xAC60))
        assertEquals(" Legionnaires must be left behind.\nBoard the Legion?", m.ds.cstr(0x1F28))
        m.assertYesNoBox(prompt)
        m.char('y')
        assertEquals(1, hooks.ended)
        val s = m.state()
        assertEquals(listOf(300, 250, 33, 0, 1), listOf(s.infantry(0), s.cavalry(0), s.legionLoc(0), s.legionFleet(0), s.legionStatus(0)))
        assertEquals(listOf(0, 118), listOf(s.fleetLegion(0), s.menPerShip(0)))
        assertEquals(6000, s.manpower(24))
        assertEquals(sea, m.pointer())
        assertEquals(emptyList(), hooks.calls)
    }

    /** No -> `3AE4` returns 0, `397E`: a sea keeps `382A` waiting; Esc -> `494A(FF)`, nothing written. */
    @Test
    fun boardDeclined() {
        val hooks = Chain()
        val (m, sea) = boardPrompted(hooks) ?: return
        val saved = SaveChunks.gather(m.ds)
        m.assertYesNoBox(prompt)
        m.char('n')
        assertEquals(0, hooks.ended)
        m.esc()
        assertEquals(1, hooks.ended)
        val s = m.state()
        assertEquals(listOf(4200, 250, 24, 0xFF, 0), listOf(s.infantry(0), s.cavalry(0), s.legionLoc(0), s.legionFleet(0), s.legionStatus(0)))
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        assertEquals(sea, m.pointer())
    }

    /**
     * After boarding, status poked 0; right click on Mare 33: legion 0 alone and ready, so `3BAF` returns at once
     * (`3BE5..3BF8`, `3C75`), no list: `3EA3` (`1B52` 31), marks on the land neighbours only (own ≥ 0x1B: no boarding
     * search). Click Narbonensis -> `39F6..3A11`: loc 24, legion `+11` FF, fleet 0 `+09` FF.
     */
    @Test
    fun landFromSea() {
        val hooks = Chain()
        val (m, _) = boardPrompted(hooks) ?: return
        m.char('y')
        val s = m.state()
        s.setLegionStatus(0, 0)
        val near = neighbours(m.ds, 33)
        val land = near.filter { it < 0x1B }
        assertTrue(listOf(15, 16, 22, 24).all { it in land }, "$near")
        // Seas round 33 whose 21x21 square no land mark reaches (32 at (125,130) lies next to 22 at (109,134)).
        val clear = { loc: Int ->
            val (x, y) = anchor(m.ds, loc)
            land.all { anchor(m.ds, it).let { (lx, ly) -> abs(lx - x) > 20 || abs(ly - y) > 20 } }
        }
        val unmarked = near.filter { it in 0x1B..0xFE && clear(it) } + listOf(4)
        assertTrue(unmarked.size >= 3, "$unmarked")
        val before = (land + unmarked).associateWith { m.around(it) }
        m.clickAnchor(33, 2)
        assertEquals(1, hooks.ended)
        assertEquals(31, m.ds.u16(0x1B52))
        assertEquals(0, m.ds.u16(0x1B90))
        land.forEach { assertFalse(before[it] == m.around(it), "mark at $it") }
        unmarked.forEach { assertEquals(before[it], m.around(it), "no mark at $it") }
        m.clickAnchor(24)
        assertEquals(2, hooks.ended)
        assertEquals(listOf(24, 1, 0xFF, 0xFF), listOf(s.legionLoc(0), s.legionStatus(0), s.legionFleet(0), s.fleetLegion(0)))
        assertEquals(anchor(m.ds, 24), m.pointer())
    }

    /**
     * docs/quirks.md Q-NAVAL-01: fleet 0 `+09` poked 1 (legion 1 disbanded by `4816`, which leaves `+09`): `38AC` skips
     * it, so no mark at anchor(33) − (3,4) and a click on 33 keeps `382A` waiting.
     */
    @Test
    fun Q_NAVAL_01_noBoarding() {
        val hooks = Chain()
        val m = narbonensisMap(hooks) {
            val s = it.state()
            s.disbandLegion(1)
            s.setFleetLegion(0, 1)
        } ?: return
        val mark = m.boardingMark(33)
        m.clickAnchor(24, 2)
        assertEquals(31, m.ds.u16(0x1B52))
        assertEquals(mark, m.boardingMark(33))
        val saved = SaveChunks.gather(m.ds)
        m.clickAnchor(33)
        assertEquals(0, hooks.ended)
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        m.esc()
        assertEquals(1, hooks.ended)
    }
}
