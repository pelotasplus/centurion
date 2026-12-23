package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.RecordingHooks
import pl.pelotasplus.centurion.strategic.anchor
import pl.pelotasplus.centurion.strategic.italiaPanel
import pl.pelotasplus.centurion.strategic.provincePanel
import pl.pelotasplus.centurion.strategic.redrawMap
import pl.pelotasplus.centurion.strategic.waitInput
import pl.pelotasplus.centurion.text.TextLayout
import pl.pelotasplus.centurion.timing.GameScheduler
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Panel loops `7366` / `6CB8` driven by keys, without goldens. */
class PanelFlowTest {
    private class Flow(val r: MapRun, val hooks: RecordingHooks, val done: () -> Boolean)

    private fun italia(hooks: RecordingHooks = RecordingHooks(), setup: (MapRun) -> Unit = {}): Flow? {
        var done = false
        val r = mapHandoff { run ->
            setup(run)
            waitInput(run.m)
            italiaPanel(run.m, hooks)
            done = true
            waitInput(run.m)
        } ?: return null
        r.m.char('x')
        return Flow(r, hooks) { done }
    }

    private fun province(p: Int, hooks: RecordingHooks = RecordingHooks(), setup: (MapRun) -> Unit = {}): Flow? {
        var done = false
        val r = mapHandoff { run ->
            run.loadSave("0.CSV")
            setup(run)
            redrawMap(run.m, 0xFF)
            waitInput(run.m)
            provincePanel(run.m, p, hooks)
            done = true
            waitInput(run.m)
        } ?: return null
        r.m.char('x')
        return Flow(r, hooks) { done }
    }

    /** `73CD`: 4065 returns 0 -> back to `73FF`, `5614` again. */
    @Test
    fun italiaLegionsReturnsToMenu() {
        val f = italia() ?: return
        f.r.m.char('l')
        assertEquals(listOf("legionCommand"), f.hooks.calls)
        assertFalse(f.done())
        f.r.m.char('b')
        assertEquals(listOf("legionCommand", "buildFleet(0)"), f.hooks.calls)
        assertFalse(f.done())
    }

    /** `73F7..7409`: Continue -> `494A(0)` (pointer to `anchor(0)`), `1D8A`. Song 1 is still current: no `0866` here. */
    @Test
    fun italiaContinueExits() {
        val f = italia() ?: return
        val m = f.r.m
        f.r.events.clear()
        m.char('c')
        assertTrue(f.done())
        assertEquals(anchor(m.ds, 0), m.ds.u16(0xB6) to m.ds.u16(0xB8))
        assertEquals(emptyList(), f.r.events)
        assertEquals(emptyList(), f.hooks.calls)
    }

    @Test
    fun italiaEscExits() {
        val f = italia() ?: return
        f.r.m.esc()
        assertTrue(f.done())
    }

    /** `73D0`: a non-zero 4065 result in DI ends the loop. */
    @Test
    fun italiaLegionCommandTrueExits() {
        val f = italia(RecordingHooks(legionCommandResult = true)) ?: return
        f.r.m.char('l')
        assertTrue(f.done())
        assertEquals(listOf("legionCommand"), f.hooks.calls)
    }

    /** `6DA4..6DA7`: 4065 into `[bp-6]`, tested at `6EF2`. */
    @Test
    fun provinceLegionCommandTrueExits() {
        val f = province(4, RecordingHooks(legionCommandResult = true)) ?: return
        f.r.m.char('l')
        assertTrue(f.done())
        assertEquals(listOf("legionCommand"), f.hooks.calls)
    }

    /** `6EED..6EFF`: Continue -> `494A(4)`, pointer at `anchor(4)`. */
    @Test
    fun provinceContinueExits() {
        val f = province(4) ?: return
        val m = f.r.m
        m.char('c')
        assertTrue(f.done())
        assertEquals(anchor(m.ds, 4), m.ds.u16(0xB6) to m.ds.u16(0xB8))
        assertEquals(emptyList(), f.hooks.calls)
    }

