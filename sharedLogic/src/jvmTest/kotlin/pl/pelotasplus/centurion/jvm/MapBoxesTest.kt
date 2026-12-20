package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.bootInit
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.data.Sha256
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.locationAt
import pl.pelotasplus.centurion.strategic.locationClick
import pl.pelotasplus.centurion.strategic.nameBox
import pl.pelotasplus.centurion.strategic.yesNo
import pl.pelotasplus.centurion.timing.GameScheduler
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Location map `017f:6C67`, message box `59D4`, name box `720B` and yes/no box `5C20`. Vectors and the grid hash were decoded from
 * `captures/slice15/panels/map-new.bin` (RLE `DS:3A96`); box rects from `tools/panel.py msgbox` on the slice15 DS.
 */
class MapBoxesTest {
    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

    /** [mapHandoff] reduced to its machine. */
    private fun handoff(noMouse: Boolean = false, after: suspend GameScheduler.(GameMachine) -> Unit = {}) =
        mapHandoff(noMouse) { after(it.m) }?.m

    private fun machine(): GameMachine? {
        val dir = TestData.dataDirOrSkip() ?: return null
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
        return GameMachine(OvlDgroup.load(ready.files.getValue("OVL0.OVL")), GameAssets.boot(ready))
    }

    private fun GameMachine.check(name: String) {
        val argb = display.screen.toArgb(display.dac.toPalette())
        assertNull(compareGolden(argb, File(goldenDir, "$name.png").path), name)
        println("$name: %,d/%,d pixels equal".format(Locale.ROOT, argb.size, argb.size))
    }

    private fun GameMachine.click() {
        post(GameAction.PointerButton(1, true)); tick()
        post(GameAction.PointerButton(1, false))
        repeat(3) { tick() }
    }

    /** Bevel `3134` edges: top row 0x0F, bottom row 0, side columns 8 between them. */
    private fun GameMachine.assertBevel(x1: Int, y1: Int, x2: Int, y2: Int) {
        val fb = display.screen
        for (x in x1..x2) {
            assertEquals(0x0F, fb.get(x, y1), "top $x")
            assertEquals(0, fb.get(x, y2), "bottom $x")
        }
        for (y in y1 + 2 until y2 - 1) {
            assertEquals(8, fb.get(x1, y), "left $y")
            assertEquals(8, fb.get(x2, y), "right $y")
            assertEquals(0x1A, fb.get(x1 + 2, y), "fill $y")
        }
    }

    /** Every pixel differing from [before] lies in the box or the hidden pointer's 24x16 save-under at (125,114). */
    private fun GameMachine.assertOnlyBoxChanged(before: ByteArray, x1: Int, y1: Int, x2: Int, y2: Int) {
        val px = display.screen.pixels
        for (i in px.indices) if (px[i] != before[i]) {
            val x = i % 320; val y = i / 320
            assertTrue(x in x1..x2 && y in y1..y2 || x in 125 until 125 + 24 && y in 114 until 114 + 16, "($x,$y)")
        }
    }

    @Test
    fun locationVectors() {
        val m = machine() ?: return
        val v = listOf(
            90 to 80 to 4, 91 to 80 to 0xFF, 92 to 80 to 11, 100 to 120 to 32, 125 to 114 to 0, 0 to 0 to 35,
            311 to 185 to 0xFF, 160 to 150 to 31, 155 to 92 to 13, 171 to 144 to 31,
            52 to 76 to 0xFE, 50 to 74 to 0xFE, 51 to 75 to 0xFE, 55 to 76 to 0xFE,
        )
        for ((p, loc) in v) assertEquals(loc, m.locationAt(p.first, p.second), "$p")
    }

    @Test
    fun locationGridHash() {
        val m = machine() ?: return
        val grid = ByteArray(320 * 200) { m.locationAt(it % 320, it / 320).toByte() }
        assertEquals(2999, grid.count { it == 0xFF.toByte() })
        assertEquals(6, grid.count { it == 0xFE.toByte() })
        assertEquals("4c357af14d8f2d445b24f7e54fc63086e651599ad6859822ed6097203bf40ce8", Sha256.hex(grid))
    }

    @Test
    fun nameBox31() {
        var done = false
        val m = handoff { m ->
            nameBox(m, 31)
            done = true
        } ?: return
        assertEquals("Mare Adriaticum", m.ds.cstr(0xAC60))
        m.check("namebox-31")
        m.click()
        assertTrue(done)
        assertEquals(125 to 114, m.ds.u16(0x680) to m.ds.u16(0x682))
        m.check("map-new")
    }

    /** docs/quirks.md Q-MAP-02: `6C67` cell 0xFE shows `DS:[57BC]` and returns 0xFF; rect (60,70,258,128) via panel.py. */
    @Test
    fun Q_MAP_02_easterEgg() {
        var before: ByteArray? = null
        var loc = -1
        val m = handoff { m ->
            before = m.display.screen.pixels.copyOf()
            loc = locationClick(m, 52, 76)
        } ?: return
        m.assertBevel(60, 70, 258, 128)
        m.assertOnlyBoxChanged(before!!, 60, 70, 258, 128)
        m.click()
        assertEquals(0xFF, loc)
        assertContentEquals(before, m.display.screen.pixels)
        m.check("map-new")
    }

