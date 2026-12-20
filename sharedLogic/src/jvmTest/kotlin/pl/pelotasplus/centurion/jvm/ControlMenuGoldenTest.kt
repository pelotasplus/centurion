package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.NoHooks
import pl.pelotasplus.centurion.strategic.StrategicHooks
import pl.pelotasplus.centurion.strategic.controlMenu
import pl.pelotasplus.centurion.strategic.redrawMap
import pl.pelotasplus.centurion.strategic.waitInput
import pl.pelotasplus.centurion.timing.GameScheduler
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Game Control Menu `017f:1A8B`, Difficulty `1B32`, Fine Tuning `19BC`, About and New Game `752E`, opened as the map
 * loop does: one `359B` read (Esc), then `1A8B`. Goldens and DS dumps: golden/README.md (slices 15–18). Descriptors
 * `DS:05A6`/`05B8`/`05CA`/`05DC` (labels, hotkeys) read from `captures/slice15/panels/map-new.bin`.
 */
class ControlMenuGoldenTest {
    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

    private class Menu {
        var quit: Boolean? = null
        lateinit var m: GameMachine
    }

    /** [mapHandoff], then [before], `359B`, `1A8B`; the machine waits in `359B` on return. */
    private fun menu(
        noMouse: Boolean = false,
        hooks: StrategicHooks = NoHooks,
        before: suspend GameScheduler.(MapRun) -> Unit = {},
    ): Menu? {
        val menu = Menu()
        menu.m = mapHandoff(noMouse) { run ->
            before(run)
            waitInput(run.m)
            menu.quit = controlMenu(run.m, hooks)
        }?.m ?: return null
        return menu
    }

    private fun GameMachine.check(name: String) {
        val argb = display.screen.toArgb(display.dac.toPalette())
        assertNull(compareGolden(argb, File(goldenDir, "$name.png").path), name)
        println("$name: %,d/%,d pixels equal".format(Locale.ROOT, argb.size, argb.size))
    }

    private fun GameMachine.key(a: GameAction) {
        post(a)
        repeat(3) { tick() }
    }

    private fun GameMachine.char(c: Char) = key(GameAction.Char(c.code))

    private fun capture(path: String): DsImage? = TestData.reDirOrSkip()?.let { DsImage(File(it, "captures/$path").readBytes()) }

    private fun GameMachine.difficulty() = List(4) { ds.u8(0x48E + it) }

    @Test
    fun controlMenuGolden() {
        val r = menu() ?: return
        val m = r.m
        m.post(GameAction.PointerMove(155, 92))
        m.tick()
        m.key(GameAction.Cancel)
        assertEquals(27, m.ds.u8(0xC07F))
        assertEquals(2, m.ds.u8(0x68A))
        assertTrue(m.cursor.visible)
        m.check("control-menu")
        val cap = capture("slice15/panels/control-menu.bin") ?: return
        assertEquals(cap.u8(0xC07F), m.ds.u8(0xC07F))
        assertEquals(cap.u8(0x68A), m.ds.u8(0x68A))
        assertEquals(cap.u16(0x686), m.ds.u16(0x686))
        assertEquals(cap.u16(0x680) to cap.u16(0x682), m.ds.u16(0x680) to m.ds.u16(0x682))
    }

    @Test
    fun difficultyAndFineTuningMenus() {
        val r = menu() ?: return
        val m = r.m
        m.post(GameAction.PointerMove(155, 92))
        m.tick()
        m.key(GameAction.Cancel)
        m.char('d')
        m.check("difficulty-menu")
        m.char('f')
        m.check("finetuning-menu")
        assertNull(r.quit)
    }