    /**
     * `7CE0(0)` from Italia (`73D7`): `7D2E` items 0..4 write +0x16, Esc (0xFF) and Continue (5) do not. Back in
     * `7366`'s `54C8` each time: push depth 2 as italia.bin (`068A`), no hook called.
     */
    @Test
    fun tribute() {
        val f = italia() ?: return
        val m = f.r.m
        val s = GameState(m.ds)
        assertEquals(1, s.tributeRate(0))
        capture("slice15/panels/tribute.bin")?.let { assertEquals(it.u8(GameState.PROVINCES + 0x16), s.tributeRate(0)) }
        m.char('t')
        assertEquals(3, m.ds.u8(0x68A))
        m.char('i')
        assertEquals(2, s.tributeRate(0))
        assertEquals(2, m.ds.u8(0x68A))
        m.char('t')
        m.esc()
        assertEquals(2, s.tributeRate(0))
        assertEquals(2, m.ds.u8(0x68A))
        m.char('t')
        m.char('c')
        assertEquals(2, s.tributeRate(0))
        assertEquals(2, m.ds.u8(0x68A))
        assertEquals(1, m.ds.u8(GameState.TRIBUTE_POLICY))
        assertFalse(f.done())
        assertEquals(emptyList(), f.hooks.calls)
    }

    /** `7D42` from Italia (`73ED`): Esc and Continue leave `5FC0` and the rates; 'b' (4) sets both. */
    @Test
    fun tributePolicyEscAndContinue() {
        val f = italia() ?: return
        val m = f.r.m
        val s = GameState(m.ds)
        assertEquals(1 to 1, m.ds.u8(GameState.TRIBUTE_POLICY) to s.tributeRate(0))
        m.char('p')
        m.esc()
        m.char('p')
        m.char('c')
        assertEquals(1 to 1, m.ds.u8(GameState.TRIBUTE_POLICY) to s.tributeRate(0))
        m.char('p')
        m.char('b')
        assertEquals(4 to 4, m.ds.u8(GameState.TRIBUTE_POLICY) to s.tributeRate(0))
        assertEquals(2, m.ds.u8(0x68A))
        assertFalse(f.done())
        assertEquals(emptyList(), f.hooks.calls)
    }

    /** `54C8` keeps waiting on keys that match no hotkey. */
    @Test
    fun unknownKeysKeepWaiting() {
        for (f in listOf(italia(), province(4))) {
            f ?: return
            repeat(10) { f.r.m.char('z') }
            assertFalse(f.done())
            assertEquals(emptyList(), f.hooks.calls)
        }
    }

    /**
     * The screen against `golden/[name].png` outside the inclusive [skip] rects. The `59D4` box hides the pointer
     * (`1D55(0)`), so its 24x16 save-under (`1C7F`) differs from a golden taken with the pointer shown.
     */
    private fun GameMachine.checkGoldenOutside(name: String, vararg skip: IntArray) {
        val img = ImageIO.read(File(System.getProperty("centurion.golden.dir") ?: "golden", "$name.png"))
        val argb = display.screen.toArgb(display.dac.toPalette())
        for (y in 0 until 200) for (x in 0 until 320) {
            if (skip.any { x in it[0]..it[2] && y in it[1]..it[3] }) continue
            assertEquals(img.getRGB(x, y) and 0xFFFFFF, argb[y * 320 + x] and 0xFFFFFF, "$name at $x,$y")
        }
    }

    /** Legion 0 (`DS:1918`) moved to [loc]; its `+0x0C` is what `6DC6` compares. */
    private fun GameMachine.legion0To(loc: Int) = ds.w8(GameState.LEGIONS + 0x0C, loc)

