package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.bootInit
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.data.Sha256
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.locationAt
import pl.pelotasplus.centurion.strategic.locationClick
import pl.pelotasplus.centurion.strategic.nameBox
import pl.pelotasplus.centurion.strategic.redrawMap
import pl.pelotasplus.centurion.strategic.strategic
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
 * Location map `017f:6C67`, message box `59D4` and name box `720B`. Vectors and the grid hash were decoded from
 * `captures/slice15/panels/map-new.bin` (RLE `DS:3A96`); box rects from `tools/panel.py msgbox` on the slice15 DS.
 */
class MapBoxesTest {
    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

    /** As MapGoldenTest.handoff (seed 4, Enter at tick 100, `494A(0)`, pointer at (125,114)), then [after]. */
    private fun handoff(noMouse: Boolean = false, after: suspend GameScheduler.(GameMachine) -> Unit = {}): GameMachine? {
        val dir = TestData.dataDirOrSkip() ?: return null
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL"))
            .also { MainStartup.apply(it, BootOptions(biosTicks = 4, noMouse = noMouse)) }
        val m = GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready))
        var outcome: BootOutcome? = null
        m.start {
            outcome = bootInit(m)
            m.ds.w16(0x9AFA, 0)
            m.gfx.fill(0, 0, 319, 199)
            redrawMap(m, 0)
            m.cursor.show()
            m.cursor.move(m.ds.u16(0xB6), m.ds.u16(0xB8))
            after(m)
        }
        while (m.ticks < 99) m.tick()
        m.post(GameAction.Confirm)
        m.tick()
        while (outcome == null) m.tick()
        assertEquals(BootOutcome.EnterStrategicMap, outcome)
        return m
    }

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
}
