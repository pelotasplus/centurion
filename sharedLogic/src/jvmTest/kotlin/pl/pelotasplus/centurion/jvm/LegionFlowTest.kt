package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.armyBox
import pl.pelotasplus.centurion.strategic.anchor
import pl.pelotasplus.centurion.strategic.localLegionMove
import pl.pelotasplus.centurion.strategic.locationAt
import pl.pelotasplus.centurion.strategic.neighbours
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.redrawMap
import pl.pelotasplus.centurion.strategic.showManpower
import pl.pelotasplus.centurion.strategic.localLegionList
import pl.pelotasplus.centurion.strategic.moveLegionBox
import pl.pelotasplus.centurion.strategic.pickLegion
import pl.pelotasplus.centurion.strategic.restoreListBox
import pl.pelotasplus.centurion.strategic.showTalents
import pl.pelotasplus.centurion.strategic.waitInput
import pl.pelotasplus.centurion.timing.GameScheduler
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Local legion lists, the picker `3BAF`, Move Legion's box and `8AF2` (Task 5); the command menu `4065` (Task 6);
 * moving a legion `382A` and the right-click chain `08EF` (Task 7); armies `4B3F`, revolts and parleys `5F82` (Task 8).
 */
class LegionFlowTest {
    private class Pick(val r: MapRun, val result: () -> Int?)

    /** [mapHandoff] (new game), [setup], then `3BAF(loc, mode)`; the result is null while it waits. */
    private fun pick(loc: Int, mode: Int, setup: (MapRun) -> Unit = {}): Pick? {
        var result: Int? = null
        val r = mapHandoff { run ->
            setup(run)
            result = pickLegion(run.m, loc, mode)
            waitInput(run.m)
        } ?: return null
        return Pick(r) { result }
    }

    private fun GameMachine.state() = GameState(ds)

    /** 0.CSV legions 1 and 2 to Gaul (4) with [status]. */
    private fun twoInGaul(status: Int): (MapRun) -> Unit = { run ->
        run.loadSave("0.CSV")
        val s = run.m.state()
        for (k in 1..2) {
            s.setLegionLoc(k, 4)
            s.setLegionStatus(k, status)
        }
    }

    /**
     * `3CB0(0, 1D58)` on the new game: `1B84 = 1B52 = (1+1)·10 + 15 + 7 = 42`, `1B8C` 1, `1B90` FFFF
     * (legion-command.bin: 42 / 42 / 1 / FFFF). `3F23`: back -> screen over `1B4C..1B52`, `1B90` 0.
     */
    @Test
    fun localListTitles() {
        var step = 0
        val r = mapHandoff { run ->
            waitInput(run.m)
            localLegionList(run.m, 0, 0x1D58)
            step = 1
            waitInput(run.m)
            restoreListBox(run.m)
            step = 2
            waitInput(run.m)
        } ?: return
        val m = r.m
        val before = m.display.screen.pixels.copyOf()
        m.char('x')
        assertEquals(1, step)
        assertEquals(0xFFFF, m.ds.u16(0x1B90))
        assertEquals(1, m.ds.u8(0x1B8C))
        assertEquals(42, m.ds.u16(0x1B84))
        assertEquals(42, m.ds.u16(0x1B52))
        capture("slice15/panels/legion-command.bin")?.let { cap ->
            assertEquals(cap.u16(0x1B84), m.ds.u16(0x1B84))
            assertEquals(cap.u16(0x1B52), m.ds.u16(0x1B52))
            assertEquals(cap.u8(0x1B8C), m.ds.u8(0x1B8C))
            assertEquals(cap.u16(0x1B90), m.ds.u16(0x1B90))
        }
        m.char('x')
        assertEquals(2, step)
        assertEquals(0, m.ds.u16(0x1B90))
        assertContentEquals(before, m.display.screen.pixels)
    }

    /**
     * Golden `legion-command` (13-legion-command-raw.png), (2,0)-(317,42): `3CB0(0, 1D58)` with the courage column
     * (`3DB7` mode FFFF), the "Local Legion List" strip and title; legion 0 as legion-command.bin (= map-new.bin).
     */
    @Test
    fun localListGolden() {
        val r = mapHandoff { run ->
            localLegionList(run.m, 0, 0x1D58)
            waitInput(run.m)
        } ?: return
        capture("slice15/panels/legion-command.bin")?.let { cap ->
            assertContentEquals(cap.bytes.copyOfRange(0x1918, 0x1918 + 20), r.m.ds.bytes.copyOfRange(0x1918, 0x1918 + 20))
        }
        r.m.checkGoldenRect("legion-command", 2, 0, 317, 42)
    }