    /** 0.CSV as 0csv-map.bin: legions 0..2 at 8, 7, 10, the rest empty; Gaul status 4, treasure 20, treasury 150. */
    private fun checkSave0(s: GameState) {
        capture("slice15/panels/0csv-map.bin")?.let { cap ->
            val c = GameState(cap)
            assertEquals((0 until 12).map { c.legionType(it) to c.legionLoc(it) }, (0 until 12).map { s.legionType(it) to s.legionLoc(it) })
            assertEquals(listOf(8, 7, 10), (0..2).map { c.legionLoc(it) })
            assertEquals(listOf(4, 20, 150, 100, 51, 16, 40), listOf(c.provinceStatus(4), c.plunder(4), c.treasury, c.popularity, c.unrest(4), c.wealth(4), cap.u16(GameState.PLUNDER_TOTAL)))
        }
    }

    /**
     * `6DD0..6EA1`: 'p' finds legion 0 in Gaul, `55FF`, `5C20(57BE)`; 'y' -> status 4: pop 100 shr 2, unrest min(51, 0x19)
     * shl 2, +20 to `634A` and `C09A`, wealth 16 shr 1, the `59D4` box. 'p', 'n': nothing written. No hook called.
     */
    @Test
    fun plunderFlow() {
        val f = province(4) {
            checkSave0(GameState(it.m.ds))
            it.m.legion0To(4)
        } ?: return
        val m = f.r.m
        val s = GameState(m.ds)
        assertEquals(listOf(4, 20, 150, 40), listOf(s.provinceStatus(4), s.plunder(4), s.treasury, m.ds.u16(GameState.PLUNDER_TOTAL)))
        m.char('p')
        assertEquals(3, m.ds.u8(0x68A))
        assertEquals(0, m.ds.u16(0x5790 + 0x10))
        m.char('y')
        m.assertBox("You plunder the province for 20\ntalents.  The natives are upset.")
        assertEquals(listOf(25, 100, 170, 60, 8, 0), listOf(s.popularity, s.unrest(4), s.treasury, m.ds.u16(GameState.PLUNDER_TOTAL), s.wealth(4), s.plunder(4)))
        assertEquals(2, m.ds.u8(0x68A))
        m.click(75, 75)
        assertEquals(2, m.ds.u8(0x68A))
        assertEquals(0xFFFF, m.ds.u16(0x5790 + 0x10))
        val saved = SaveChunks.gather(m.ds)
        m.char('p')
        m.char('n')
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        assertEquals(2, m.ds.u8(0x68A))
        assertFalse(f.done())
        assertEquals(emptyList(), f.hooks.calls)
    }

    /**
     * Q-PANEL-06: 'p', 'n' with legion 0 in Gaul sets `[bp-8]` (`6EA1`); 'l' moves it to 8 and returns 0; the next 'p'
     * finds none and `6EA6` skips the box: only `585B(5790, 1, 0)`, so the screen is as before the 'p'. Control: a
     * fresh Gaul panel without a legion shows `57CC`.
     */
    @Test
    fun Q_PANEL_06_plunderFlagSticks() {
        val hooks = object : GameHooks() {
            override suspend fun GameScheduler.legionCommand(m: GameMachine): Boolean {
                m.legion0To(8)
                return false
            }
        }
        val r = mapLoop(hooks = hooks) { run ->
            run.loadSave("0.CSV")
            run.m.legion0To(4)
            redrawMap(run.m, 0xFF)
        } ?: return
        val m = r.m
        m.click(75, 75)
        m.char('p')
        m.char('n')
        m.char('l')
        assertEquals(8, GameState(m.ds).legionLoc(0))
        val screen = m.display.screen.pixels.copyOf()
        val saved = SaveChunks.gather(m.ds)
        m.char('p')
        assertContentEquals(screen, m.display.screen.pixels)
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        assertEquals(2, m.ds.u8(0x68A))

        val c = mapLoop { run ->
            run.loadSave("0.CSV")
            redrawMap(run.m, 0xFF)
        } ?: return
        c.m.click(75, 75)
        c.m.char('p')
        c.m.assertBox(c.m.ds.cstr(0x57CC))
    }

