package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.numberLeft
import pl.pelotasplus.centurion.render.numberRight
import pl.pelotasplus.centurion.render.textRight
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.RecordingHooks
import pl.pelotasplus.centurion.strategic.StrategicHooks
import pl.pelotasplus.centurion.strategic.anchor
import pl.pelotasplus.centurion.strategic.disbandLegion
import pl.pelotasplus.centurion.strategic.localFleetList
import pl.pelotasplus.centurion.strategic.neighbours
import pl.pelotasplus.centurion.strategic.pickFleet
import pl.pelotasplus.centurion.strategic.redrawMap
import pl.pelotasplus.centurion.strategic.shipyardPanel
import pl.pelotasplus.centurion.strategic.waitInput
import pl.pelotasplus.centurion.timing.GameScheduler
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Boarding `3AE4` and landing (`382A` `393D..397B`, `39F6..3A11`) through MAIN's right-click chain `08EF` (Task 9);
 * the fleet list `2FD6`, the picker `2C6F` / `2DB2` and the fleet click `08C9` (Task 10); moving a fleet `2B40`,
 * `2C05..2C49`, `4ADA` and `ov5:B0E0` (Task 11); the shipyard `2458` / `2615` and the count dialog `26D0` / `2900` (Tasks 12, 13).
 */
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

    /** A copy of this machine (DS bytes, screen pixels, assets) to draw expected pixels on. */
    private fun GameMachine.copy() = GameMachine(DsImage(ds.bytes.copyOf()), assets, strategic = strategic).also {
        display.screen.pixels.copyInto(it.display.screen.pixels)
    }

    /** 0.CSV, [poke], the map redrawn; MAIN's loop with [hooks]. */
    private fun csvMap(hooks: StrategicHooks = GameHooks(), poke: (GameMachine) -> Unit = {}) =
        mapLoop(hooks = hooks) { run ->
            run.loadSave("0.CSV")
            poke(run.m)
            redrawMap(run.m, 0xFF)
        }?.m

    /**
     * 0.CSV (one fleet alive: fleet 0, ships 4/3/4, no legion, Ready), key 'f' -> `2FD6`: h = (1+3)·8 + 3 + 12 = 47,
     * top = (200−47)/2 = 76, bottom 123; rows from y = 3 + 76 + 5 + 16 + 8 = 108. Expected pixels are primitives with
     * literal inputs on a copy of the pre-'f' screen. A click restores the box (back -> screen).
     */
    @Test
    fun fleetListOne() {
        val m = csvMap() ?: return
        val s = m.state()
        assertEquals(listOf(4, 3, 4, 0xFF, 0), listOf(s.ships(0, 0), s.ships(0, 1), s.ships(0, 2), s.fleetLegion(0), s.fleetStatus(0)))
        assertEquals(listOf(false, false), listOf(s.fleetActive(1), s.fleetActive(2)))
        assertEquals("Complete Fleet List -- ", m.ds.cstr(0x13A3))
        m.moveTo(160, 10)
        repeat(3) { m.tick() }
        val ptr = m.pointer()
        val before = m.display.screen.pixels.copyOf()
        val want = m.copy()
        m.char('f')
        assertEquals(1, m.ds.u8(0xA6A1))
        assertEquals(ptr, m.pointer())
        with(want.gfx) {
            want.ds.w16(0x9B69, 0)
            bevel(2, 76, 317, 123, want.ds.u16(0x6346))
            want.ds.w16(0x9B69, 0x0F)
            textCentred("Complete Fleet List -- Click to continue", 0xA0, 81)
            want.ds.w16(0x9B69, 0)
            text(want.ds.cstr(0x1314), 0x50, 98)
            text("Fleet I", 0x19, 108)
            textRight("4", 0x68, 108)
            textRight("3", 0xA2, 108)
            textRight("4", 0xD8, 108)
            textCentred("None", 0x100, 108)
            textCentred("Ready", 0x127, 108)
        }
        assertEquals(want.rect(2, 76, 317, 123), m.rect(2, 76, 317, 123))
        m.click(ptr.first, ptr.second)
        assertEquals(ptr, m.pointer())
        assertContentEquals(before, m.display.screen.pixels)
    }

    /** New game: no Roman fleet, `A6A1` 0 -> `2FF2` straight to `30DC`: no box, no wait. */
    @Test
    fun fleetListEmpty() {
        val m = mapLoop()?.m ?: return
        val before = m.display.screen.pixels.copyOf()
        val ptr = m.pointer()
        m.char('f')
        assertEquals(0, m.ds.u8(0xA6A1))
        assertEquals(ptr, m.pointer())
        assertContentEquals(before, m.display.screen.pixels)
        m.char('f')
        assertContentEquals(before, m.display.screen.pixels)
    }

    /**
     * Left click on Mare (33), fleet 0 alone and Ready: `2C6F` returns 0 with no list, `3F23` (`1B90` 0), `2F5A`:
     * `1B52 = (8+6)·2 + 3 = 31` (`1B52` poked 0 first).
     */
    @Test
    fun fleetClickSingle() {
        val m = csvMap { it.ds.w16(0x1B52, 0) } ?: return
        m.clickAnchor(33)
        assertEquals(31, m.ds.u16(0x1B52))
        assertEquals(0, m.ds.u16(0x1B90))
        assertEquals(1, m.ds.u8(0xA69C))
    }

    /**
     * Fleet 0 status 1: `2C6F` draws the list (title 0: `1B52 = 2·10 + 5 + 7 = 32`), box `1348`; a click -> FF,
     * `3F23` clears `1B90`, no `2F5A` (`1B52` stays 32, not 31).
     */
    @Test
    fun fleetActed() {
        val m = csvMap { it.state().setFleetStatus(0, 1) } ?: return
        m.clickAnchor(33)
        assertEquals("Fleet has already\nacted this turn", m.ds.cstr(0x1348))
        m.assertBox("Fleet has already\nacted this turn")
        assertEquals(0xFFFF, m.ds.u16(0x1B90))
        assertEquals(32, m.ds.u16(0x1B52))
        m.click(160, 100)
        assertEquals(0, m.ds.u16(0x1B90))
        assertEquals(32, m.ds.u16(0x1B52))
    }

    /** docs/quirks.md Q-FLEET-04: navy 3 at Mare (33) after fleet 0 -> `0892..08B5` slot 3 -> `08C7` name box, no `fleet`. */
    @Test
    fun Q_FLEET_04_navyHidesFleet() {
        val hooks = RecordingHooks()
        val m = csvMap(hooks) {
            val s = it.state()
            s.setFleetLoc(3, 33)
            s.setFleetStatus(3, 0)
        } ?: return
        m.clickAnchor(33)
        m.assertBox(m.ds.cstr(0xAC60))
        assertTrue(m.ds.cstr(0xAC60).startsWith(m.ds.cstr(m.ds.u16(0x1100 + 2 * 3))), m.ds.cstr(0xAC60))
        m.click(160, 100)
        assertEquals(emptyList(), hooks.calls)
    }

    private class Pick(val m: GameMachine, val result: () -> Int?)

    /** New handoff, 0.CSV, fleet 1 alive at 33 with ships 1/0/0, [poke], then `2C6F(33)`; null while it waits. */
    private fun pickAt33(poke: (GameState) -> Unit): Pick? {
        var result: Int? = null
        val r = mapHandoff { run ->
            run.loadSave("0.CSV")
            val s = run.m.state()
            s.setShips(1, 0, 1)
            s.setFleetLoc(1, 33)
            s.setFleetStatus(1, 0)
            s.setFleetLegion(1, 0xFF)
            poke(s)
            result = pickFleet(run.m, 33)
            waitInput(run.m)
        } ?: return null
        return Pick(r.m) { result }
    }

    /**
     * Two fleets at 33, both Ready: `A69C` 2, list title `1390` (`1B84 = 3·10 + 15 + 7 = 52`), `55EA(1B7E)`, '2' ->
     * `A69E[1]` = 1. Fleet 1 acted: '2' -> box `1348`, the menu runs again (sentinel 3), '1' -> 0.
     */
    @Test
    fun fleetPickTwo() {
        val p = pickAt33 {} ?: return
        val m = p.m
        assertNull(p.result())
        assertEquals(2, m.ds.u8(0xA69C))
        assertEquals(52, m.ds.u16(0x1B84))
        assertEquals(0xFFFF, MenuDesc(m.ds, 0x1B7E).active)
        m.char('2')
        assertEquals(1, p.result())
        assertEquals(0, MenuDesc(m.ds, 0x1B7E).active)
        assertEquals(0xFFFF, m.ds.u16(0x1B90))

        val q = pickAt33 { it.setFleetStatus(1, 1) } ?: return
        val n = q.m
        assertEquals(1, n.ds.u8(0xA69C))
        n.char('2')
        assertNull(q.result())
        n.assertBox("Fleet has already\nacted this turn")
        n.click(160, 100)
        assertNull(q.result())
        assertEquals(0xFFFF, MenuDesc(n.ds, 0x1B7E).active)
        n.char('1')
        assertEquals(0, q.result())
    }

    /** Two fleets at 33, both acted: `A69C` 0 -> title 0 (`1B84` 42, not 52), no menu, n > 1 -> box `136A`, then FF. */
    @Test
    fun fleetsAllActed() {
        val p = pickAt33 { it.setFleetStatus(0, 1); it.setFleetStatus(1, 1) } ?: return
        val m = p.m
        assertNull(p.result())
        assertEquals(0, m.ds.u8(0xA69C))
        assertEquals(42, m.ds.u16(0x1B84))
        assertEquals(0, MenuDesc(m.ds, 0x1B7E).active)
        m.assertBox(m.ds.cstr(0x136A))
        m.click(160, 100)
        assertEquals(0xFF, p.result())
    }

    /** `2DB2(33, 1390)` with `1B90` set: no list, no strip, only the title in colour 0x0F centred at (0xA0, 5). */
    @Test
    fun localFleetListTitleOnly() {
        var want: GameMachine? = null
        val r = mapHandoff { run ->
            run.loadSave("0.CSV")
            run.m.ds.w16(0x1B90, 0xFFFF)
            want = run.m.copy()
            localFleetList(run.m, 33, 0x1390)
            waitInput(run.m)
        } ?: return
        val w = want!!
        w.ds.w16(0x9B69, 0x0F)
        w.gfx.textCentred(w.ds.cstr(0x1390), 0xA0, 5)
        assertEquals(0xFFFF, r.m.ds.u16(0x1B90))
        assertContentEquals(w.display.screen.pixels, r.m.display.screen.pixels)
    }

    /** Pixels of the `2F5A` box: bevel (2,0)-(0x13D, 31). */
    private fun GameMachine.moveBox() = rect(2, 0, 0x13D, 31)

    /**
     * `2F5A(f)` on a copy of [m]: `1B52` = (8+6)·2 + 3 = 31, bevel (2,0)-(0x13D,31) in `6346`, header `1314` at (0x50, 5),
     * fleet [f]'s row at y = 8 + 3 + 5 = 16 (literal inputs, as [fleetListOne]).
     */
    private fun GameMachine.wantMoveBox(f: Int, ships: List<Int>): List<Int> {
        val want = copy()
        with(want.gfx) {
            bevel(2, 0, 0x13D, 31, want.ds.u16(0x6346))
            want.ds.w16(0x9B69, 0)
            text(want.ds.cstr(0x1314), 0x50, 5)
            text(if (f == 0) "Fleet I" else "Fleet II", 0x19, 16)
            for ((i, x) in listOf(0x68, 0xA2, 0xD8).withIndex()) textRight(ships[i].toString(), x, 16)
            textCentred("None", 0x100, 16)
            textCentred("Ready", 0x127, 16)
        }
        return want.moveBox()
    }

    /**
     * 0.CSV: click Mare (33) -> `2F5A(0)` box while `2B40` waits (pixels as [wantMoveBox]); click Mare (32), a sea
     * neighbour with no army or navy: `2C05` `+08` 1, `4ADA` and `B0E0` pass, `2C30` `+06` 32; `494A(32)` warps.
     */
    @Test
    fun fleetMovesFree() {
        val hooks = ScriptedHooks()
        val m = csvMap(hooks) ?: return
        val s = m.state()
        assertTrue(32 in neighbours(m.ds, 33))
        m.moveTo(160, 150)
        repeat(3) { m.tick() }
        val box = m.wantMoveBox(0, listOf(4, 3, 4))
        m.clickAnchor(33)
        assertEquals(31, m.ds.u16(0x1B52))
        assertEquals(box, m.moveBox())
        val off = m.offAnchor(32)
        m.click(off.first, off.second)
        assertEquals(listOf(32, 1), listOf(s.fleetLoc(0), s.fleetStatus(0)))
        assertEquals(anchor(m.ds, 32), m.pointer())
        assertEquals(emptyList(), hooks.calls)
    }

    /**
     * Two fleets at 33 (fleet 1 ships 1/0/0, as [fleetPickTwo]): click Mare (33), '2' -> `2C6F` = 1, so `2F5A(1)` shows
     * fleet 1's row and `2B40(1)` moves fleet 1 to 32; fleet 0 stays on 33, Ready.
     */
    @Test
    fun fleetPickTwoMoves() {
        val hooks = ScriptedHooks()
        val m = csvMap(hooks) {
            val s = it.state()
            s.setShips(1, 0, 1)
            s.setFleetLoc(1, 33)
            s.setFleetStatus(1, 0)
            s.setFleetLegion(1, 0xFF)
        } ?: return
        val s = m.state()
        m.moveTo(160, 150)
        repeat(3) { m.tick() }
        val box = m.wantMoveBox(1, listOf(1, 0, 0))
        m.clickAnchor(33)
        assertEquals(2, m.ds.u8(0xA69C))
        m.char('2')
        assertEquals(box, m.moveBox())
        m.clickAnchor(32)
        assertEquals(listOf(32, 1), listOf(s.fleetLoc(1), s.fleetStatus(1)))
        assertEquals(listOf(33, 0), listOf(s.fleetLoc(0), s.fleetStatus(0)))
        assertEquals(anchor(m.ds, 32), m.pointer())
    }

    /**
     * docs/quirks.md Q-MOVE-01 at sea: navy 3 poked onto 30; fleet 0 onto 30 -> `+08` 1 first, `B0E0`'s
     * `seaDuel(0, 3)` 0 (the default) -> no `2C30`, fleet stays on 33, yet `[bp-4]` = 30 and `494A(30)` warps there.
     */
    @Test
    fun Q_MOVE_01_fleetMovedAndWarped() {
        val hooks = ScriptedHooks()
        val m = csvMap(hooks) {
            val s = it.state()
            s.setFleetLoc(3, 30)
            s.setFleetStatus(3, 0)
        } ?: return
        val s = m.state()
        assertTrue(30 in neighbours(m.ds, 33))
        m.clickAnchor(33)
        val off = m.offAnchor(30)
        m.click(off.first, off.second)
        assertEquals(listOf(33, 1), listOf(s.fleetLoc(0), s.fleetStatus(0)))
        assertEquals(anchor(m.ds, 30), m.pointer())
        assertEquals(listOf("seaDuel(0,3)"), hooks.calls)
    }

    /**
     * 0.CSV, RNG 1B0F/E6F9, army 0 (elephants 80, cav 600, inf 4000) poked active on 32: fleet 0 onto 32 -> `4BAC` box,
     * a click, `531F`: rand(3) = 1, men = (2·80 + 600)·4 + 4000 = 7040, 7040 / 100 = 70, ships 70 + 8 = 78
     * quinqueremes, `+0A` 7040 / 78 = 90; `seaDuel(0, 6)` 0 -> fleet stays on 33, moved, pointer at 32.
     */
    @Test
    fun defaultDuelStays() {
        val hooks = ScriptedHooks()
        val army = GameState.ARMIES
        val m = csvMap(hooks) {
            it.rng.seed(0x1B0F, 0xE6F9)
            it.ds.w8(army + 1, 32)
            it.ds.w16(army + 4, 600)
            it.ds.w16(army + 6, 4000)
            it.ds.w16(army + 8, 1)
            it.ds.w8(army + 0x0A, 80)
        } ?: return
        val s = m.state()
        m.clickAnchor(33)
        val off = m.offAnchor(32)
        m.click(off.first, off.second)
        m.assertBox(m.ds.cstr(0xAC60))
        assertEquals(emptyList(), hooks.calls)
        m.click(160, 100)
        assertEquals(listOf(0, 78, 0, 32, 0, 0, 90), with(s) {
            listOf(ships(6, 0), ships(6, 1), ships(6, 2), fleetLoc(6), fleetStatus(6), fleetLegion(6), menPerShip(6))
        })
        assertEquals(0x3B22 to 0x4654, m.rng.state())
        assertEquals(listOf(33, 1), listOf(s.fleetLoc(0), s.fleetStatus(0)))
        assertEquals(anchor(m.ds, 32), m.pointer())
        assertEquals(listOf("seaDuel(0,6)"), hooks.calls)
    }

    /** Esc in `2B40`: `di` FFFF with `[bp-4]` FF -> `494A(FF)`; nothing written, no warp. */
    @Test
    fun fleetMoveEsc() {
        val hooks = ScriptedHooks()
        val m = csvMap(hooks) ?: return
        val off = m.offAnchor(33)
        m.click(off.first, off.second)
        val saved = SaveChunks.gather(m.ds)
        m.esc()
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        assertEquals(listOf(33, 0), listOf(m.state().fleetLoc(0), m.state().fleetStatus(0)))
        assertEquals(off, m.pointer())
        assertEquals(emptyList(), hooks.calls)
    }

    /** Legion 0 poked aboard fleet 0 (`+09` 0, `+11` 0, `+0C` 33): `2C3F..2C49` writes legion `+0C` = 32. */
    @Test
    fun legionRidesAlong() {
        val m = csvMap {
            val s = it.state()
            s.setFleetLegion(0, 0)
            s.setLegionFleet(0, 0)
            s.setLegionLoc(0, 33)
        } ?: return
        val s = m.state()
        m.clickAnchor(33)
        m.clickAnchor(32)
        assertEquals(listOf(32, 32, 1), listOf(s.legionLoc(0), s.fleetLoc(0), s.fleetStatus(0)))
    }

    /**
     * Map-new (no Roman fleet), rank 2 (`5968[2]` 1 > 0 alive), treasury 1000: Italia, 'b' -> `2458(0)` opens slot 0 at
     * sea 32 (`2A32(0)` labels "… 0 ships"); 'c' -> `2615`: Σ 0, so `2642..2644` leaves the slot dead.
     */
    @Test
    fun buildNewFleet() {
        val m = mapLoop { run ->
            run.m.rank(2)
            GameState(run.m.ds).treasury = 1000
        }?.m ?: return
        val s = m.state()
        assertEquals("Quinqueremes:\n 999 ships", m.ds.cstr(m.ds.u16(0x1176)))
        m.click(145, 117)
        m.char('b')
        assertEquals(listOf("Triremes:\n 0 ships", "Quinqueremes:\n 0 ships", "Galleons:\n 0 ships"), m.shipLabels())
        m.char('c')
        assertEquals(0, (0 until 3).sumOf { s.ships(0, it) })
        assertEquals(listOf(false, false, false), List(3) { s.fleetActive(it) })
        assertEquals(1000, s.treasury)
    }

    /**
     * Map-new, rank 2 (gate 2 passes), the Carthaginian fleet (slot 3) poked alive onto 32, Italia's shipyard: `2687`
     * -> `59D4(128C)`; the ship menu never opens.
     */
    @Test
    fun enemyFleetBlocks() {
        val m = mapLoop { run ->
            run.m.rank(2)
            val s = GameState(run.m.ds)
            s.setFleetLoc(3, 32)
            s.setFleetStatus(3, 0)
        }?.m ?: return
        m.click(145, 117)
        m.char('b')
        assertEquals("The enemy fleet\nprevents any shipbuilding", m.ds.cstr(0x128C))
        m.assertBox(m.ds.cstr(0x128C))
        assertEquals("Triremes:\n              ", m.shipLabels()[0])
    }

    /** Counts `buildFleet` calls, then runs the real `2458`. */
    private class YardHooks : GameHooks() {
        var opened = 0
        override suspend fun GameScheduler.buildFleet(m: GameMachine, loc: Int) {
            opened++
            shipyardPanel(m, loc)
        }
    }

    /**
     * Map-new, rank 2, Italia, 'b' -> `2458(0)` (new slot 0), Esc in `54C8(11DC)` -> 0xFF: `2615` (Σ 0) leaves the
     * slot dead, the cursor stack is back where the panel had it, and the next key reaches the panel's `54C8`.
     */
    @Test
    fun shipMenuEsc() {
        val hooks = YardHooks()
        val m = mapLoop(hooks = hooks) { run -> run.m.rank(2) }?.m ?: return
        m.click(145, 117)
        val depth = m.ds.u8(0x068A)
        m.char('b')
        assertEquals(1, hooks.opened)
        m.esc()
        assertEquals(0xFF, m.state().fleetStatus(0))
        assertEquals(depth, m.ds.u8(0x068A))
        m.char('b')
        assertEquals(2, hooks.opened)
    }

    /**
     * Map-new (no Roman fleet), rank 2, treasury 1000: Italia, 'b' -> `2458(0)` slot 0, 't', '+', OK, 'c' -> `2615`
     * on a new fleet with ships (listing "Continue (017f:2615)"): +08 = 2 Forming, +07 = the province (0), +06 = the
     * shipyard sea (32), +09 = FF. Slot 0's +06/+07/+09 are poked to 7/5/3 first so each write shows.
     */
    @Test
    fun newFleetForming() {
        val m = mapLoop { run ->
            run.m.rank(2)
            val s = GameState(run.m.ds)
            s.treasury = 1000
            s.setFleetLoc(0, 7)
            s.setFleetHome(0, 5)
            s.setFleetLegion(0, 3)
        }?.m ?: return
        val s = m.state()
        m.click(145, 117)
        m.char('b')
        m.char('t')
        m.char('+')
        m.char('o')
        m.char('c')
        assertEquals(listOf(1, 0, 0, 995), listOf(s.ships(0, 0), s.ships(0, 1), s.ships(0, 2), s.treasury))
        assertEquals(listOf(2, 0, 32, 0xFF), listOf(s.fleetStatus(0), s.fleetHome(0), s.fleetLoc(0), s.fleetLegion(0)))
    }

    /** 2.CSV (rank 7, Fleet I 64/53/37 at 32, status 0, treasury 723), [poke]; Italia, 'b' -> `2458(0)`, 't' -> `26D0(0, 0, 64)`. */
    private fun openCountDialog(poke: (GameMachine) -> Unit = {}): GameMachine? {
        val m = mapLoop { run ->
            run.loadSave("2.CSV")
            poke(run.m)
            redrawMap(run.m, 0xFF)
        }?.m ?: return null
        m.click(145, 117)
        m.char('b')
        m.char('t')
        return m
    }

    /** `11CA` item boxes (x1 0x54, y1 0x4B + item boxes): '+' (91..97, 82..86), '-' (91..97, 92..96), OK, Cancel. */
    private fun GameMachine.plus() = click(94, 84)
    private fun GameMachine.minus() = click(94, 94)
    private fun GameMachine.ok() = click(140, 107)
    private fun GameMachine.cancel() = click(180, 107)

    private fun GameMachine.yard() = state().let { listOf(it.ships(0, 0), it.treasury, ds.u16(0x12D4)) }

    /**
     * `271B`: (0x65,0x54)-(0x77,0x5F) in 15 and [count] right at x 0x77 (`8AC8`), (0xC2,0x74)-(0xE5,0x7E) in `[6346]`
     * and [talents] left at (0xC2,0x74) (`8A9E`), colour 0; drawn on a copy with the pointer moved off first.
     */
    private fun GameMachine.assertCount(count: Int, talents: Int) {
        moveTo(250, 180)
        val want = copy()
        with(want.gfx) {
            want.ds.w16(0x9AFA, 15)
            fill(0x65, 0x54, 0x77, 0x5F)
            want.ds.w16(0x9B69, 0)
            numberRight(count.toLong(), 0x77, 0x55)
            want.ds.w16(0x9AFA, want.ds.u16(0x6346))
            fill(0xC2, 0x74, 0xE5, 0x7E)
            numberLeft(talents.toLong(), 0xC2, 0x74)
        }
        assertEquals(want.rect(0x65, 0x54, 0x77, 0x5F), rect(0x65, 0x54, 0x77, 0x5F), "count $count")
        assertEquals(want.rect(0xC2, 0x74, 0xE5, 0x7E), rect(0xC2, 0x74, 0xE5, 0x7E), "talents $talents")
    }

    /**
     * Three '+' clicks: 3 shown, 723 − 3·5 = 708 (cost `11FB` 5), nothing written; Cancel (1) writes nothing; again
     * '+' and OK (0): ships 65, treasury 718, `12D4[0]` 1, and `2A32` relabels.
     */
    @Test
    fun buyAndCancel() {
        val m = openCountDialog() ?: return
        assertEquals(listOf(64, 723, 0), m.yard())
        repeat(3) { m.plus() }
        m.assertCount(3, 708)
        assertEquals(listOf(64, 723, 0), m.yard())
        m.cancel()
        assertEquals(listOf(64, 723, 0), m.yard())
        assertEquals("Triremes:\n 64 ships", m.shipLabels()[0])
        m.char('t')
        m.plus()
        m.assertCount(1, 718)
        m.ok()
        assertEquals(listOf(65, 718, 1), m.yard())
        assertEquals("Triremes:\n 65 ships", m.shipLabels()[0])
        m.char('t')
        m.plus()
        m.assertCount(2, 713)
    }

    /**
     * '+', Esc -> `5593` 0xFF: nothing written and the dialog closes, so 't' reopens it (in `11CA` 't' is no hotkey)
     * and '+', OK buys exactly one: 65, 718, `12D4[0]` 1. A dialog left open would carry the first '+' (66).
     */
    @Test
    fun countEsc() {
        val m = openCountDialog() ?: return
        m.plus()
        m.esc()
        assertEquals(listOf(64, 723, 0), m.yard())
        m.char('t')
        m.plus()
        m.ok()
        assertEquals(listOf(65, 718, 1), m.yard())
    }

    /** '-' at the old count does nothing (`2803` `cnt > old`); '+' '-' '-' '+' then OK = one ship bought. */
    @Test
    fun minusFloor() {
        val m = openCountDialog() ?: return
        m.minus()
        m.assertCount(0, 723)
        m.plus()
        m.minus()
        m.minus()
        m.plus()
        m.assertCount(1, 718)
        m.ok()
        assertEquals(listOf(65, 718, 1), m.yard())
    }

    /** `27DF`: `cnt < 999` and `cost ≤ talents`. 998 ships take one more; 4 talents buy none; exactly 5 buys one. */
    @Test
    fun cap999AndMoney() {
        openCountDialog { GameState(it.ds).setShips(0, 0, 998) }?.let { m ->
            m.plus()
            m.plus()
            m.ok()
            assertEquals(listOf(999, 718, 1), m.yard())
        } ?: return
        openCountDialog { GameState(it.ds).treasury = 4 }!!.let { m ->
            m.plus()
            m.ok()
            assertEquals(listOf(64, 4, 0), m.yard())
        }
        openCountDialog { GameState(it.ds).treasury = 5 }!!.let { m ->
            m.plus()
            m.plus()
            m.ok()
            assertEquals(listOf(65, 0, 1), m.yard())
        }
    }

    /**
     * `2900`: a held button repeats once `01AE` (ticks since `mark0`) reaches 10 (`293C cmp ax, 0Ah / jb`): picks on
     * ticks 0, 10, 20. Held 20 ticks -> 2, held 21 -> 3; a threshold of 9 would give 3 at 20, 11 would give 2 at 21.
     */
    @Test
    fun heldRepeat() {
        for ((held, n) in listOf(20 to 2, 21 to 3)) {
            val m = openCountDialog() ?: return
            m.moveTo(94, 84)
            m.post(GameAction.PointerButton(1, true))
            repeat(held) { m.tick() }
            m.post(GameAction.PointerButton(1, false))
            repeat(3) { m.tick() }
            m.assertCount(n, 723 - 5 * n)
            m.ok()
            assertEquals(listOf(64 + n, 723 - 5 * n, n), m.yard(), "held $held")
        }
    }

    /** Q-FLEET-02: buy one trireme, OK, Continue: Σ grew so `2615` sets +08 = 2, but +0A (men per ship) is not recomputed. */
    @Test
    fun Q_FLEET_02_menPerShipStale() {
        val m = openCountDialog() ?: return
        val s = m.state()
        val men = s.menPerShip(0)
        assertEquals(0x36, men)
        m.plus()
        m.ok()
        m.char('c')
        assertEquals(listOf(65, 2, men), listOf(s.ships(0, 0), s.fleetStatus(0), s.menPerShip(0)))
    }
}