    /** `3EA3`: `1B52 = (8 + 6)·2 + 3 = 31` (move-legion.bin: 31); `1B90` untouched. */
    @Test
    fun moveBoxHeight() {
        val r = mapHandoff { run ->
            moveLegionBox(run.m, 0)
            waitInput(run.m)
        } ?: return
        assertEquals(31, r.m.ds.u16(0x1B52))
        assertEquals(0, r.m.ds.u16(0x1B90))
        capture("slice15/panels/move-legion.bin")?.let { assertEquals(it.u16(0x1B52), r.m.ds.u16(0x1B52)) }
    }

    /**
     * Golden `move-legion` (18-move-legion-raw.png), (2,0)-(317,31). Legion 0's record poked as move-legion.bin
     * `DS:1918..192B` = 20 49 74 61 6C 00 68 10 FA 00 01 63 08 01 00 FF 04 FF 00 00.
     */
    @Test
    fun moveBoxGolden() {
        val rec = "204974616c006810fa000163080100ff04ff0000".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val r = mapHandoff { run ->
            rec.copyInto(run.m.ds.bytes, 0x1918)
            moveLegionBox(run.m, 0)
            waitInput(run.m)
        } ?: return
        capture("slice15/panels/move-legion.bin")?.let { assertContentEquals(it.bytes.copyOfRange(0x1918, 0x192C), rec) }
        r.m.checkGoldenRect("move-legion", 2, 0, 317, 31)
    }

    /**
     * docs/quirks.md Q-PANEL-02 at `3DB7` mode ≠ 0 (`3E65..3E78`): courage 100 / 25 = 4 reads `7486[4]` (ptr `0x007C`),
     * no clamp. Same row as courage 75 with `7486[3]` pointed at `0x007C`; differs from plain courage 75 (a clamp to 3).
     */
    @Test
    fun Q_PANEL_02_legionCourageIndex4() {
        fun run(courage: Int, patch3: Boolean): IntArray? {
            val r = mapHandoff { run ->
                run.m.state().setLegionCourage(0, courage)
                if (patch3) run.m.ds.w16(0x7486 + 2 * 3, 0x007C)
                localLegionList(run.m, 0, 0)
                waitInput(run.m)
            } ?: return null
            assertEquals(0x007C, r.m.ds.u16(0x7486 + 2 * 4))
            return IntArray(10 * 320) { r.m.display.screen.get(it % 320, 15 + it / 320) }
        }
        val q = run(100, false) ?: return
        assertContentEquals(run(75, true), q)
        assertFalse(run(75, false).contentEquals(q))
    }

    /** `3BAF(0, 0)`, one legion, status 0: `3C75` returns `A6A2[0]` = 0; no list, no box, no wait. */
    @Test
    fun pickSingleReady() {
        val p = pick(0, 0) ?: return
        assertEquals(0, p.result())
        assertEquals(1, p.r.m.ds.u8(0x1B8C))
        assertEquals(1, p.r.m.ds.u8(0xA6AF))
        assertEquals(0, p.r.m.ds.u16(0x1B90))
        assertEquals(0, MenuDesc(p.r.m.ds, 0x1B7E).active)
    }

    /** One legion, status 1, mode 0: list (`3BE5`), `3C88..3C9F` box `1D0E`, then FF; mode FFFF returns 0 with no box. */
    @Test
    fun pickActedBox() {
        val p = pick(0, 0) { it.m.state().setLegionStatus(0, 1) } ?: return
        val m = p.r.m
        assertNull(p.result())
        m.assertBox(m.ds.cstr(0x1D0E))
        assertEquals(0xFFFF, m.ds.u16(0x1B90))
        m.click(160, 100)
        assertEquals(0xFF, p.result())

        val any = pick(0, 0xFFFF) { it.m.state().setLegionStatus(0, 1) } ?: return
        assertEquals(0, any.result())
    }

    /**
     * Two legions in Gaul, both status 1, mode 0: `A6AF` 0 -> list title 0 (`1B84 = 3·10 + 5 + 7 = 42`, not 52),
     * `3C1D` falls to `3C75`, n > 1 -> box `1D32` (not `1D0E`), then FF.
     */
    @Test
    fun pickAllActed() {
        val p = pick(4, 0, twoInGaul(1)) ?: return
        val m = p.r.m
        assertNull(p.result())
        assertEquals(0, m.ds.u8(0xA6AF))
        assertEquals(42, m.ds.u16(0x1B84))
        m.assertBox(m.ds.cstr(0x1D32))
        m.click(160, 100)
        assertEquals(0xFF, p.result())
    }