    /**
     * slice15 16-gaul-panel, then 'p' with no legion in Gaul (0.CSV: 8, 7, 10): `6EAC` the `59D4(57CC)` box over
     * city-gaul; a click -> `585B(5790, 1, 0)`, city-gaul again. The save chunks do not change.
     */
    @Test
    fun plunderNoLegion() {
        val r = mapLoop { run ->
            run.loadSave("0.CSV")
            redrawMap(run.m, 0xFF)
            run.m.rng.seed(0x1B0F, 0xE6F9)
        } ?: return
        val m = r.m
        checkSave0(GameState(m.ds))
        m.click(75, 75)
        m.checkGolden("city-gaul")
        val saved = SaveChunks.gather(m.ds)
        val text = m.ds.cstr(0x57CC)
        assertEquals("You must have a legion\nthere to plunder", text)
        m.char('p')
        m.assertBox(text)
        val font = m.gfx.font()
        val b = TextLayout.rect(font, text, 0x9F, 0x63, 1, TextLayout.measure(font, m.ds.cstr(m.ds.u16(0x3E40))))
        val x1 = b[0] - 7; val y1 = b[1] - 7; val x2 = b[2] + 7; val y2 = b[3] + 7
        val ptr = m.assets.init[0]
        val px = m.ds.u16(0x680) - ptr.hotX; val py = m.ds.u16(0x682) - ptr.hotY
        val d = MenuDesc(m.ds, 0x5790)
        val item = intArrayOf(d.x1 + d.boxX1(1), d.y1 + d.boxY1(1), d.x1 + d.boxX2(1), d.y1 + d.boxY2(1))
        m.checkGoldenOutside("city-gaul", intArrayOf(x1, y1, x2, y2), intArrayOf(px, py, px + 23, py + 15), item)
        assertFails { m.checkGoldenRect("city-gaul", item[0], item[1], item[2], item[3]) }
        m.click(75, 75)
        m.checkGolden("city-gaul")
        assertContentEquals(saved, SaveChunks.gather(m.ds))
    }

    /** Games' costs `DS:15D4` (`3352`, `33A6`) = 15, 30, 40, 50 as map-new.bin. */
    @Test
    fun gamesCosts() {
        val f = province(4) ?: return
        val costs = (0..3).map { f.r.m.ds.u8(0x15D4 + it) }
        assertEquals(listOf(15, 30, 40, 50), costs)
        capture("slice15/panels/map-new.bin")?.let { cap -> assertEquals((0..3).map { cap.u8(0x15D4 + it) }, costs) }
    }

    /** Back in `6CB8`'s `54C8(5790)`: 'b' is Build Fleet (`6ED7`), not Bestiarii. */
    private fun Flow.assertBackInPanel() {
        r.m.char('b')
        assertEquals(listOf("buildFleet(4)"), hooks.calls)
        assertFalse(done())
    }

    /** `334F..335A`: treasury 10 < `15D4[0]` = 15 -> `3448 59D4([15D8])` before the menu; `344F` returns. */
    @Test
    fun holdGamesNoMoney() {
        val f = province(4) { GameState(it.m.ds).treasury = 10 } ?: return
        val m = f.r.m
        m.char('h')
        m.assertBox(m.ds.cstr(m.ds.u16(0x15D8)))
        assertEquals(2, m.ds.u8(0x68A))
        m.click(75, 75)
        f.assertBackInPanel()
        assertEquals(10, GameState(m.ds).treasury)
    }

