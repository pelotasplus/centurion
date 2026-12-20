package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.data.Sha256
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.anchor
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.banner
import pl.pelotasplus.centurion.strategic.coast
import pl.pelotasplus.centurion.strategic.drawMenu
import pl.pelotasplus.centurion.strategic.italiaScreen
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.provinceRow
import pl.pelotasplus.centurion.strategic.provinceScreen
import pl.pelotasplus.centurion.strategic.redrawMap
import pl.pelotasplus.centurion.strategic.runMenu
import pl.pelotasplus.centurion.strategic.showLegionList
import pl.pelotasplus.centurion.strategic.showProvinceList
import pl.pelotasplus.centurion.strategic.waitInput
import pl.pelotasplus.centurion.strategic.waitRelease
import pl.pelotasplus.centurion.timing.GameScheduler
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Plan 3b panels against `golden/` (provenance in golden/README.md) and the slice15 DS dumps. */
class PanelGoldenTest {
    /** `4295..429C`: no legion with a type (`[1925 + 20k] == 0xFF`) -> pop and return, no box. */
    @Test
    fun legionListEmpty() {
        var before: ByteArray? = null
        var after: ByteArray? = null
        var ticks = -1L
        val r = mapHandoff { run ->
            val m = run.m
            for (k in 0 until 12) m.ds.w8(GameState.LEGIONS + 20 * k + 0x0D, 0xFF)
            m.ds.w8(0xA6AE, 5)
            before = m.display.screen.pixels.copyOf()
            val t0 = m.ticks
            showLegionList(m)
            ticks = m.ticks - t0
            after = m.display.screen.pixels.copyOf()
        } ?: return
        assertEquals(0L, ticks)
        assertContentEquals(assertNotNull(before), after)
        assertEquals(0, r.m.ds.u8(0xA6AE))
    }

    /**
     * slice15 05-legions-L: map-new, pointer at (155,92), 'l' through MAIN's dispatch (`091B`). Box (2,76)-(317,123).
     * The next `359B` read draws the pointer where the click left it.
     */
    @Test
    fun legionsL() {
        val r = mapLoop() ?: return
        val m = r.m
        m.moveTo(155, 92)
        m.char('l')
        assertFalse(m.cursor.visible)
        m.checkGolden("legions-L")
        assertEquals(listOf(1, 1, 0), listOf(m.ds.u8(0xA6AE), m.ds.u8(0xA6AF), m.ds.u8(0xA6A2)))
        capture("slice15/panels/legions-L.bin")?.let { cap ->
            assertEquals(
                listOf(cap.u8(0xA6AE), cap.u8(0xA6AF), cap.u8(0xA6A2)),
                listOf(m.ds.u8(0xA6AE), m.ds.u8(0xA6AF), m.ds.u8(0xA6A2)),
            )
        }
        m.click(125, 114)
        assertTrue(m.cursor.visible)
        m.checkGolden("map-new")
    }

    /** `69F5..6A0C`: no province with status >= 1 -> return before `1D55`, no box, no tick. */
    @Test
    fun provinceListNone() {
        var before: ByteArray? = null
        var after: ByteArray? = null
        var ticks = -1L
        var visible = false
        mapHandoff { run ->
            val m = run.m
            for (p in 0 until GameState.PROVINCE_COUNT) m.ds.w8(GameState.PROVINCES + 32 * p + 0x19, 0)
            before = m.display.screen.pixels.copyOf()
            val t0 = m.ticks
            showProvinceList(m)
            ticks = m.ticks - t0
            visible = m.cursor.visible
            after = m.display.screen.pixels.copyOf()
        } ?: return
        assertEquals(0L, ticks)
        assertTrue(visible)
        assertContentEquals(assertNotNull(before), after)
    }