    /** No driver (`DS:00BA = 0`): `DS:3E40` stays `3E16`; name box 31 rect (101,81,217,117) via panel.py with it. */
    @Test
    fun noMouseFooter() {
        var before: ByteArray? = null
        var done = false
        val m = handoff(noMouse = true) { m ->
            before = m.display.screen.pixels.copyOf()
            nameBox(m, 31)
            done = true
        } ?: return
        assertEquals(0, m.ds.u16(0xBA))
        assertEquals("Hit any key to continue", m.ds.cstr(m.ds.u16(0x3E40)))
        m.assertBevel(101, 81, 217, 117)
        m.assertOnlyBoxChanged(before!!, 101, 81, 217, 117)
        m.post(GameAction.Confirm)
        repeat(3) { m.tick() }
        assertTrue(done)
        assertContentEquals(before, m.display.screen.pixels)
    }

    /** SHA-256 of the box (115,81)-(203,117), row by row. */
    private fun GameMachine.boxHash(): String {
        val fb = display.screen
        return Sha256.hex(ByteArray(89 * 37) { fb.get(115 + it % 89, 81 + it / 89).toByte() })
    }

    /**
     * Expected box pixels: `tools/panel.py`'s `yesno` (5C20) on `captures/slice15/panels/map-new.bin`, text `DS:0172`;
     * with a mouse then `cursor` (pointer at (125,114); map-new.bin's DS:0686 = 0xFFFF, shown, and 54C8 shows it); without (DS:00BA = 0) then
     * `draw_item(3E5A, 1, lit)` (No, the start item). Points: frame top 0x0F / side 8, fill 0x1A, text 0x0F on row
     * y1 + 8, Yes and No labels (0x0F when lit).
     */
    private fun GameMachine.assertYesNoPixels(noMouse: Boolean) {
        val fb = display.screen
        val pts = listOf(115 to 81 to 0x0F, 115 to 82 to 8, 117 to 83 to 0x1A, 134 to 89 to 0x0F, 140 to 102 to 0)
        for ((p, c) in pts) assertEquals(c, fb.get(p.first, p.second), "$p")
        assertEquals(if (noMouse) 0x0F else 0, fb.get(176, 102), "No label")
        val sha = if (noMouse) "25e8119d8eacd13aba155267d6cae50424603fb172429a1fc90f31493f1916a0"
        else "bce7021eab03dda3c15c590a093ba6e6b92c3d4a8573cda641ae7f64d08ef2a0"
        assertEquals(sha, boxHash(), "box")
    }

    /** Yes/no `5C20` on "Really Quit?" (`DS:0172`, pushed at `017f:0960`); [key] answers it. */
    private fun reallyQuit(key: GameAction, noMouse: Boolean = false): Boolean? {
        var before: ByteArray? = null
        var result: Boolean? = null
        val m = handoff(noMouse) { m ->
            before = m.display.screen.pixels.copyOf()
            result = yesNo(m, m.ds.cstr(0x172))
        } ?: return null
        // Descriptor DS:3E5A and items 3E42 / 3E4E as built: panel.py yesno on map-new.bin.
        val ds = m.ds
        assertEquals(listOf(115, 81, 203, 117), List(4) { ds.s16(0x3E5A + 2 * it) }, "box")
        assertEquals(listOf(14, 20, 42, 30), List(4) { ds.s16(0x3E46 + 2 * it) }, "Yes")
        assertEquals(listOf(50, 20, 74, 30), List(4) { ds.s16(0x3E52 + 2 * it) }, "No")
        assertEquals('Y'.code to 'N'.code, ds.u8(0x3E44) to ds.u8(0x3E50), "hotkeys")
        assertEquals(2 to 0, ds.u8(0x3E68) to ds.u8(0x3E69), "count, flag")
        m.assertOnlyBoxChanged(before!!, 115, 81, 203, 117)
        m.assertYesNoPixels(noMouse)
        assertNull(result)
        m.post(key)
        repeat(3) { m.tick() }
        assertContentEquals(before, m.display.screen.pixels)
        if (!noMouse) m.check("map-new")
        return result
    }

    @Test
    fun yesNo_y() {
        val r = reallyQuit(GameAction.Char('y'.code)) ?: return
        assertTrue(r)
    }

    @Test
    fun yesNo_n() {
        val r = reallyQuit(GameAction.Char('n'.code)) ?: return
        assertEquals(false, r)
    }

    @Test
    fun yesNo_esc() {
        val r = reallyQuit(GameAction.Cancel) ?: return
        assertEquals(false, r)
    }

    /** No driver: `54C8(3E5A, 1)` starts the light on No, so Enter answers No. */
    @Test
    fun yesNo_noMouseConfirm() {
        val r = reallyQuit(GameAction.Confirm, noMouse = true) ?: return
        assertEquals(false, r)
    }
}