    /** Q-PANEL-05: treasury 20, Gladiator Show (30): `33AC..33B2` -> `59D4([15D8])`, no write; back in the panel. */
    @Test
    fun Q_PANEL_05_unaffordablePick() {
        val f = province(4) { GameState(it.m.ds).treasury = 20 } ?: return
        val m = f.r.m
        val saved = SaveChunks.gather(m.ds)
        m.char('h')
        m.char('g')
        m.assertBox("You don't have enough Talents\nfor such a spectacle")
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        m.click(75, 75)
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        f.assertBackInPanel()
    }

    /** `3393..3398`: Esc (0xFF) > 3 -> `344F`, nothing written. */
    @Test
    fun holdGamesEsc() {
        val f = province(4) ?: return
        val m = f.r.m
        val saved = SaveChunks.gather(m.ds)
        m.char('h')
        m.esc()
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        f.assertBackInPanel()
    }

    /** Q-TEXT-01: `5614(15B0, 1)` draws the shipped title `[15BC]`; its Continue (4) > 3 -> `3398` back to the panel. */
    @Test
    fun Q_TEXT_01_provincalGames() {
        val f = province(4) ?: return
        val m = f.r.m
        assertEquals(150, GameState(m.ds).treasury)
        m.char('h')
        val d = MenuDesc(m.ds, 0x15B0)
        assertEquals("Provincal Games", m.ds.cstr(d.title))
        assertEquals("Continue", d.label(4))
        m.char('c')
        f.assertBackInPanel()
    }

    /**
     * Bestiarii on 0.CSV Gaul (unrest 51, `0ED5` 20, `0ED6` 0, `C100` 0x0F as 0csv-map.bin): `33E7` treasury 150 - 15,
     * `33EF` the `[15DA]` box with unrest unchanged; after the click `33D4` 51 - 10, `3401` `C100` + 1, `340C` `0ED5`
     * = 10, `0ED6` != 4 keeps `0EDA`. Back in the panel, no hook called.
     */
    @Test
    fun holdGamesBestiarii() {
        val f = province(4) ?: return
        val m = f.r.m
        val s = GameState(m.ds)
        capture("slice15/panels/0csv-map.bin")?.let { cap ->
            assertEquals(listOf(0x14, 0, 0x0F), listOf(cap.u8(0x0ED5), cap.u8(0x0ED6), cap.u16(0xC100)))
        }
        assertEquals(listOf(150, 51, 0x14, 0, 0x0F), listOf(s.treasury, s.unrest(4), m.ds.u8(0x0ED5), m.ds.u8(0x0ED6), m.ds.u16(0xC100)))
        val eda = m.ds.u16(0x0EDA)
        m.char('h')
        m.char('b')
        assertEquals(135 to 51, s.treasury to s.unrest(4))
        m.assertBox(m.ds.cstr(m.ds.u16(0x15DA)))
        assertEquals(2, m.ds.u8(0x68A))
        m.click(75, 75)
        assertEquals(listOf(135, 41, 10, 0, 0x10, eda), listOf(s.treasury, s.unrest(4), m.ds.u8(0x0ED5), m.ds.u8(0x0ED6), m.ds.u16(0xC100), m.ds.u16(0x0EDA)))
        f.assertBackInPanel()
    }

    /** map-new: turn `634C` 0, `154A` 0, `154C` = `154E` = FFFF; [treasury] and [poke] on top. */
    private fun games(treasury: Int, poke: (GameMachine) -> Unit = {}): Flow? = italia { run ->
        capture("slice15/panels/map-new.bin")?.let { cap ->
            assertEquals(listOf(0, 0, 0xFFFF, 0xFFFF), listOf(cap.u16(0x634C), cap.u16(0x154A), cap.u16(0x154C), cap.u16(0x154E)))
        }
        assertEquals(listOf(0, 0, 0xFFFF, 0xFFFF), listOf(run.m.ds.u16(0x634C), run.m.ds.u16(0x154A), run.m.ds.u16(0x154C), run.m.ds.u16(0x154E)))
        GameState(run.m.ds).treasury = treasury
        poke(run.m)
    }