    /** 0.CSV legions 1, 2 in Gaul, status 0: `55EA(1B7E)`, `54C8` hotkey '2' -> `A6A2[1]`; `55FF` after. */
    @Test
    fun pickTwo() {
        val p = pick(4, 0, twoInGaul(0)) ?: return
        val m = p.r.m
        assertNull(p.result())
        assertEquals(0xFFFF, MenuDesc(m.ds, 0x1B7E).active)
        assertEquals(52, m.ds.u16(0x1B84))
        m.char('2')
        assertEquals(m.ds.u8(0xA6A3), p.result())
        assertEquals(2, p.result())
        assertEquals(0, MenuDesc(m.ds, 0x1B7E).active)
        assertEquals(0xFFFF, m.ds.u16(0x1B90))
    }

    /** `44E5` -> `8AF2`: the fill (0xD3, 0xA7 + yoff(' '))-(0x10A, … + 8) clears "999" before "7". */
    @Test
    fun numberBoxClears() {
        val r = mapHandoff { run ->
            waitInput(run.m)
            val s = run.m.state()
            s.treasury = 999
            showTalents(run.m)
            s.treasury = 7
            showTalents(run.m)
            waitInput(run.m)
        } ?: return
        val m = r.m
        val copy = GameMachine(DsImage(m.ds.bytes.copyOf()), m.assets, strategic = m.strategic)
        m.display.screen.pixels.copyInto(copy.display.screen.pixels)
        val background = m.display.screen.pixels.copyOf()
        m.char('x')
        copy.start { GameState(copy.ds).treasury = 7; showTalents(copy) }
        copy.tick()
        assertEquals(7, m.state().treasury)
        assertEquals(1, m.gfx.font().yOffsets[0])
        for (y in 0xA8..0xB0) for (x in 0xD3..0x10A) {
            assertEquals(copy.display.screen.get(x, y), m.display.screen.get(x, y), "at $x,$y")
        }
        val drawn = (0xA8..0xB0).flatMap { y -> (0xD3..0x10A).map { x -> y * 320 + x } }
        assertFalse(drawn.all { m.display.screen.pixels[it] == background[it] }, "\"7\" drawn")
    }

    /** GameHooks with Build Fleet recorded: 'b' in a panel's `54C8` proves the panel menu is waiting again. */
    private class Rec : GameHooks() {
        val calls = mutableListOf<String>()
        override suspend fun GameScheduler.buildFleet(m: GameMachine, loc: Int) { calls += "buildFleet($loc)" }
    }

    private class Cmd(val m: GameMachine, val hooks: Rec)

    /** MAIN's loop after [setup]; a click at ([x], [y]) opens the panel, 'l' -> `4065`, waiting in `54C8(1C0A, 0)`. */
    private fun command(x: Int = 145, y: Int = 117, setup: suspend GameScheduler.(MapRun) -> Unit = {}): Cmd? {
        val hooks = Rec()
        val r = mapLoop(hooks = hooks) { setup(it) } ?: return null
        r.m.click(x, y)
        r.m.char('l')
        return Cmd(r.m, hooks)
    }

    /** 0.CSV with [poke], the map redrawn; Pontus (8) at (234,90). */
    private fun pontus(poke: (GameMachine) -> Unit = {}) = command(234, 90) { run ->
        run.loadSave("0.CSV")
        poke(run.m)
        redrawMap(run.m, 0xFF)
    }

    /** 'c' is Continue in `1C0A` (`41F7`, false return): then 'b' reaches the panel's Build Fleet. */
    private fun Cmd.assertContinueToPanel(loc: Int) {
        m.char('c')
        m.char('b')
        assertEquals(listOf("buildFleet($loc)"), hooks.calls)
    }

    private fun GameMachine.rank(r: Int) = ds.w8(0x5971, r)

    /** Pixels of the inclusive rect. */
    private fun GameMachine.rect(x1: Int, y1: Int, x2: Int, y2: Int) =
        (y1..y2).flatMap { y -> (x1..x2).map { x -> display.screen.get(x, y) } }

