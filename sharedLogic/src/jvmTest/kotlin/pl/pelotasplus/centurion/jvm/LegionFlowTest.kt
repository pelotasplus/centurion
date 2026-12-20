package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.localLegionList
import pl.pelotasplus.centurion.strategic.moveLegionBox
import pl.pelotasplus.centurion.strategic.pickLegion
import pl.pelotasplus.centurion.strategic.restoreListBox
import pl.pelotasplus.centurion.strategic.showTalents
import pl.pelotasplus.centurion.strategic.waitInput
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Local legion lists, the picker `3BAF`, Move Legion's box and `8AF2` (Task 5). */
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
}