    /** Back in `7366`'s `54C8(5A30)`: 'b' is Build Fleet (`73E5`). */
    private fun Flow.assertBackInItalia(before: List<String> = emptyList()) {
        r.m.char('b')
        assertEquals(before + "buildFleet(0)", hooks.calls)
        assertFalse(done())
    }

    /**
     * A refusal: 'h', [keys], the `59D4([box])` box (depth 3: `7366`, `3457`, `59D4` `1D55(0)`) with nothing written; a
     * click -> `585B(15C2, di, 0)`, back in Italia.
     */
    private fun Flow.refused(box: Int, vararg keys: Char) {
        val m = r.m
        val saved = SaveChunks.gather(m.ds)
        m.char('h')
        keys.forEach { m.char(it) }
        m.assertBox(m.ds.cstr(box))
        assertEquals(3, m.ds.u8(0x68A))
        m.click(75, 75)
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        assertEquals(emptyList(), hooks.calls)
        assertBackInItalia()
    }

    /**
     * A show or race ran: the hook, then `7380` redraws `7411` + `5A30`: the screen as before 'h', no `15C2` left. With
     * [paid] the talents differ, so only `15C2`'s rect is compared.
     */
    private fun Flow.ran(hook: String, vararg keys: Char, paid: Boolean = false) {
        val m = r.m
        val screen = m.display.screen.pixels.copyOf()
        m.char('h')
        keys.forEach { m.char(it) }
        assertEquals(listOf(hook), hooks.calls)
        if (!paid) {
            assertContentEquals(screen, m.display.screen.pixels)
        } else {
            val d = MenuDesc(m.ds, 0x15C2)
            for (y in d.y1..d.y2) for (x in d.x1..d.x2) assertEquals(screen[y * 320 + x], m.display.screen.pixels[y * 320 + x], "$x,$y")
        }
        assertEquals(2, m.ds.u8(0x68A))
        assertBackInItalia(listOf(hook))
    }

    /** `3493 cmp [634A], 5` / `jb`: treasury 4 -> `59D4(15F3)`. */
    @Test
    fun italiaRaceTooPoor() {
        val f = games(4) ?: return
        assertEquals("You cannot afford to\nenter a chariot race.", f.r.m.ds.cstr(0x15F3))
        f.refused(0x15F3, 'r')
    }

    /** `3481..348A`: `154E` == turn is tested first: treasury 4 still gets `15DC`. */
    @Test
    fun italiaRaceOncePerTurn() {
        val f = games(4) { it.ds.w16(0x154E, 0) } ?: return
        assertEquals("Only One Race Per Turn", f.r.m.ds.cstr(0x15DC))
        f.refused(0x15DC, 'r')
    }

    /** Treasury 5 is not below 5 (`jb`): `349A 1E21` + `B0AA` (the race hook), `34F8` si = FFFF. */
    @Test
    fun italiaRace() {
        val f = games(5) ?: return
        f.ran("race", 'r')
        assertEquals(5, GameState(f.r.m.ds).treasury)
    }

    /** `34AD cmp [634A], 32h` / `jnb`: no amphitheatre, treasury 49 -> `59D4(161E)`. */
    @Test
    fun italiaShowCannotAfford() {
        val f = games(49) ?: return
        assertEquals("You need an amphitheatre\nand cannot afford one.", f.r.m.ds.cstr(0x161E))
        f.refused(0x161E, 'g')
    }