    /** `6A15..6A1D`: 14 owned (0.CSV, Thracia 7 poked to 0) -> no second page; one click closes it (`6B2E` jz). */
    @Test
    fun provinceListExactly14() {
        var done = false
        val r = mapHandoff { run ->
            run.loadSave("0.CSV")
            redrawMap(run.m, 0xFF)
            run.m.ds.w8(GameState.PROVINCES + 32 * 7 + 0x19, 0)
            waitInput(run.m)
            showProvinceList(run.m)
            done = true
            waitInput(run.m)
        } ?: return
        val m = r.m
        m.char('p')
        assertEquals(14, (0 until GameState.PROVINCE_COUNT).count { GameState(m.ds).provinceStatus(it) >= 1 })
        assertFalse(done)
        m.click(125, 114)
        assertTrue(done)
        m.checkGolden("map-0csv")
    }

    /** slice15 06-provinces-P: map-new, pointer at (155,92), 'P'. Box (24,64)-(295,117), Italia only, pointer hidden. */
    @Test
    fun provincesP() {
        val r = mapHandoff { run ->
            waitInput(run.m)
            showProvinceList(run.m)
            waitInput(run.m)
        } ?: return
        val m = r.m
        m.moveTo(155, 92)
        m.char('p')
        assertFalse(m.cursor.visible)
        m.checkGolden("provinces-P")
        m.click(125, 114)
        assertTrue(m.cursor.visible)
        m.checkGolden("map-new")
    }

    /**
     * slice15 17-provinces-0csv: 0.CSV, pointer at `anchor(4)`, 'P'. 15 owned: page 1 holds 14 in `DS:5718` order,
     * box (24,12)-(295,169). Page 2 (`6B34..6B7F`) is checked structurally until owner capture C-8.
     */
    @Test
    fun provinces0csv() {
        val r = mapHandoff { run ->
            run.loadSave("0.CSV")
            redrawMap(run.m, 0xFF)
            waitInput(run.m)
            showProvinceList(run.m)
            waitInput(run.m)
        } ?: return
        val m = r.m
        val (ax, ay) = anchor(m.ds, 4)
        assertEquals(66 to 96, ax to ay)
        capture("slice15/panels/provinces-0csv.bin")?.let { cap ->
            assertEquals(ax to ay, cap.u16(0xB6) to cap.u16(0xB8))
        }
        m.moveTo(ax, ay)
        m.char('p')
        assertFalse(m.cursor.visible)
        m.checkGolden("provinces-0csv")
        val s = GameState(m.ds)
        val owned = (0 until GameState.PROVINCE_COUNT).map { m.ds.u8(0x5718 + it) }.filter { s.provinceStatus(it) >= 1 }
        assertEquals(listOf(11, 9, 10, 14, 13, 4, 12, 15, 0, 3, 24, 8, 26, 21, 7), owned)

        m.click(125, 114)
        assertFalse(m.cursor.visible)
        assertEquals(26, m.ds.u16(0x6346))
        // First band: H + L = 11 rows (glyphs reach y + 9); everything below it is the fill.
        for (y in 51..156) for (x in 30..289) assertEquals(26, m.display.screen.get(x, y), "page 2 at $x,$y")
        val fresh = GameMachine(DsImage(m.ds.bytes.copyOf()), m.assets, strategic = m.strategic)
        m.display.screen.pixels.copyInto(fresh.display.screen.pixels)
        fresh.ds.w16(0x9AFA, 26)
        fresh.gfx.fill(30, 40, 289, 156)
        provinceRow(fresh, 7, 40)
        for (y in 40..156) for (x in 30..289) {
            assertEquals(fresh.display.screen.get(x, y), m.display.screen.get(x, y), "Thracia row at $x,$y")
        }

        m.click(125, 114)
        assertTrue(m.cursor.visible)
        m.checkGolden("map-0csv")
    }