    /** Box (76,48,242,150): `tools/panel.py msgbox` on map-new.bin with `DS:05EE + DS:046E`. Map state from about.bin. */
    @Test
    fun about() {
        val cap = capture("slice16/panels/about.bin") ?: return
        val r = menu { run ->
            SaveChunks.scatter(run.m.ds, SaveChunks.gather(cap))
            redrawMap(run.m, 0xFF)
        } ?: return
        val m = r.m
        m.key(GameAction.Cancel)
        m.char('a')
        assertTrue(m.ds.cstr(0xAC60).startsWith("CENTURION\nDefender of Rome"))
        assertEquals(m.ds.cstr(0x5EE) + m.ds.cstr(0x46E), m.ds.cstr(0xAC60))
        assertEquals(cap.cstr(0xAC60), m.ds.cstr(0xAC60))
        assertEquals(false, m.cursor.visible)
        assertEquals(125 to 114, m.ds.u16(0x680) to m.ds.u16(0x682))
        m.check("about")
    }

    @Test
    fun noMouseControl() {
        val r = menu(noMouse = true) ?: return
        val m = r.m
        m.key(GameAction.Cancel)
        assertEquals(0, m.ds.u16(0xBA))
        assertEquals(1, m.ds.u8(0x68A))
        assertEquals(false, m.cursor.visible)
        m.check("nomouse-control")
    }

    /** One step per tap: press (A5 = 1 on the first), release next tick, then 10 ticks (the `5901` step period). */
    private fun GameMachine.tap(bits: Int) {
        post(GameAction.Direction(bits, true)); tick()
        post(GameAction.Direction(bits, false))
        repeat(11) { tick() }
    }

    /** The lit item's 5x3 mark (`585B`, no mouse): colour 8 at (x1 + 6 + 2, y1 + 23 + 10k + 3). */
    private fun GameMachine.lit(): List<Int> = (0 until 7).filter { display.screen.get(89, 105 + 10 * it) == 8 }

    /** Items whose label row (x1 + 6 + 11.., y1 + 23 + 10k..+9) holds the lit colour 0x0F (`585B`, mouse). */
    private fun GameMachine.litLabels(count: Int): List<Int> {
        val lit = tables.map(ds.u8(0x9B6A) and 0x3F, 0x0F)
        return (0 until count).filter { k ->
            (98..219).any { x -> (102 + 10 * k until 112 + 10 * k).any { y -> display.screen.get(x, y) == lit } }
        }
    }

    @Test
    fun noMouseCursor() {
        val r = menu(noMouse = true) ?: return
        val m = r.m
        m.key(GameAction.Cancel)
        m.tap(4)
        m.tap(4)
        assertEquals(listOf(2), m.lit())
        m.check("nomouse-cursor")
        val cap = capture("slice17/panels/nomouse-cursor.bin") ?: return
        assertEquals(listOf(0xA2, 0xA3, 0xA5).map { cap.u8(it) }, listOf(m.ds.u8(0xA2), m.ds.u8(0xA3), m.ds.u8(0xA5)), "A2 A3 A5")
    }

    @Test
    fun noMouseWrap() {
        val r = menu(noMouse = true) ?: return
        val m = r.m
        m.key(GameAction.Cancel)
        m.tap(8)
        assertEquals(listOf(6), m.lit())
        m.check("nomouse-wrap-up")
        m.tap(4)
        assertEquals(listOf(0), m.lit())
        m.check("nomouse-wrap-down")
    }