    /**
     * `34B9..34E2`: treasury 50, `55FF(15C2)`, `5C20(164E)` (depth 4: `7366`, `3457`, `5C20`, `54C8`), 'n' -> `55EA(15C2)`
     * (active FFFF again), nothing written.
     */
    @Test
    fun italiaShowNo() {
        val f = games(50) ?: return
        val m = f.r.m
        val d = MenuDesc(m.ds, 0x15C2)
        assertEquals("You need an amphitheatre.\nSpend 50 Talents?", m.ds.cstr(0x164E))
        val saved = SaveChunks.gather(m.ds)
        m.char('h')
        m.char('g')
        assertEquals(0, d.active)
        assertEquals(4, m.ds.u8(0x68A))
        m.char('n')
        assertEquals(0xFFFF, d.active)
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        assertEquals(emptyList(), f.hooks.calls)
        f.assertBackInItalia()
    }

    /** 'y': `34CB..34D6` treasury 50 - 50, `15D2` = `154A` = FFFF (15D2 poked 0 to see it), then the show hook. */
    @Test
    fun italiaShowBuy() {
        val f = games(50) { it.ds.w16(0x15D2, 0) } ?: return
        val m = f.r.m
        f.ran("gladiatorShow", 'g', 'y', paid = true)
        assertEquals(listOf(0, 0xFFFF, 0xFFFF), listOf(GameState(m.ds).treasury, m.ds.u16(0x154A), m.ds.u16(0x15D2)))
    }

    /** `34E4..34ED`: amphitheatre, `154C` == turn -> `59D4(167A)`, treasury 4 not looked at. */
    @Test
    fun italiaShowOncePerTurn() {
        val f = games(4) { it.ds.w16(0x154A, 0xFFFF); it.ds.w16(0x154C, 0) } ?: return
        assertEquals("Only One Show Per Turn", f.r.m.ds.cstr(0x167A))
        f.refused(0x167A, 'g')
    }

    /** `34EB jnz 34F2`: amphitheatre, `154C` != turn -> the show, treasury 4 kept. */
    @Test
    fun italiaShow() {
        val f = games(4) { it.ds.w16(0x154A, 0xFFFF) } ?: return
        f.ran("gladiatorShow", 'g')
        assertEquals(4, GameState(f.r.m.ds).treasury)
    }

    /** `347F` Esc (di 0xFF) -> `34FB`: `585B(15C2, FF, 0)` draws nothing; back in `54C8(5A30)`, nothing written. */
    @Test
    fun italiaGamesEsc() {
        val f = games(20) ?: return
        val m = f.r.m
        val saved = SaveChunks.gather(m.ds)
        m.char('h')
        m.esc()
        assertContentEquals(saved, SaveChunks.gather(m.ds))
        assertEquals(emptyList(), f.hooks.calls)
        f.assertBackInItalia()
    }

    /** `ENTER_BYTES` of `tools/arena.py` (`154A..154D`, `15D2/3`, `634A/B`). */
    private val enterBytes = listOf(0x154A, 0x154B, 0x154C, 0x154D, 0x15D2, 0x15D3, 0x634A, 0x634B)

    /**
     * A slice19/amph vector (`tools/proofs.py` arena-enter-*): map-new, then `154A..154F`, `15D2/3`, `634A..634D`
     * from [before]; Italia (click (145,117)), 'h', [keys]. [shows] collects the bytes at the show hook.
     */
    private fun amph(before: DsImage, shows: MutableList<List<Int>>, vararg keys: Char): GameMachine? {
        val hooks = object : GameHooks() {
            override suspend fun GameScheduler.gladiatorShow(m: GameMachine) {
                shows += enterBytes.map { m.ds.u8(it) }
            }
        }
        val r = mapLoop(hooks = hooks) { run ->
            for (a in (0x154A..0x154F) + (0x15D2..0x15D3) + (0x634A..0x634D)) run.m.ds.w8(a, before.u8(a))
        } ?: return null
        r.m.click(145, 117)
        r.m.char('h')
        keys.forEach { r.m.char(it) }
        return r.m
    }

    private fun GameMachine.assertEnter(after: DsImage) =
        assertEquals(enterBytes.map { after.u8(it) }, enterBytes.map { ds.u8(it) })