    /** Q-PANEL-01: `70E6` r = rand(100), then `7124` rand(4) for Gaul (r >= `58A6[4]` 40); names as gaul.bin. */
    @Test
    fun Q_PANEL_01_gaulBannerRng() {
        val r = mapHandoff { run -> run.loadSave("0.CSV") } ?: return
        val m = r.m
        m.rng.seed(0x1B0F, 0xE6F9)
        banner(m, 4)
        assertEquals(0xF729 to 0x75A9, m.rng.state())
        assertEquals(listOf("sky2.cbm", "negbgB.cbm", "negfgD.cbm"), listOf(0x58DA, 0x58CE, 0x58C2).map { m.ds.cstr(it) })
        capture("slice15/panels/0csv-map.bin")?.let { cap ->
            assertEquals(cap.u16(0xC8) to cap.u16(0xCA), 0x1B0F to 0xE6F9)
        }
        capture("slice15/panels/gaul.bin")?.let { cap ->
            assertEquals(cap.u16(0xC8) to cap.u16(0xCA), m.rng.state())
            assertEquals(listOf(0x58DA, 0x58CE, 0x58C2).map { cap.cstr(it) }, listOf(0x58DA, 0x58CE, 0x58C2).map { m.ds.cstr(it) })
        }
    }

    /** slice15 03-italia-panel: `708A(0)` -> ROME.CBM and `71BB`, rows 0..0x40 of the back buffer. */
    @Test
    fun bannerItalia() {
        val r = mapHandoff() ?: return
        banner(r.m, 0)
        r.m.checkGoldenRect("city-italia", 0, 0, 319, 0x40, fb = r.m.display.back)
    }

    /** slice15 16-gaul-panel: 0.CSV, RNG as 0csv-map.bin, `708A(4)`, rows 0..0x40 of the back buffer. */
    @Test
    fun bannerGaul() {
        val r = mapHandoff { run -> run.loadSave("0.CSV") } ?: return
        r.m.rng.seed(0x1B0F, 0xE6F9)
        banner(r.m, 4)
        r.m.checkGoldenRect("city-gaul", 0, 0, 319, 0x40, fb = r.m.display.back)
    }

    /**
     * slice15 03-italia-panel: the `7366` head written out (`1D55(0)`, `35DB`, `7411`, `5614(5A30, 1)`,
     * `54C8(5A30, 0)`); a click at (145,117) opens it; waiting in `54C8` with the pointer shown there.
     */
    @Test
    fun cityItalia() {
        val r = mapHandoff { run ->
            val m = run.m
            waitInput(m)
            m.cursor.push(false)
            waitRelease(m)
            italiaScreen(m)
            val d = MenuDesc(m.ds, 0x5A30)
            m.gfx.drawMenu(d, 1, m.assets)
            runMenu(m, d, 0)
        } ?: return
        val m = r.m
        m.click(145, 117)
        assertTrue(m.cursor.visible)
        assertEquals(listOf(0xFFFF, 2), listOf(m.ds.u16(0x686), m.ds.u8(0x68A)))
        m.checkGolden("city-italia")
        capture("slice15/panels/italia.bin")?.let { cap ->
            assertEquals(145 to 117, cap.u16(0xB6) to cap.u16(0xB8))
            assertEquals(listOf(cap.u16(0x686), cap.u8(0x68A)), listOf(m.ds.u16(0x686), m.ds.u8(0x68A)))
            assertEquals(cap.cstr(0xAC60), m.ds.cstr(0xAC60))
        }
    }

