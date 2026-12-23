package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.anchor
import pl.pelotasplus.centurion.strategic.redrawMap
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Map redraw `017f:494A` against `golden/` (provenance in golden/README.md) and slice15 DS dumps. */
class MapGoldenTest {
    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

    private fun MapRun.argb() = m.display.screen.toArgb(m.display.dac.toPalette())

    private fun MapRun.check(name: String) {
        val argb = argb()
        assertNull(compareGolden(argb, File(goldenDir, "$name.png").path), name)
        println("$name: %,d/%,d pixels equal".format(Locale.ROOT, argb.size, argb.size))
    }

    /** Inclusive rect of the screen against the same rect of a 320x200 golden. */
    private fun MapRun.checkRect(name: String, x1: Int, y1: Int, x2: Int, y2: Int) {
        val img = ImageIO.read(File(goldenDir, "$name.png"))
        val argb = argb()
        for (y in y1..y2) for (x in x1..x2) {
            assertEquals(img.getRGB(x, y) and 0xFFFFFF, argb[y * 320 + x] and 0xFFFFFF, "$name at $x,$y")
        }
        val n = (x2 - x1 + 1) * (y2 - y1 + 1)
        println("$name ($x1,$y1)-($x2,$y2): %,d/%,d pixels equal".format(Locale.ROOT, n, n))
    }

    private fun mapNewDs(): DsImage? {
        val re = TestData.reDirOrSkip() ?: return null
        return DsImage(File(re, "captures/slice15/panels/map-new.bin").readBytes())
    }

    @Test
    fun mapNew() {
        val r = mapHandoff() ?: return
        r.check("map-new")
        assertEquals("275 BC", r.m.ds.cstr(0xAC60))
        assertEquals(0x137 to 0xB9, r.m.ds.u16(0xC0) to r.m.ds.u16(0xC2))
        val cap = mapNewDs() ?: return
        assertEquals(cap.cstr(0xAC60), r.m.ds.cstr(0xAC60))
        assertEquals(cap.u16(0xC0) to cap.u16(0xC2), r.m.ds.u16(0xC0) to r.m.ds.u16(0xC2))
    }

    /** docs/quirks.md Q-INPUT-01: `494A(0)` warps to `DS:1AB8` (125,114, map-new.bin); the next host move wins. */
    @Test
    fun Q_INPUT_01_anchorWarp() {
        var afterTick: Pair<Int, Int>? = null
        var afterNoWarp: Pair<Int, Int>? = null
        val r = mapHandoff { run ->
            nextTick()
            run.m.mouse.poll()
            afterTick = run.m.ds.u16(0xB6) to run.m.ds.u16(0xB8)
            redrawMap(run.m, 0xFF)
            afterNoWarp = run.m.ds.u16(0xB6) to run.m.ds.u16(0xB8)
        } ?: return
        val m = r.m
        assertEquals(125 to 114, anchor(m.ds, 0))
        assertEquals(125 to 114, m.ds.u16(0xB6) to m.ds.u16(0xB8))
        assertEquals(125 to 114, m.mouse.x to m.mouse.y)
        m.post(GameAction.PointerMove(200, 50))
        m.tick()
        assertEquals(200 to 50, m.mouse.x to m.mouse.y)
        assertEquals(200 to 50, afterTick)
        assertEquals(200 to 50, afterNoWarp)
    }

    @Test
    fun map0csv() {
        val r = mapHandoff { run ->
            SaveChunks.scatter(run.m.ds, TestData.readGameFile(run.dir, "0.CSV"))
            redrawMap(run.m, 0xFF)
        } ?: return
        r.check("map-0csv")
        assertEquals("238 BC", r.m.ds.cstr(0xAC60))
        val re = TestData.reDirOrSkip() ?: return
        val cap = DsImage(File(re, "captures/slice15/panels/0csv-map.bin").readBytes())
        assertEquals(cap.cstr(0xAC60), r.m.ds.cstr(0xAC60))
        assertEquals(cap.u16(0xB6) to cap.u16(0xB8), r.m.ds.u16(0xB6) to r.m.ds.u16(0xB8))
        assertEquals(cap.u16(0xB6) to cap.u16(0xB8), r.m.ds.u16(0x680) to r.m.ds.u16(0x682))
    }

    /** docs/quirks.md Q-TURN-05: `4A24` writes "0 AD" for turn 275 (captures slice3, listing L4039–4042). */
    @Test
    fun Q_TURN_05_zeroAd() {
        fun atTurn(t: Int) = mapHandoff { run ->
            run.m.ds.w16(0x634C, t)
            redrawMap(run.m, 0xFF)
        }
        val r = atTurn(275) ?: return
        assertEquals("0 AD", r.m.ds.cstr(0xAC60))
        r.checkRect("date-0ad", 277, 2, 317, 18)
        val r1 = atTurn(1) ?: return
        assertEquals("274 BC", r1.m.ds.cstr(0xAC60))
        r1.checkRect("date-274bc", 277, 2, 317, 18)
    }

    /** docs/quirks.md Q-MAP-03: `494A` ends with `5D29(1)` (`4A13..4A16`), which does nothing while song 1 is current. */
    @Test
    fun Q_MAP_03_redrawsDoNotRestartTheSong() {
        val r = mapHandoff { run ->
            redrawMap(run.m, 0xFF)
            redrawMap(run.m, 0)
        } ?: return
        assertEquals(listOf(1), r.events)
    }

    /** docs/quirks.md Q-MAP-03: opening a province stops the song (`0866`), so the redraw on leaving starts it again. */
    @Test
    fun Q_MAP_03_aProvincePanelRestartsTheSong() {
        val r = mapLoop { run ->
            run.loadSave("0.CSV")
            redrawMap(run.m, 0xFF)
        } ?: return
        val m = r.m
        val (x, y) = anchor(m.ds, 11)
        m.click(x, y)
        assertEquals(listOf(1, STOP), r.events, "the panel is open")
        m.char('c')
        assertEquals(listOf(1, STOP, 1), r.events)
    }
}