    /** `slice18/panels/nomouse-ticks.txt`: Down held (A2 = 4, A5 = 1), moves 10 ticks apart, 6 wraps to 0. */
    @Test
    fun noMouseHeldTicks() {
        val r = menu(noMouse = true) ?: return
        val m = r.m
        m.key(GameAction.Cancel)
        m.post(GameAction.Direction(4, true))
        m.tick()
        assertEquals(4 to 1, m.ds.u8(0xA2) to m.ds.u8(0xA5))
        val moves = mutableListOf(m.ticks to m.lit().single())
        // 7 steps of 10 ticks; the cap turns a stalled cursor into a failure.
        val cap = m.ticks + 200
        while (moves.size < 8) {
            assertTrue(m.ticks < cap, "cursor stalled at ${moves.map { it.second }}")
            m.tick()
            val now = m.lit().single()
            if (now == moves.last().second) continue
            moves += m.ticks to now
            if (now == 0) m.check("nomouse-wrap-down")
        }
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 0, 1), moves.map { it.second })
        assertEquals(List(7) { 10L }, moves.zipWithNext { a, b -> b.first - a.first })
    }

    /** `752E`: NEWGAME.LZW into `DS:AC60` (`757E..7592`) and scattered, no question, no redraw. */
    @Test
    fun newGameRestoresNewgame() {
        val r = menu { run -> SaveChunks.scatter(run.m.ds, TestData.readGameFile(run.dir, "0.CSV")) } ?: return
        val m = r.m
        val before = m.display.screen.pixels.copyOf()
        m.key(GameAction.Cancel)
        m.char('n')
        assertEquals(false, r.quit)
        assertContentEquals(m.strategic.newGame, SaveChunks.gather(m.ds))
        assertContentEquals(m.strategic.newGame, m.ds.bytes.copyOfRange(0xAC60, 0xAC60 + SaveChunks.SIZE))
        assertTrue(!before.contentEquals(m.display.screen.pixels), "menu left on screen for the caller's redraw")
    }

    /** Item 5: `5C20(DS:0672)` "Really Quit?", Yes -> -1. */
    @Test
    fun quitYes() {
        val r = menu() ?: return
        r.m.key(GameAction.Cancel)
        r.m.char('q')
        assertEquals("Really Quit?", r.m.ds.cstr(0x672))
        assertNull(r.quit)
        r.m.char('y')
        assertEquals(true, r.quit)
    }

    @Test
    fun quitNo() {
        val r = menu() ?: return
        r.m.key(GameAction.Cancel)
        r.m.char('q')
        assertNull(r.quit)
        r.m.char('n')
        assertEquals(false, r.quit)
    }

    /** `1B85..1B8F`: Senator (item 2) sets all four bytes `DS:048E..0491`. */
    @Test
    fun difficultyPickSetsAll() {
        val r = menu() ?: return
        r.m.key(GameAction.Cancel)
        r.m.char('d')
        r.m.char('s')
        assertEquals(listOf(2, 2, 2, 2), r.m.difficulty())
        assertEquals(false, r.quit)
    }

    /**
     * `19BC`: Land Battle (0) opens `DS:05DC` titled `A64C` = label + `DS:0426`; Emperor (3) sets `048E` only
     * (`1A43`). Back in `1B32` the bytes differ, so Fine Tuning (4) is lit (`1BA6..1BC1`).
     */
    @Test
    fun fineTuningSetsOneArea() {
        val r = menu() ?: return
        val m = r.m
        m.post(GameAction.PointerMove(20, 20))
        m.tick()
        m.key(GameAction.Cancel)
        m.char('d')
        m.char('f')
        m.char('l')
        assertEquals("Land Battle Difficulty Menu", m.ds.cstr(0xA64C))
        m.char('e')
        assertEquals(listOf(3, 0, 0, 0), m.difficulty())
        m.char('r')
        m.char('s')
        assertEquals(listOf(3, 2, 0, 0), m.difficulty())
        assertEquals("Racing Chariots Difficulty Menu", m.ds.cstr(0xA64C))
        m.key(GameAction.Cancel)
        assertNull(r.quit)
        assertEquals(listOf(4), m.litLabels(6))
        m.char('c')
        assertEquals(false, r.quit)
        assertEquals(listOf(3, 2, 0, 0), m.difficulty())
    }

    @Test
    fun saveAndLoadCallHooks() {
        val calls = mutableListOf<String>()
        val hooks = object : StrategicHooks {
            override suspend fun GameScheduler.save(m: GameMachine) { calls += "save" }
            override suspend fun GameScheduler.load(m: GameMachine) { calls += "load" }
        }
        val r = menu(hooks = hooks) ?: return
        r.m.key(GameAction.Cancel)
        r.m.char('s')
        assertEquals(listOf("save"), calls)
        assertEquals(false, r.quit)
        val r2 = menu(hooks = hooks) ?: return
        r2.m.key(GameAction.Cancel)
        r2.m.char('l')
        assertEquals(listOf("save", "load"), calls)
        assertEquals(false, r2.quit)
    }
}