    /**
     * slice15 16-gaul-panel: 0.CSV, RNG as 0csv-map.bin, a click at (75,75) (loc 4); the `6CB8` head written out
     * (`35DB`, `1D55(0)`, `6CB8` draw, `2A07` -> `[579A] + 0x33`, `5614(5790, 1)`, `54C8(5790, 0)`).
     */
    @Test
    fun cityGaul() {
        val r = mapHandoff { run ->
            val m = run.m
            run.loadSave("0.CSV")
            redrawMap(m, 0xFF)
            m.rng.seed(0x1B0F, 0xE6F9)
            waitInput(m)
            waitRelease(m)
            m.cursor.push(false)
            provinceScreen(m, 4)
            m.ds.w8(m.ds.u16(0x579A) + 0x33, if (GameState(m.ds).coast(4) == 0xFF) 0xFF else 0)
            val d = MenuDesc(m.ds, 0x5790)
            m.gfx.drawMenu(d, 1, m.assets)
            runMenu(m, d, 0)
        } ?: return
        val m = r.m
        m.click(75, 75)
        assertEquals(0x576F, m.ds.u16(0x579A) + 0x33)
        assertEquals(0xF729 to 0x75A9, m.rng.state())
        assertTrue(m.cursor.visible)
        m.checkGolden("city-gaul")
        capture("slice15/panels/gaul.bin")?.let { cap ->
            assertEquals(75 to 75, cap.u16(0xB6) to cap.u16(0xB8))
            assertEquals(cap.u16(0xC8) to cap.u16(0xCA), m.rng.state())
            assertEquals(cap.u8(0x576F), m.ds.u8(0x576F))
            assertEquals(cap.cstr(0xAC60), m.ds.cstr(0xAC60))
        }
    }

    /** Q-MENU-01: Alpes (11) has no coast, so `6D45` writes 0xFF to `DS:576F`; 'b' still runs `2458(11)` (`6ED7`). */
    @Test
    fun Q_MENU_01_buildFleetAlpes() {
        val fleets = mutableListOf<Int>()
        val hooks = object : GameHooks() {
            override suspend fun GameScheduler.buildFleet(m: GameMachine, loc: Int) { fleets += loc }
        }
        val r = mapLoop(hooks = hooks) { run ->
            run.loadSave("0.CSV")
            redrawMap(run.m, 0xFF)
        } ?: return
        val m = r.m
        assertEquals(101 to 81, anchor(m.ds, 11))
        m.click(101, 81)
        assertEquals(11, m.ds.u8(0xC080))
        assertEquals(0xFF, GameState(m.ds).coast(11))
        assertEquals(0xFF, m.ds.u8(0x576F))
        m.char('b')
        assertEquals(listOf(11), fleets)
    }

    /** slice15 03-italia-panel through MAIN: click (145,117) -> `7366`; 'c' -> `494A(0)` and the map. */
    @Test
    fun italiaContinue() {
        val r = mapLoop() ?: return
        val m = r.m
        m.click(145, 117)
        m.checkGolden("city-italia")
        r.songs.clear()
        m.char('c')
        assertEquals(listOf(1), r.songs)
        assertEquals(anchor(m.ds, 0), m.ds.u16(0xB6) to m.ds.u16(0xB8))
        m.moveTo(125, 114)
        assertTrue(m.cursor.visible)
        m.checkGolden("map-new")
    }

    /** slice15 16-gaul-panel through MAIN: click (75,75) -> `6CB8(4)`; Esc -> `494A(4)`, pointer at `anchor(4)`. */
    @Test
    fun gaulPanel() {
        val r = mapLoop { run ->
            run.loadSave("0.CSV")
            redrawMap(run.m, 0xFF)
            run.m.rng.seed(0x1B0F, 0xE6F9)
        } ?: return
        val m = r.m
        m.click(75, 75)
        m.checkGolden("city-gaul")
        m.esc()
        assertEquals(66 to 96, m.ds.u16(0xB6) to m.ds.u16(0xB8))
        assertEquals(anchor(m.ds, 4), m.ds.u16(0xB6) to m.ds.u16(0xB8))
        m.moveTo(125, 114)
        m.checkGolden("map-0csv")
    }