    /** `8AF2` rects of `44E5` (0xD3, 0xA7, w 0x37) and `4510` (0xE1, 0x80, w 0x18), yoff(' ') 1, H 8. */
    private fun GameMachine.talentsRect() = rect(0xD3, 0xA8, 0x10A, 0xB0)
    private fun GameMachine.manpowerRect() = rect(0xE1, 0x81, 0xF9, 0x89)

    /** The two number boxes equal [showTalents] / [showManpower]([manpower]) drawn on a copy of this machine. */
    private fun GameMachine.assertNumbers(manpower: Int) {
        val copy = GameMachine(DsImage(ds.bytes.copyOf()), assets, strategic = strategic)
        display.screen.pixels.copyInto(copy.display.screen.pixels)
        copy.start { showTalents(copy); showManpower(copy, manpower) }
        copy.tick()
        assertEquals(copy.talentsRect(), talentsRect())
        assertEquals(copy.manpowerRect(), manpowerRect())
    }

    /**
     * Map-new, rank 1 (`595E[1]` 2 > `A6AE` 1), seed `1B0F/E6F9`: Italia, 'l', 'r', 'i' -> `4392(0, 0)`. The `4733` box
     * (`480B`) shows while the treasury is still 20 (`44AE` charges after it); then the Task 3 `raiseNewGame` vector,
     * treasury 0, and `44CA..44D8` redraw talents "0" and manpower 800. 'c' -> `4230` returns 0: Italia's menu again.
     */
    @Test
    fun raiseInfantry() {
        val c = command { it.m.rank(1); it.m.rng.seed(0x1B0F, 0xE6F9) } ?: return
        val m = c.m
        val s = m.state()
        m.char('r')
        m.char('i')
        m.assertBox("Fabius Hirrus is assigned\nto command II Ital")
        assertEquals(20, s.treasury)
        m.click(160, 100)
        assertEquals(
            listOf(0, 2, 4200, 0, 75, 2, 0, 12, 0, 800, 0),
            listOf(
                s.legionType(1), s.legionNumber(1), s.infantry(1), s.cavalry(1), s.legionCourage(1), s.legionStatus(1),
                s.legionLoc(1), s.commander(1), s.commanderState(12), s.manpower(0), s.treasury,
            ),
        )
        assertEquals(" Ital", s.legionName(1))
        m.assertNumbers(800)
        c.assertContinueToPanel(0)
    }

    /** Rank 1: 'c' -> `412E` box `1D9E`; 'a' -> `411E` box `1DD0` (rank < 6); 'n' -> `4148`, back in `1C0A`. */
    @Test
    fun raiseGates() {
        val c = command { it.m.rank(1) } ?: return
        val m = c.m
        val saved = SaveChunks.gather(m.ds)
        m.char('r')
        m.char('c')
        m.assertBox(m.ds.cstr(0x1D9E))
        m.click(160, 100)
        m.char('a')
        m.assertBox(m.ds.cstr(0x1DD0))
        m.click(160, 100)
        m.char('n')
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        c.assertContinueToPanel(0)
    }

    /** Esc in `1C1C` (0xFF -> `4148`) leaves the sub-menu; Esc in `1C0A` (`4095` -> `41F7`) leaves `4065`. Nothing written. */
    @Test
    fun raiseEsc() {
        val c = command { it.m.rank(1) } ?: return
        val m = c.m
        val saved = SaveChunks.gather(m.ds)
        m.char('r')
        m.esc()
        m.esc()
        m.char('b')
        assertEquals(listOf("buildFleet(0)"), c.hooks.calls)
        assertContentEquals(saved, SaveChunks.gather(m.ds))
    }

    /** `40CA`: `A6AE` == 12 -> `59D4(1C9C)`. */
    @Test
    fun allRaised() {
        val c = command { run -> (0 until 12).forEach { run.m.state().setLegionType(it, 0) } } ?: return
        c.m.char('r')
        assertEquals(12, c.m.ds.u8(0xA6AE))
        c.m.assertBox("All legions have been raised")
    }

