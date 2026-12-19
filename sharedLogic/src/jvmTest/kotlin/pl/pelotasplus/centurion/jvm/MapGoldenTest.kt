package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.bootInit
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.anchor
import pl.pelotasplus.centurion.strategic.redrawMap
import pl.pelotasplus.centurion.strategic.strategic
import pl.pelotasplus.centurion.timing.GameScheduler
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Map redraw `017f:494A` against `golden/` (provenance in golden/README.md) and slice15 DS dumps. */
class MapGoldenTest {
    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

    private class Run(val m: GameMachine, val dir: File, val songs: MutableList<Int>)

    /**
     * As BootStateTest (seed 4, Enter at tick 100, no other key) with strategic assets, then MAIN `07D0`
     * (`DS:9AFA = DI = 0`, fill, `494A(0)`, `1CCE`) and the first `359B` iteration's `1BE6(B6, B8)`, then [after].
     * [after] runs to its first wait before this returns.
     */
    private fun handoff(after: suspend GameScheduler.(Run) -> Unit = {}): Run? {
        val dir = TestData.dataDirOrSkip() ?: return null
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
        val songs = mutableListOf<Int>()
        val sink = object : MusicSink {
            override fun play(song: Int) { songs += song }
            override fun stop() {}
        }
        val m = GameMachine(ds, GameAssets.boot(ready), sink, GameAssets.strategic(ready))
        val r = Run(m, dir, songs)
        var outcome: BootOutcome? = null
        m.start {
            outcome = bootInit(m)
            songs.clear()
            m.ds.w16(0x9AFA, 0)
            m.gfx.fill(0, 0, 319, 199)
            redrawMap(m, 0)
            m.cursor.show()
            m.cursor.move(m.ds.u16(0xB6), m.ds.u16(0xB8))
            after(r)
        }
        while (m.ticks < 99) m.tick()
        m.post(GameAction.Confirm)
        m.tick()
        while (outcome == null) m.tick()
        assertEquals(BootOutcome.EnterStrategicMap, outcome)
        return r
    }

    private fun Run.argb() = m.display.screen.toArgb(m.display.dac.toPalette())

    private fun Run.check(name: String) {
        val argb = argb()
        assertNull(compareGolden(argb, File(goldenDir, "$name.png").path), name)
        println("$name: %,d/%,d pixels equal".format(Locale.ROOT, argb.size, argb.size))
    }

    /** Inclusive rect of the screen against the same rect of a 320x200 golden. */
    private fun Run.checkRect(name: String, x1: Int, y1: Int, x2: Int, y2: Int) {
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
        val r = handoff() ?: return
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
        val r = handoff { run ->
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
        val r = handoff { run ->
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
        fun atTurn(t: Int) = handoff { run ->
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

    /** docs/quirks.md Q-MAP-03: `494A` ends with `5D29(1)` (chani L4040) on every call. */
    @Test
    fun Q_MAP_03_songPerRedraw() {
        var first: List<Int>? = null
        val r = handoff { run ->
            first = run.songs.toList()
            redrawMap(run.m, 0xFF)
            redrawMap(run.m, 0)
        } ?: return
        assertEquals(listOf(1), first)
        assertEquals(listOf(1, 1, 1), r.songs)
    }
}