    /** Italia 's' (`73F2` -> `69CC`): the provinces-P box; a click closes it, `5614` redraws the menu (item 5 unlit). */
    @Test
    fun provinceListFromPanel() {
        val r = mapLoop() ?: return
        val m = r.m
        m.click(145, 117)
        m.char('s')
        m.checkGoldenRect("provinces-P", 24, 64, 295, 117)
        m.click(145, 117)
        m.checkGolden("city-italia")
    }

    /**
     * slice15 11-tribute: Italia (click (145,117)), 't' -> `7CE0(0)`: `5614(6054, 1)`, `585B(6054, 1, FFFF)` (rate 1),
     * waiting in `54C8(6054, 1)` with the pointer at (145,117), push depth 3.
     */
    @Test
    fun tribute() {
        val r = mapLoop() ?: return
        val m = r.m
        m.click(145, 117)
        assertEquals(1, GameState(m.ds).tributeRate(0))
        m.char('t')
        assertTrue(m.cursor.visible)
        assertEquals(145 to 117, m.ds.u16(0xB6) to m.ds.u16(0xB8))
        assertEquals(listOf(0xFFFF, 3), listOf(m.ds.u16(0x686), m.ds.u8(0x68A)))
        m.checkGolden("tribute")
        capture("slice15/panels/tribute.bin")?.let { cap ->
            assertEquals(1, cap.u8(GameState.PROVINCES + 0x16))
            assertEquals(cap.u16(0xB6) to cap.u16(0xB8), m.ds.u16(0xB6) to m.ds.u16(0xB8))
            assertEquals(listOf(cap.u16(0x686), cap.u8(0x68A)), listOf(m.ds.u16(0x686), m.ds.u8(0x68A)))
        }
    }

    /**
     * slice15 12-tribute-policy: Italia, 'p' -> `7D42`: `5614(60AE, 1)`, `585B(60AE, [5FC0] = 1, FFFF)`, waiting in
     * `54C8`. 'e' (item 0) -> `5FC0` = 0 and Italia's (status 4) +0x16 = 0; `7366` redraws its menu (`7380`).
     */
    @Test
    fun tributePolicy() {
        val r = mapLoop() ?: return
        val m = r.m
        m.click(145, 117)
        m.char('p')
        assertTrue(m.cursor.visible)
        assertEquals(listOf(0xFFFF, 3), listOf(m.ds.u16(0x686), m.ds.u8(0x68A)))
        m.checkGolden("tribute-policy")
        capture("slice15/panels/tribute-policy.bin")?.let { cap ->
            assertEquals(1 to 4, cap.u8(GameState.TRIBUTE_POLICY) to cap.u8(GameState.PROVINCES + 0x19))
            assertEquals(cap.u8(GameState.TRIBUTE_POLICY), m.ds.u8(GameState.TRIBUTE_POLICY))
            assertEquals(listOf(cap.u16(0x686), cap.u8(0x68A)), listOf(m.ds.u16(0x686), m.ds.u8(0x68A)))
        }
        m.char('e')
        assertEquals(0, m.ds.u8(GameState.TRIBUTE_POLICY))
        assertEquals(0, GameState(m.ds).tributeRate(0))
        assertEquals(2, m.ds.u8(0x68A))
        m.checkGolden("city-italia")
    }

    /**
     * slice15 10-hold-games: Italia, 'h' -> `3457`: `1D55(0)`, `5614(15C2, 1)`, waiting in `54C8(15C2, 0)` with the
     * pointer at (145,117), push depth 3 (`7366`, `3457`, `54C8`).
     */
    @Test
    fun gamesItalia() {
        val r = mapLoop() ?: return
        val m = r.m
        m.click(145, 117)
        m.char('h')
        assertTrue(m.cursor.visible)
        assertEquals(listOf(0xFFFF, 3), listOf(m.ds.u16(0x686), m.ds.u8(0x68A)))
        m.checkGolden("games-italia")
        capture("slice15/panels/hold-games.bin")?.let { cap ->
            assertEquals(cap.u16(0xB6) to cap.u16(0xB8), m.ds.u16(0xB6) to m.ds.u16(0xB8))
            assertEquals(listOf(cap.u16(0x686), cap.u8(0x68A)), listOf(m.ds.u16(0x686), m.ds.u8(0x68A)))
        }
    }