    /**
     * 0.CSV, Pontus (8): legion 0 type 1, status 0. Rank 5: 'u' -> `3F97` `400F` box `1DD0`. Rank 6, treasury 150:
     * 'u' -> type 2, treasury 120, box name + `1E26`. 's' -> `453B` (6600 full: cavAdd 350, infAdd 1535; courage
     * 515950 / 6335 = 81; cost 1885·60 / 6600 = 17). Full case (type 1, 4200 / 300) -> box `1E74`, nothing written.
     */
    @Test
    fun strengthenAndUpgrade() {
        val c = pontus { it.state().setLegionStatus(0, 0); it.rank(5) } ?: return
        val m = c.m
        val s = m.state()
        assertEquals(listOf(1, 8, 150), listOf(s.legionType(0), s.legionLoc(0), s.treasury))
        m.char('u')
        m.assertBox(m.ds.cstr(0x1DD0))
        m.click(160, 100)
        assertEquals(1, s.legionType(0))
        m.rank(6)
        m.char('u')
        m.assertBox(s.legionName(0) + m.ds.cstr(0x1E26))
        assertEquals(listOf(2, 120), listOf(s.legionType(0), s.treasury))
        m.click(160, 100)
        assertEquals(listOf(4200, 250, 99, 1885, 40), listOf(s.infantry(0), s.cavalry(0), s.legionCourage(0), s.manpower(8), s.courage(8)))
        m.char('s')
        assertEquals(
            listOf(5735, 600, 81, 0, 103, 2),
            listOf(s.infantry(0), s.cavalry(0), s.legionCourage(0), s.manpower(8), s.treasury, s.legionStatus(0)),
        )
        m.assertNumbers(0)

        s.setLegionType(0, 1)
        s.setInfantry(0, 4200)
        s.setCavalry(0, 300)
        s.setLegionStatus(0, 0)
        val saved = SaveChunks.gather(m.ds)
        m.char('s')
        m.assertBox(m.ds.cstr(0x1E74))
        m.click(160, 100)
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        c.assertContinueToPanel(8)
    }

    /**
     * `4594 -> 4708`: the full case draws no number boxes. Treasury and manpower poked to 999 after the panel: 's'
     * leaves both rects as they were; control: 'u' (rank 5, box `1DD0`) then `4057` redraws the talents.
     */
    @Test
    fun strengthenFullNoNumbers() {
        val c = pontus {
            val s = it.state()
            s.setLegionStatus(0, 0)
            s.setCavalry(0, 300)
            it.rank(5)
        } ?: return
        val m = c.m
        val s = m.state()
        s.treasury = 999
        s.setManpower(8, 999)
        val talents = m.talentsRect()
        val manpower = m.manpowerRect()
        m.char('s')
        m.assertBox(m.ds.cstr(0x1E74))
        m.click(160, 100)
        assertEquals(talents, m.talentsRect())
        assertEquals(manpower, m.manpowerRect())
        m.char('u')
        m.click(160, 100)
        assertFalse(talents == m.talentsRect())
    }

    /** 'l' in `1C0A` -> `41EF`: `3F23`, `4280` (the legions-L box), click -> `41C3` `3CB0(0, 1D58)`; `1C0A` still waits. */
    @Test
    fun legionListFromMenu() {
        val c = command() ?: return
        val m = c.m
        m.char('l')
        m.checkGoldenRect("legions-L", 2, 76, 317, 123)
        m.click(145, 117)
        assertEquals(0xFFFF, m.ds.u16(0x1B90))
        m.checkGoldenRect("legion-command", 2, 0, 317, 42)
        assertEquals(0xFFFF, MenuDesc(m.ds, 0x1C0A).active)
        c.assertContinueToPanel(0)
    }

    /** [GameHooks] whose `08EF` chain counts its returns: [ended] stays 0 while `382A` waits. */
    private class Chain : GameHooks() {
        var ended = 0
        override suspend fun GameScheduler.localLegions(m: GameMachine, loc: Int) {
            localLegionMove(m, loc, this@Chain)
            ended++
        }
    }

    /** 0.CSV, legion 0 (Pontus) status 0, [poke], the map redrawn; MAIN's loop with [hooks]. */
    private fun pontusMap(noMouse: Boolean = false, hooks: GameHooks = GameHooks(), poke: (GameMachine) -> Unit = {}) =
        mapLoop(noMouse, hooks) { run ->
            run.loadSave("0.CSV")
            run.m.state().setLegionStatus(0, 0)
            poke(run.m)
            redrawMap(run.m, 0xFF)
        }

    /** A point of [loc] off its anchor, so a warp to the anchor is visible. */
    private fun GameMachine.offAnchor(loc: Int): Pair<Int, Int> {
        val (x, y) = anchor(ds, loc)
        return listOf(3 to 2, -3 to 2, 3 to -2, -3 to -2, 2 to 0, 0 to 2).map { (dx, dy) -> x + dx to y + dy }
            .first { (px, py) -> locationAt(px, py) == loc }
    }

    private fun GameMachine.pointer() = ds.u16(0xB6) to ds.u16(0xB8)