    /** before-poor (`154A` 0, treasury 40) -> the `161E` box as cannot-afford-raw; after-poor. */
    @Test
    fun amphCannotAfford() {
        val before = capture("slice19/amph/before-poor.bin") ?: return
        val shows = mutableListOf<List<Int>>()
        val m = amph(before, shows, 'g') ?: return
        assertEquals(0 to 40, before.u16(0x154A) to before.u16(0x634A))
        m.assertBox(m.ds.cstr(0x161E))
        m.checkGoldenRect("amph-cannot-afford", 94, 76, 224, 122)
        m.click(75, 75)
        m.assertEnter(capture("slice19/amph/after-poor.bin")!!)
        assertEquals(emptyList(), shows)
    }

    /**
     * The `5C20` box is on screen: its rect (`DS:3E5A`) is [text]'s yes/no layout and, pixel for pixel, equals the
     * raw shot `captures/[raw]` there.
     */
    private fun GameMachine.assertYesNo(text: String, raw: String) {
        val r = TextLayout.rect(gfx.font(), text, 0x9F, 0x63, 1, 0x4A)
        val box = List(4) { ds.u16(0x3E5A + 2 * it) }
        assertEquals(listOf(r[0] - 7, r[1] - 7, r[2] + 7, r[3] + 7), box)
        val img = ImageIO.read(File(TestData.reDirOrSkip()!!, "captures/$raw"))
        val argb = display.screen.toArgb(display.dac.toPalette())
        for (y in box[1]..box[3]) for (x in box[0]..box[2]) {
            assertEquals(img.getRGB(x, y) and 0xFFFFFF, argb[y * 320 + x] and 0xFFFFFF, "$raw at $x,$y")
        }
    }

    /**
     * before-buy (`154A` 0, treasury 60), 'g' -> `5C20(164E)` "Spend 50 Talents?" as spend-50-raw (pointer moved to the
     * shot's (155,92), above the Yes/No rows); 'n' -> after-no.
     */
    @Test
    fun amphNo() {
        val before = capture("slice19/amph/before-buy.bin") ?: return
        val shows = mutableListOf<List<Int>>()
        val m = amph(before, shows, 'g') ?: return
        assertEquals(0 to 60, before.u16(0x154A) to before.u16(0x634A))
        m.moveTo(155, 92)
        m.assertYesNo(m.ds.cstr(0x164E), "slice19/amph/spend-50-raw.png")
        m.char('n')
        m.assertEnter(capture("slice19/amph/after-no.bin")!!)
        assertEquals(emptyList(), shows)
    }

    /** before-yes (`154A` 0, treasury 60), 'y' -> at the show (ov3:B0E0) the bytes are entry.bin's. */
    @Test
    fun amphBuy() {
        val before = capture("slice19/amph/before-yes.bin") ?: return
        val entry = capture("slice19/amph/entry.bin")!!
        val shows = mutableListOf<List<Int>>()
        amph(before, shows, 'g', 'y') ?: return
        assertEquals(10, entry.u16(0x634A))
        assertEquals(listOf(enterBytes.map { entry.u8(it) }), shows)
    }

    /** before-once (`154A` FFFF, `154C` = turn 79) -> the `167A` box as one-show-raw; after-once. */
    @Test
    fun amphOnce() {
        val before = capture("slice19/amph/before-once.bin") ?: return
        val shows = mutableListOf<List<Int>>()
        val m = amph(before, shows, 'g') ?: return
        assertEquals(listOf(0xFFFF, 79, 79), listOf(before.u16(0x154A), before.u16(0x154C), before.u16(0x634C)))
        m.assertBox(m.ds.cstr(0x167A))
        m.checkGoldenRect("amph-one-show", 99, 81, 219, 117)
        m.click(75, 75)
        m.assertEnter(capture("slice19/amph/after-once.bin")!!)
        assertEquals(emptyList(), shows)
    }
}