    /** Holds [bits] until [done], at most 20 ticks (Q-INPUT-02: 8 px per 2 ticks), then releases. */
    private fun GameMachine.hold(bits: Int, done: GameMachine.() -> Boolean) {
        post(GameAction.Direction(bits, true))
        var n = 0
        while (!done()) {
            assertTrue(n++ < 20, "pointer stalled at ${ds.u16(0xB6)},${ds.u16(0xB8)}")
            tick()
        }
        post(GameAction.Direction(bits, false))
        tick()
    }

    /** No-mouse map-new: Right to x 133, Down to y 122 (location 0, nomouse-italia.bin `B6/B8`), Space (left). */
    private fun GameMachine.noMouseItalia() {
        assertEquals(125 to 114, ds.u16(0xB6) to ds.u16(0xB8))
        hold(1) { ds.u16(0xB6) == 133 }
        hold(4) { ds.u16(0xB8) == 122 }
        assertEquals(133 to 122, ds.u16(0xB6) to ds.u16(0xB8))
        key(GameAction.Char(' '.code))
    }

    /** No-mouse [mapLoop] into Italia: `54C8(5A30)` lights item 0 (`5901`), pointer hidden; Italia draws no RNG. */
    private fun noMouseItaliaPanel(hooks: GameHooks = GameHooks()): MapRun? {
        val r = mapLoop(noMouse = true, hooks = hooks) ?: return null
        val m = r.m
        assertEquals(0, m.ds.u16(0xBA))
        val rng = m.rng.state()
        m.noMouseItalia()
        assertEquals(rng, m.rng.state())
        assertFalse(m.cursor.visible)
        return r
    }

    /** slice17 20-nomouse-italia: no driver, Italia by keys, item 0 lit. */
    @Test
    fun nomouseItalia() {
        val m = noMouseItaliaPanel()?.m ?: return
        m.checkGolden("nomouse-italia")
        capture("slice17/panels/nomouse-italia.bin")?.let { cap ->
            assertEquals(cap.u16(0xBA), m.ds.u16(0xBA))
            assertEquals(cap.u16(0xB6) to cap.u16(0xB8), m.ds.u16(0xB6) to m.ds.u16(0xB8))
        }
    }

    /**
     * slice17 21-nomouse-msg: 'b' lights Build Fleet (3); the hook shows `59D4(1218)` (`2458` is 3c). Space closes it;
     * 'c' -> `494A(0)`, which ends with `5D29(1)` (`4A13..4A16`), pointer at `anchor(0)`.
     */
    @Test
    fun nomouseMsg() {
        val hooks = object : GameHooks() {
            override suspend fun GameScheduler.buildFleet(m: GameMachine, loc: Int) = messageBox(m, m.ds.cstr(0x1218))
        }
        val r = noMouseItaliaPanel(hooks) ?: return
        val m = r.m
        m.char('b')
        assertEquals("You cannot command any\nfleets at this rank", m.ds.cstr(0x1218))
        assertFalse(m.cursor.visible)
        m.checkGolden("nomouse-msg")
        capture("slice17/panels/nomouse-msg.bin")?.let { cap ->
            assertEquals(cap.cstr(0x1218), m.ds.cstr(0x1218))
            assertEquals(cap.u16(0xB6) to cap.u16(0xB8), m.ds.u16(0xB6) to m.ds.u16(0xB8))
        }
        m.key(GameAction.Char(' '.code))
        r.songs.clear()
        m.char('c')
        assertEquals(listOf(1), r.songs)
        assertEquals(anchor(m.ds, 0), m.ds.u16(0xB6) to m.ds.u16(0xB8))
    }