    /** Pixels within 10 of [loc]'s anchor (the mark, sprite #3 hotspot (2,9), lies inside). */
    private fun GameMachine.around(loc: Int) = anchor(ds, loc).let { (x, y) -> rect(x - 10, y - 10, x + 10, y + 10) }

    /**
     * 0.CSV, Pontus panel, 'l', 'm' -> `382A(0)`; click `anchor(9)` (Asia, status 1, no army): `3987..3A19` `+0E` = 1,
     * `+0C` = 9, `494A(9)` (song 1). `4065` returns FFFF, `6CB8` leaves through `6EFB` `494A(8)`: pointer at
     * `anchor(8)`, song 1 again, and 'b' no longer reaches the panel's Build Fleet.
     */
    @Test
    fun moveWithinRome() {
        val hooks = Rec()
        val r = mapLoop(hooks = hooks) { run ->
            run.loadSave("0.CSV")
            redrawMap(run.m, 0xFF)
        } ?: return
        val m = r.m
        val s = m.state()
        assertEquals(listOf(8, 0, 1), listOf(s.legionLoc(0), s.legionStatus(0), s.provinceStatus(9)))
        m.click(234, 90)
        m.char('l')
        m.char('m')
        r.songs.clear()
        val (x, y) = anchor(m.ds, 9)
        m.click(x, y)
        assertEquals(listOf(9, 1), listOf(s.legionLoc(0), s.legionStatus(0)))
        assertEquals(listOf(1, 1), r.songs)
        assertEquals(anchor(m.ds, 8), m.pointer())
        m.char('b')
        assertEquals(emptyList(), hooks.calls)
    }

    /** `08EF` chain, Esc in `382A` (`38FB`): exit `494A(FF)`, nothing written, pointer still at the right click. */
    @Test
    fun moveEsc() {
        val hooks = Chain()
        val m = (pontusMap(hooks = hooks) ?: return).m
        val at = m.offAnchor(8)
        m.click(at.first, at.second, 2)
        assertEquals(31, m.ds.u16(0x1B52))
        assertEquals(0, hooks.ended)
        val saved = SaveChunks.gather(m.ds)
        m.esc()
        assertEquals(1, hooks.ended)
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        assertEquals(listOf(8, 0), listOf(m.state().legionLoc(0), m.state().legionStatus(0)))
        assertEquals(at, m.pointer())
    }

    /**
     * `08EF` chain: Gaul (4, not a neighbour) and Mare (36, a sea neighbour with no free fleet) keep `382A` waiting;
     * a click on Pontus itself (`3913`) ends it with `494A(FF)`: nothing written, pointer at the click.
     */
    @Test
    fun moveIgnoresOthers() {
        val hooks = Chain()
        val m = (pontusMap(hooks = hooks) ?: return).m
        assertEquals(listOf(36, 7, 9, 20, 0xFF, 0xFF, 0xFF, 0xFF), neighbours(m.ds, 8))
        assertTrue((0 until 3).none { m.state().fleetLoc(it) == 36 })
        val start = m.offAnchor(8)
        m.click(start.first, start.second, 2)
        val saved = SaveChunks.gather(m.ds)
        for (loc in listOf(4, 36)) {
            val (x, y) = anchor(m.ds, loc)
            m.click(x, y)
            assertEquals(0, hooks.ended, "click on $loc")
        }
        m.click(start.first, start.second)
        assertEquals(1, hooks.ended)
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        assertEquals(start, m.pointer())
    }

    /**
     * MAIN right click on Pontus (`0863` -> `08EF`) with [GameHooks]: `3BAF(8, 0)` returns 0 at once, `3F23`,
     * `3EA3(0)` (`1B52` 31), `382A` marks 7, 9 and 20 (not 36, a sea without a free fleet; not 4); Esc -> `494A(FF)`
     * restores the box and the marks (the pointer is redrawn on the next `359B` pass, Q-BOOT-11).
     */
    @Test
    fun rightClickChain() {
        val m = (pontusMap() ?: return).m
        val box = m.rect(2, 0, 317, 31)
        val marked = listOf(7, 9, 20).map { m.around(it) }
        val unmarked = listOf(36, 4).map { m.around(it) }
        val (x, y) = anchor(m.ds, 8)
        m.click(x, y, 2)
        assertEquals(31, m.ds.u16(0x1B52))
        assertEquals(0, m.ds.u16(0x1B90))
        listOf(7, 9, 20).forEachIndexed { i, loc -> assertFalse(marked[i] == m.around(loc), "mark at $loc") }
        listOf(36, 4).forEachIndexed { i, loc -> assertEquals(unmarked[i], m.around(loc), "no mark at $loc") }
        assertFalse(box == m.rect(2, 0, 317, 31))
        m.esc()
        assertEquals(box, m.rect(2, 0, 317, 31))
        listOf(7, 9, 20).forEachIndexed { i, loc -> assertEquals(marked[i], m.around(loc), "mark gone at $loc") }
    }