    /**
     * Lists close on Space/Enter without a driver (`35F9` -> `3603`): no-mouse Italia, 's' -> `69CC`, box (24,64)-(295,117).
     * Its footer is `[3E40]` (`6A86`), "Hit any key to continue" (`3E16`) without a driver, so it matches provinces-P
     * ("Click to continue") outside rows 105..113 only. The whole box: SHA-256 of `tools/panel.py`'s `province_list`
     * on `slice17/panels/nomouse-italia.bin` (`3E40` = 3E16); `panel.py provinces nomouse-italia.bin
     * 06-provinces-P-raw.png` differs in 271 px, all in (109,105)-(209,113).
     * `359B` returns on any key, so 'x' closes it too; Enter-as-right-click can't be told apart from Enter-as-key here.
     */
    @Test
    fun nomouseList() {
        val m = noMouseItaliaPanel()?.m ?: return
        assertEquals("Hit any key to continue", m.ds.cstr(m.ds.u16(0x3E40)))
        capture("slice17/panels/nomouse-italia.bin")?.let { cap -> assertEquals(0x3E16, cap.u16(0x3E40)) }
        // `585B` no-driver mark: fill (x + 2, y + 3)-(x + 6, y + 5), colour 8 lit else `[6346]`.
        val d = MenuDesc(m.ds, 0x5A30)
        fun row(k: Int) = d.y1 + d.boxY1(k)
        fun mark(k: Int) = m.display.screen.get(d.x1 + d.boxX1(k) + 4, row(k) + 4)
        capture("slice17/panels/nomouse-italia.bin")?.let { cap -> assertEquals(cap.u16(0x6346), m.ds.u16(0x6346)) }
        assertEquals(listOf(8, m.ds.u16(0x6346)), listOf(mark(0), mark(5)))
        for (close in listOf(GameAction.Confirm, GameAction.Char(' '.code), GameAction.Char('x'.code))) {
            val before = m.display.screen.pixels.copyOf()
            m.char('s')
            assertFalse(m.cursor.visible)
            m.checkGoldenRect("provinces-P", 24, 64, 295, 104)
            m.checkGoldenRect("provinces-P", 24, 114, 295, 117)
            val fb = m.display.screen
            assertEquals(
                "eec48dc183da45f4dd4220189f08f79aeb95bcfa5dfc9c2c30e1db756bdaedfe",
                Sha256.hex(ByteArray(272 * 54) { fb.get(24 + it % 272, 64 + it / 272).toByte() }),
            )
            m.key(close)
            // First pass: `7385..73A2` `5614` redraws the menu unlit, so item 0's row (inside the box) goes unlit;
            // `54C8(5A30, [bp-4] = 5)` lights item 5 (`5901`) at y 152, below the box. Later passes start with item 5 lit.
            assertEquals(listOf(m.ds.u16(0x6346), 8), listOf(mark(0), mark(5)))
            val skip = if (close == GameAction.Confirm) row(0) until d.y1 + d.boxY2(0) else IntRange.EMPTY
            assertEquals(!skip.isEmpty(), skip.any { y -> (24..295).any { x -> before[y * 320 + x] != fb.get(x, y).toByte() } })
            for (y in 64..117) for (x in 24..295) {
                if (y in skip) continue
                assertEquals(before[y * 320 + x], m.display.screen.pixels[y * 320 + x], "$close at $x,$y")
            }
        }
    }

    /** Kit check: [assertBox] accepts the `59D4` box on screen and rejects another text's. */
    @Test
    fun assertBoxMatchesMessageBox() {
        var text = ""
        val r = mapHandoff { run ->
            waitInput(run.m)
            text = run.m.ds.cstr(0x672)
            messageBox(run.m, text)
        } ?: return
        r.m.char('x')
        assertEquals("Really Quit?", text)
        r.m.assertBox(text)
        assertFails { r.m.assertBox("Really Quit") }
    }
}