    /** Keypad until the pointer is within a step of [loc]'s anchor, on [loc]. */
    private fun GameMachine.steer(loc: Int) {
        val (x, y) = anchor(ds, loc)
        hold(if (ds.s16(0xB6) < x) 1 else 2, 60, true) { kotlin.math.abs(ds.s16(0xB6) - x) < 8 }
        hold(if (ds.s16(0xB8) < y) 4 else 8, 60, true) { kotlin.math.abs(ds.s16(0xB8) - y) < 8 }
        assertEquals(loc, locationAt(ds.s16(0xB6), ds.s16(0xB8)))
    }

    /** No driver: keypad to Pontus, Space (panel), 'l', 'm' (`494A(8)` warps), keypad to Asia, Space -> moved. */
    @Test
    fun nomouseMove() {
        val m = (pontusMap(noMouse = true) ?: return).m
        assertEquals(0, m.ds.u16(0xBA))
        m.steer(8)
        m.key(GameAction.Char(' '.code))
        m.char('l')
        m.char('m')
        assertEquals(anchor(m.ds, 8), m.pointer())
        m.steer(9)
        m.key(GameAction.Char(' '.code))
        assertEquals(listOf(9, 1), listOf(m.state().legionLoc(0), m.state().legionStatus(0)))
    }

    /** Army 0 of 0.CSV poked: Carthago (`5222[1]` = 0x4FA7, formation.bin), at [loc], active (`+08` FFFF). */
    private fun GameMachine.army0(loc: Int) {
        ds.w8(0xC112 + 1, loc)
        ds.w16(0xC112 + 2, 1)
        ds.w16(0xC112 + 8, 0xFFFF)
    }

    /** [pontusMap] with [hooks] and [poke], then the Pontus panel, 'l', 'm': `382A(0)` waits for a target. */
    private fun moveFromPontus(hooks: ScriptedHooks, poke: (GameMachine) -> Unit = {}): GameMachine? {
        val m = (pontusMap(hooks = hooks, poke = poke) ?: return null).m
        m.click(234, 90)
        m.char('l')
        m.char('m')
        return m
    }

    private fun GameMachine.clickAnchor(loc: Int) = anchor(ds, loc).let { (x, y) -> click(x, y) }

    private fun GameMachine.armyActive0() = ds.u16(0xC112 + 8)

    private val formation = "An army from Carthago\ninvades Asia\nI Ital meets the enemy on\nthe field of battle."

    /**
     * `4BAC(0, 9, 1, 1918)` on formation.bin with `3D7C`, `3D80`, `3D86`, `3D8A` zeroed: `3D7C = 5222[+02 = 1]`,
     * `3D80 = 5222[9]`, `6738(1)` -> `C072`, `3D86 = 1918`, `3D8A = [3D8C]` (9 < 0x1B); `AC60` = the 9 pointers.
     */
    @Test
    fun armyBoxText() {
        val cap = capture("slice15/panels/formation.bin") ?: return
        var text: String? = null
        val r = mapHandoff { run ->
            cap.bytes.copyInto(run.m.ds.bytes)
            for (a in listOf(0x3D7C, 0x3D80, 0x3D86, 0x3D8A)) run.m.ds.w16(a, 0)
            text = armyBox(run.m, 0, 9, 1, GameState.LEGIONS)
            waitInput(run.m)
        } ?: return
        val ds = r.m.ds
        assertEquals(formation, text)
        assertEquals(formation, ds.cstr(0xAC60))
        assertEquals(listOf(0x4FA7, 0x4FE5, 0x1918, 0x3D03), listOf(0x3D7C, 0x3D80, 0x3D86, 0x3D8A).map { ds.u16(it) })
        assertEquals("I", ds.cstr(0xC072))
    }

    /**
     * docs/quirks.md Q-MOVE-01 with the hook defaults: army 0 in Asia (9). `3987` `+0E` = 1, `4B3F` box, `landBattle`
     * false -> `[bp-4]` = own (8): legion stays, army stays, `494A(8)`.
     */
    @Test
    fun Q_MOVE_01_movedBeforeFight() {
        val hooks = ScriptedHooks()
        val m = moveFromPontus(hooks) { it.army0(9) } ?: return
        val s = m.state()
        m.clickAnchor(9)
        m.assertBox(formation)
        assertEquals(emptyList(), hooks.calls)
        m.click(160, 100)
        assertEquals(listOf("landBattle(9,0,0)"), hooks.calls)
        assertEquals(listOf(8, 1), listOf(s.legionLoc(0), s.legionStatus(0)))
        assertEquals(0xFFFF, m.armyActive0())
        assertEquals(anchor(m.ds, 8), m.pointer())
    }

    /** `4B8C`: a won battle ends army 0 (`+08` = 0); Asia is Rome's, so the legion enters (si = FFFF). */
    @Test
    fun armyBeaten() {
        val hooks = ScriptedHooks(land = { _, _, _ -> true })
        val m = moveFromPontus(hooks) { it.army0(9) } ?: return
        val s = m.state()
        val prestige = s.prestige
        m.clickAnchor(9)
        m.click(160, 100)
        assertEquals(listOf("landBattle(9,0,0)"), hooks.calls)
        assertEquals(0, m.armyActive0())
        assertEquals(listOf(9, 1), listOf(s.legionLoc(0), s.legionStatus(0)))
        assertEquals(prestige, s.prestige)
    }

    /** Armenia (20) not Rome's, no revolt: `5F82` -> `parley(20, 0)` 0 -> stays in Pontus, moved; prestige as 0.CSV. */
    @Test
    fun parleyRefused() {
        val hooks = ScriptedHooks()
        val m = moveFromPontus(hooks) ?: return
        val s = m.state()
        assertEquals(listOf(0, 0, 121), listOf(s.provinceStatus(20), s.revolt(20), s.prestige))
        m.clickAnchor(20)
        assertEquals(listOf("parley(20,0)"), hooks.calls)
        assertEquals(listOf(8, 1, 121), listOf(s.legionLoc(0), s.legionStatus(0), s.prestige))
    }

    /** `parley` 1 -> `39C3`: 20 > 5 -> `7330(5)` (not 30 or 15); `+0C` = 20. */
    @Test
    fun parleyAccepted() {
        val hooks = ScriptedHooks(talk = { _, _ -> 1 })
        val m = moveFromPontus(hooks) ?: return
        val s = m.state()
        m.clickAnchor(20)
        assertEquals(listOf("parley(20,0)"), hooks.calls)
        assertEquals(listOf(20, 1, 126), listOf(s.legionLoc(0), s.legionStatus(0), s.prestige))
        assertEquals(0, s.provinceStatus(20))
    }

    /**
     * `5F9C` Armenia `+1B` 1: box numeral + name + `3FD5` + "Armenia" + `3FE2`, `landBattle(20, 0, FF)` true ->
     * `+19` 1, `+1D` 0, `+16` = `[5FC0]`, `53F8(20)`: navy 4 (poked home 20) dies, navy 3 (home 1) lives; then
     * prestige +5 and the legion enters.
     */
    @Test
    fun revoltPutDown() {
        val hooks = ScriptedHooks(land = { _, _, _ -> true })
        val m = moveFromPontus(hooks) {
            val s = it.state()
            s.setRevolt(20, 1)
            s.setFleetHome(4, 20)
            s.setTurnsInStatus(20, 7)
            s.setTributeRate(20, 3)
        } ?: return
        val s = m.state()
        val ds = m.ds
        assertEquals(listOf(1, 1), listOf(s.fleetHome(3), ds.u8(0x5FC0)))
        assertTrue(s.fleetActive(3) && s.fleetActive(4))
        m.clickAnchor(20)
        m.assertBox("I Ital" + ds.cstr(0x3FD5) + "Armenia" + ds.cstr(0x3FE2))
        assertEquals("\nto quell the rebellion, and meets\nthe rebel army on the battlefield.", ds.cstr(0x3FE2))
        m.click(160, 100)
        assertEquals(listOf("landBattle(20,0,255)"), hooks.calls)
        assertEquals(listOf(1, 0, 1), listOf(s.provinceStatus(20), ds.u8(0x526C + 32 * 20 + 0x1D), s.tributeRate(20)))
        assertEquals(0xFF, s.fleetStatus(4))
        assertTrue(s.fleetActive(3))
        assertEquals(listOf(20, 126), listOf(s.legionLoc(0), s.prestige))
    }
}
