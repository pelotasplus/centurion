package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.StrategicMapEntry
import pl.pelotasplus.centurion.boot.play
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.machine.runReplay
import pl.pelotasplus.centurion.machine.snapshot
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.SaveMeta
import pl.pelotasplus.centurion.state.SaveReadResult
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.importShippedSaves
import pl.pelotasplus.centurion.strategic.ALLIANCES
import pl.pelotasplus.centurion.strategic.END_TURN_RECT
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.INVASION_ODDS
import pl.pelotasplus.centurion.strategic.LEGION_SLOTS
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.strategic.NEGO_MENU
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.RecordingHooks
import pl.pelotasplus.centurion.strategic.SAVE_DESC
import pl.pelotasplus.centurion.strategic.StrategicHooks
import pl.pelotasplus.centurion.strategic.TRIBUTE_TOTAL
import pl.pelotasplus.centurion.strategic.anchor
import pl.pelotasplus.centurion.strategic.strategic
import pl.pelotasplus.centurion.timing.GameScheduler
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Boot to the strategic map and through it, input only via `post` → `tick` (runReplay). Seed 4, Confirm at tick 100,
 * Skip at tick 3100 (title, t0 + 3000 as BootEndToEndTest), handoff and MAIN `07D0` map draw at tick 3100 + 0x2D0.
 * DS groups from `captures/slice15/panels/map-new.bin`; goldens per golden/README.md. The pointer is moved to the
 * golden's position before each compare: `map-new` (125,114), `control-menu` (155,92).
 */
class StrategicEndToEndTest {
    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

    private class Run(val hooks: RecordingHooks = RecordingHooks(), val songs: MutableList<Int> = mutableListOf()) {
        var outcome: BootOutcome? = null
        lateinit var m: GameMachine
    }

    /**
     * [hooks] replace [Run.hooks] in the entry; [save] (a game file) is scattered into DS at the handoff, then [poke]
     * runs on the machine.
     */
    private fun replay(
        dir: File,
        log: List<Pair<Long, GameAction>>,
        ticks: Long,
        hooks: StrategicHooks? = null,
        save: String? = null,
        saves: SaveStorage = MemorySaveStorage(),
        poke: (GameMachine) -> Unit = {},
    ): Run {
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
        val r = Run()
        val sink = object : MusicSink {
            override fun play(song: Int) { r.songs += song }
            override fun stop() {}
        }
        r.m = runReplay(
            make = {
                val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
                GameMachine(ds, GameAssets.boot(ready), sink, GameAssets.strategic(ready), saves = saves)
            },
            script = { m ->
                r.outcome = play(m, StrategicMapEntry(hooks ?: r.hooks), onHandoff = {
                    r.songs.clear()
                    if (save != null) SaveChunks.scatter(it.ds, TestData.readGameFile(dir, save))
                    poke(it)
                })
            },
            log = log,
            ticks = ticks,
        )
        return r
    }

    private fun GameMachine.check(name: String) =
        assertNull(compareGolden(display.screen.toArgb(display.dac.toPalette()), File(goldenDir, "$name.png").path), name)

    private fun capture(path: String): DsImage? = TestData.reDirOrSkip()?.let { DsImage(File(it, "captures/$path").readBytes()) }

    @Test
    fun bootToMap() {
        val dir = TestData.dataDirOrSkip() ?: return
        val r = replay(dir, BOOT, MAP)
        val m = r.m
        val ds = m.ds
        assertEquals(InputContext.StrategicMap, m.context)
        assertNull(r.outcome)
        assertEquals(emptyList(), r.hooks.calls)
        assertEquals(listOf(1), r.songs)
        m.check("map-new")
        assertEquals(0x1B0F to 0xE6F9, m.rng.state())

        fun words(at: Int, n: Int) = (0 until n).map { ds.u16(at + 2 * it) }
        assertEquals(listOf(0x000F, 0x000F, 0, 0xFFFF), listOf(ds.u16(0x9AFA), ds.u16(0x9B69), ds.u8(0x9B6A), ds.u16(0x9B24)))
        assertEquals(listOf(125, 114, 125, 114, 0xFFFF), words(0xB6, 2) + words(0x680, 2) + ds.u16(0x686))
        assertEquals(listOf(0, 0, 0x0137, 0x00B9, 0xFFFF, 0x3E2E, 0xFFFF), words(0xBC, 4) + ds.u16(0xBA) + ds.u16(0x3E40) + ds.u16(0x254))
        assertEquals("275 BC", ds.cstr(0xAC60))
        val save = SaveChunks.gather(ds)
        val newGame = m.strategic.newGame
        assertEquals(newGame.size, save.size)
        assertEquals((0 until 4) + (12 until newGame.size), save.indices.filter { save[it] == newGame[it] })

        val cap = capture("slice15/panels/map-new.bin") ?: return
        val bytes = listOf(0x9AFA to 2, 0x9B69 to 2, 0x9B6A to 1, 0x9B24 to 2, 0xB6 to 4, 0x680 to 4, 0x686 to 2, 0xBA to 10, 0x3E40 to 2, 0x254 to 2, 0xAC60 to 7, 0xC8 to 4)
        for ((at, n) in bytes) {
            assertEquals((at until at + n).map(cap::u8), (at until at + n).map(ds::u8), "DS:%04X".format(at))
        }
        assertContentEquals(SaveChunks.gather(cap), save)
    }

    @Test
    fun nameBoxReplay() {
        val dir = TestData.dataDirOrSkip() ?: return
        val r = replay(dir, BOOT + NAME_BOX, MAP + 5)
        r.m.check("namebox-31")
        assertEquals("Mare Adriaticum", r.m.ds.cstr(0xAC60))
        val back = replay(dir, BOOT + NAME_BOX + NAME_BOX_CLOSE, MAP + 12)
        back.m.check("map-new")
        assertEquals(emptyList(), back.hooks.calls)
        assertNull(back.outcome)
    }

    @Test
    fun menuReplay() {
        val dir = TestData.dataDirOrSkip() ?: return
        val r = replay(dir, BOOT + MENU, MAP + 5)
        r.m.check("control-menu")
        assertEquals(155 to 92, r.m.ds.u16(0x680) to r.m.ds.u16(0x682))
        val back = replay(dir, BOOT + MENU + MENU_CLOSE, MAP + 12)
        back.m.check("map-new")
        // showMap's 494A(0) and the date redraw 494A(0xFF) after 1A8B each start song 1.
        assertEquals(listOf(1, 1), back.songs)
        assertNull(back.outcome)
    }

    @Test
    fun deterministic() {
        val dir = TestData.dataDirOrSkip() ?: return
        val log = BOOT + NAME_BOX + NAME_BOX_CLOSE + (MENU + MENU_CLOSE).map { (t, a) -> t + 12 to a }
        val a = replay(dir, log, MAP + 30)
        val b = replay(dir, log, MAP + 30)
        a.m.check("map-new")
        assertEquals(a.m.snapshot(), b.m.snapshot())
        assertEquals(listOf(1, 1), a.songs)
    }

    @Test
    fun quit() {
        val dir = TestData.dataDirOrSkip() ?: return
        val r = replay(dir, BOOT + listOf(MAP + 1 to GameAction.Char('q'.code), MAP + 5 to GameAction.Char('y'.code)), MAP + 9)
        assertEquals(BootOutcome.GameOver(MapOutcome.Quit), r.outcome)
        assertEquals(emptyList(), r.hooks.calls)
    }

    /** Ticks of PanelTestKit's input helpers, as a replay log from [t]; [at] is the log so far and its last tick. */
    private class Script(var t: Long = MAP + 1) {
        val log = mutableListOf<Pair<Long, GameAction>>()
        fun at(): Pair<List<Pair<Long, GameAction>>, Long> = log.toList() to t - 1
        fun move(x: Int, y: Int) = apply { log += t to GameAction.PointerMove(x, y); t += 1 }
        fun key(a: GameAction) = apply { log += t to a; t += 3 }
        fun char(c: Char) = key(GameAction.Char(c.code))
        fun type(text: String) = apply { for (c in text) char(c) }
        fun esc() = key(GameAction.Cancel)
        fun wait(n: Int) = apply { t += n }
        fun click(x: Int, y: Int, button: Int = 1) = apply {
            log += t to GameAction.PointerMove(x, y)
            log += t to GameAction.PointerButton(button, true)
            log += t + 1 to GameAction.PointerButton(button, false)
            t += 4
        }
    }

    private fun panels(dir: File, at: Pair<List<Pair<Long, GameAction>>, Long>, save: String? = null) =
        replay(dir, BOOT + at.first, at.second, hooks = GameHooks(), save = save)

    /**
     * slice15 03-italia-panel / 11-tribute through MAIN from boot: click (145,117) -> `7366`; 't' -> `7CE0(0)`; 'i'
     * (item 2) -> Italia's +0x16 = 2; 'c' -> `494A(0)` (`73F7..7409`), which ends with `5D29(1)` (`4A13..4A16`).
     */
    @Test
    fun italiaReplay() {
        val dir = TestData.dataDirOrSkip() ?: return
        val s = Script().click(145, 117)
        panels(dir, s.at()).m.checkGolden("city-italia")
        s.char('t')
        panels(dir, s.at()).m.checkGolden("tribute")
        s.char('i')
        assertEquals(2, GameState(panels(dir, s.at()).m.ds).tributeRate(0))
        s.char('c').move(125, 114)
        val r = panels(dir, s.at())
        val m = r.m
        assertEquals(125 to 114, anchor(m.ds, 0))
        m.checkGolden("map-new")
        assertEquals(2, GameState(m.ds).tributeRate(0))
        assertEquals(listOf(1, 1), r.songs)
        assertNull(r.outcome)
    }

    /**
     * slice15 16-gaul-panel from boot: 0.CSV scattered at the handoff, so `showMap` draws it; the RNG is the boot's
     * (saves hold none), 1B0F/E6F9 as 0csv-map.bin. Click (75,75) -> `6CB8(4)`, RNG F729/75A9 as gaul.bin; Esc -> map.
     */
    @Test
    fun gaulReplay() {
        val dir = TestData.dataDirOrSkip() ?: return
        val s = Script()
        assertEquals(0x1B0F to 0xE6F9, panels(dir, s.at(), "0.CSV").m.rng.state())
        s.click(75, 75)
        val g = panels(dir, s.at(), "0.CSV").m
        g.checkGolden("city-gaul")
        assertEquals(0xF729 to 0x75A9, g.rng.state())
        s.esc().move(125, 114)
        val r = panels(dir, s.at(), "0.CSV")
        r.m.checkGolden("map-0csv")
        assertNull(r.outcome)
    }

    /** slice15 05-legions-L and 06-provinces-P through MAIN from boot: pointer (155,92), 'l', click, 'p', click. */
    @Test
    fun listsReplay() {
        val dir = TestData.dataDirOrSkip() ?: return
        val s = Script().move(155, 92).char('l')
        panels(dir, s.at()).m.checkGolden("legions-L")
        s.click(125, 114).char('p')
        panels(dir, s.at()).m.checkGolden("provinces-P")
        s.click(125, 114)
        val r = panels(dir, s.at())
        r.m.checkGolden("map-new")
        assertNull(r.outcome)
    }

    /**
     * [italiaReplay]'s log, then [gaulReplay]'s, twice: same DS, screen and songs. The whole log runs on 0.CSV because
     * the Gaul half needs it. Italia leaves tribute rate 2; the Gaul draw leaves RNG F729/75A9 (gaul.bin).
     */
    @Test
    fun deterministicPanels() {
        val dir = TestData.dataDirOrSkip() ?: return
        val s = Script().click(145, 117).char('t').char('i').char('c').move(125, 114).click(75, 75)
        assertEquals(0xF729 to 0x75A9, panels(dir, s.at(), "0.CSV").m.rng.state())
        s.esc().move(125, 114)
        val a = panels(dir, s.at(), "0.CSV")
        val b = panels(dir, s.at(), "0.CSV")
        assertEquals(2, GameState(a.m.ds).tributeRate(0))
        assertEquals(a.m.snapshot(), b.m.snapshot())
        assertEquals(a.songs, b.songs)
    }

    /** Map-new as booted (RNG 1B0F/E6F9), rank poked 2, treasury 1000, with [GameHooks]. */
    private fun legions(dir: File, at: Pair<List<Pair<Long, GameAction>>, Long>) =
        replay(dir, BOOT + at.first, at.second, hooks = GameHooks()) {
            it.rank(2)
            GameState(it.ds).treasury = 1000
        }

    /**
     * Map-new, rank 2, treasury 1000, through MAIN from boot. Italia (145,117), 'l' -> `4065`, 'r', 'i' -> `4392(0, 0)`:
     * the `4733` box shows before `44AE` charges 20 (`1EC8[0]`); its only draw is `rand(23)` = 11 -> commander 12
     * (Italia's banner draws nothing, Q-PANEL-01), RNG 1B0F/E6F9 -> 3B22/4654. Click, 'c' (`1C0A` Continue). 'b' ->
     * `2458(0)`, 't' -> `26D0`, '+' twice, 'o' (OK) buys 2 triremes at 5 (`11FB`); 'c' (`11DC` Continue, `2615`:
     * slot 0 Forming at 32); 'c' (`5A30` Continue) leaves the panel. Right click Italia -> `08EF` -> `3BAF(0, 0)`: two
     * legions, one ready -> "  Select Legion  " in `1B7E` (`1B84` 52); '2' (legion 1, Forming) -> box `1D0E`; click,
     * '1' -> `3EA3(0)` (`1B52` 31) and `382A` waits; Esc -> `494A(FF)`, nothing moved. 'f' -> `2FD6` lists the one
     * fleet; a click at the pointer restores the screen. End Turn is never pressed, so no later draw: final RNG 3B22/4654. A second run is equal.
     */
    @Test
    fun legionsAndFleets() {
        val dir = TestData.dataDirOrSkip() ?: return
        val s = Script().click(145, 117).char('l').char('r').char('i')
        legions(dir, s.at()).m.let { m ->
            m.assertBox("Fabius Hirrus is assigned\nto command II Ital")
            assertEquals(1000, GameState(m.ds).treasury)
            assertEquals(0x3B22 to 0x4654, m.rng.state())
        }
        s.click(160, 100).char('c').char('b').char('t').char('+').char('+').char('o')
        legions(dir, s.at()).m.let { m ->
            assertEquals(2, GameState(m.ds).ships(0, 0))
            assertEquals(970, GameState(m.ds).treasury)
        }
        s.char('c').char('c')
        val map = legions(dir, s.at()).m
        assertEquals(2, GameState(map.ds).fleetStatus(0))
        s.click(145, 117, 2)
        legions(dir, s.at()).m.let { m ->
            assertEquals(0xFFFF, MenuDesc(m.ds, 0x1B7E).active)
            assertEquals(52, m.ds.u16(0x1B84))
        }
        s.char('2')
        legions(dir, s.at()).m.assertBox(map.ds.cstr(0x1D0E))
        s.click(160, 100).char('1')
        legions(dir, s.at()).m.let { m ->
            assertEquals(31, m.ds.u16(0x1B52))
            assertEquals(0, m.ds.u16(0x1B90))
            assertFalse(map.rect(2, 0, 317, 31) == m.rect(2, 0, 317, 31), "move box")
        }
        s.esc()
        val stayed = legions(dir, s.at()).m
        assertEquals(map.rect(2, 0, 317, 31), stayed.rect(2, 0, 317, 31))
        s.char('f')
        legions(dir, s.at()).m.let { m ->
            assertEquals(1, m.ds.u8(0xA6A1))
            assertFalse(stayed.rect(2, 76, 317, 123) == m.rect(2, 76, 317, 123), "fleet list")
        }
        s.click(160, 100)
        val a = legions(dir, s.at())
        val b = legions(dir, s.at())
        val m = a.m
        val st = GameState(m.ds)
        assertEquals(stayed.pointer(), m.pointer())
        assertContentEquals(stayed.display.screen.pixels, m.display.screen.pixels)
        assertEquals(InputContext.StrategicMap, m.context)
        assertNull(a.outcome)
        assertEquals(970, st.treasury)
        assertEquals(800, st.manpower(0))
        assertEquals(
            listOf(0, 4200, 2, 2, 12, 0, 0),
            listOf(st.legionType(1), st.infantry(1), st.legionNumber(1), st.legionStatus(1), st.commander(1), st.legionLoc(1), st.legionStatus(0)),
        )
        assertEquals(0, st.legionLoc(0))
        assertEquals(0x3B22 to 0x4654, m.rng.state())
        assertEquals(
            listOf(2, 0, 0, 32, 0, 2, 0xFF),
            listOf(st.ships(0, 0), st.ships(0, 1), st.ships(0, 2), st.fleetLoc(0), st.fleetHome(0), st.fleetStatus(0), st.fleetLegion(0)),
        )
        assertEquals(m.snapshot(), b.m.snapshot())
        assertEquals(a.songs, b.songs)
    }

    private fun DsImage.dword(at: Int) = u16(at).toLong() or (u16(at + 2).toLong() shl 16)

    /** `captures/[path]`'s state (`copyState`) and Rome's garrison, poked at the handoff, so `showMap` draws it. */
    private fun turnFrom(path: String): ((GameMachine) -> Unit)? {
        val before = capture(path) ?: return null
        return { m ->
            m.ds.copyState(before)
            GARRISON_RANGE.let { (at, n) -> before.bytes.copyInto(m.ds.bytes, at, at, at + n) }
        }
    }

    /** End Turn by 'E' from slice10/turns t076-before: one box (the games demand, "show"), one click. */
    private fun endTurnKey(dir: File, poke: (GameMachine) -> Unit, click: Boolean = true): Pair<Run, TurnHooks> {
        val s = Script().char('E').wait(20)
        if (click) s.click(160, 100).wait(20)
        val hooks = TurnHooks()
        return replay(dir, BOOT + s.log, s.t, hooks = hooks, poke = poke) to hooks
    }

    /**
     * slice10/turns t076 from the map: 'E' -> `09BA` (turn 76 -> 77); step 12 shows the games demand (`turn.py`
     * "show"), one click; then `1D8A` shows the pointer and MAIN waits again. The turn state equals t076-after.bin.
     */
    @Test
    fun endTurnKey() {
        val dir = TestData.dataDirOrSkip() ?: return
        val poke = turnFrom("slice10/turns/t076-before.bin") ?: return
        val after = capture("slice10/turns/t076-after.bin") ?: return
        val (waiting, w) = endTurnKey(dir, poke, click = false)
        assertEquals(emptyList(), w.turns.single().trace)
        assertFalse(waiting.m.cursor.visible)
        waiting.m.assertBox("The people of Rome are bored.\nThe citizens demand a gladiator show.")
        val (r, hooks) = endTurnKey(dir, poke)
        assertNull(r.outcome)
        assertEquals(InputContext.StrategicMap, r.m.context)
        assertTrue(r.m.cursor.visible)
        assertEquals(listOf("show"), hooks.turns.single().trace)
        assertEquals(emptyList(), r.m.ds.turnEquals(after))
        assertEquals(emptyList(), hooks.calls)
    }

    /** [endTurnKey] twice: equal DS and screen; both reached step 12. */
    @Test
    fun endTurnDeterministic() {
        val dir = TestData.dataDirOrSkip() ?: return
        val poke = turnFrom("slice10/turns/t076-before.bin") ?: return
        val (a, ha) = endTurnKey(dir, poke)
        val (b, hb) = endTurnKey(dir, poke)
        assertEquals(listOf("show"), ha.turns.single().trace)
        assertEquals(listOf("show"), hb.turns.single().trace)
        assertContentEquals(a.m.ds.bytes, b.m.ds.bytes)
        assertContentEquals(a.m.display.screen.pixels, b.m.display.screen.pixels)
        assertEquals(a.m.snapshot(), b.m.snapshot())
    }

    /**
     * slice34/rank8 t037 from the map, End Turn clicked (`END_TURN_RECT`): event 2, Nero's fiddle with Q-TURN-04's
     * out-of-bounds rank name, one click; MAIN sees rank 8 (`099E`) -> `victory`: the career box and the known-world
     * box (one click each, built in `AC60`), the parade hook, the credits (a key ends the pages, then the ides page).
     */
    @Test
    fun rank8Victory() {
        val dir = TestData.dataDirOrSkip() ?: return
        val poke = turnFrom("slice34/rank8/t037-before.bin") ?: return
        val nero = "You discover Nero's fiddle in a junk shop\nand donate it to a museum.  The publicity\n" +
            "will help you reach    Upon reaching manhood, the twins founded Rome on the banks\n."
        val known = "The known world lies at your feet."
        fun run(s: Script): Pair<Run, ScriptedHooks> = ScriptedHooks().let { replay(dir, BOOT + s.log, s.t, hooks = it, poke = poke) to it }
        val ds0 = run(Script()).first.m.ds
        val s = Script().click(
            (ds0.s16(END_TURN_RECT) + ds0.s16(END_TURN_RECT + 4)) / 2,
            (ds0.s16(END_TURN_RECT + 2) + ds0.s16(END_TURN_RECT + 6)) / 2,
        ).wait(20)
        run(s).first.m.let { m ->
            m.assertBox(nero)
            assertEquals(8, m.ds.u8(0x5971))
        }
        s.click(160, 100).wait(20)
        run(s).let { (r, hooks) ->
            assertTrue(r.m.ds.cstr(0xAC60).startsWith("THE MAKING OF A CONQUEROR\n"), r.m.ds.cstr(0xAC60))
            assertFalse(r.m.cursor.visible)
            assertEquals(emptyList(), hooks.calls)
            assertNull(r.outcome)
        }
        s.click(160, 100).wait(20)
        run(s).let { (r, hooks) ->
            assertTrue(r.m.ds.cstr(0xAC60).startsWith(known), r.m.ds.cstr(0xAC60))
            assertEquals(emptyList(), hooks.calls)
        }
        s.click(160, 100).wait(20)
        run(s).let { (r, hooks) ->
            assertEquals(listOf("parade"), hooks.calls)
            assertNull(r.outcome)
        }
        s.char(' ').wait(0x168 + 10)
        val (r, hooks) = run(s)
        assertEquals(BootOutcome.GameOver(MapOutcome.Victory), r.outcome)
        assertEquals(listOf("parade"), hooks.calls)
    }

    /**
     * Map-new, turn 3 (no foreign armies, no step 12), Italia the only Roman province (status 4, unrest 50, awe 0,
     * rate 0, no legion), popularity 0, prestige 0. 'E': popularity 5, Italia rate 0 -> unrest 40, loyalty 0 ->
     * 1 (clamp), 40 > 1 -> revolt (`0D13`): no legion, so "Rebellious citizens in Italia…"; popularity (1·5·25)/100
     * = 1, prestige 0 (floored). Steps 9–11 still run: turn 4, treasury unchanged (no income), `C092` += 108. MAIN
     * then shows the loss box `DS:017F` and returns Fallen. Two clicks.
     */
    @Test
    fun fallenAfterEndTurn() {
        val dir = TestData.dataDirOrSkip() ?: return
        val poke: (GameMachine) -> Unit = { m ->
            val st = GameState(m.ds)
            st.turn = 3
            for (p in 1 until GameState.PROVINCE_COUNT) st.setProvinceStatus(p, 0)
            st.setProvinceStatus(0, 4)
            st.setUnrest(0, 50)
            m.ds.w8(GameState.PROVINCES + 0x11, 0)
            st.setTributeRate(0, 0)
            for (k in 0 until LEGION_SLOTS) if (st.legionLoc(k) == 0) { st.setLegionType(k, NONE); st.setLegionLoc(k, NONE) }
            st.popularity = 0
            st.prestige = 0
        }
        val lost = "Rebellious citizens in Italia\nthrow off the Roman yoke!\nYou have lost a province."
        val s = Script().char('E').wait(20)
        TurnHooks().let { h ->
            val r = replay(dir, BOOT + s.log, s.t, hooks = h, poke = poke)
            r.m.assertBox(lost)
            assertNull(r.outcome)
        }
        s.click(160, 100).wait(20)
        val (treasury, c092) = replay(dir, BOOT, MAP, hooks = TurnHooks(), poke = poke).m.ds.let { GameState(it).treasury to it.dword(0xC092) }
        TurnHooks().let { h ->
            val r = replay(dir, BOOT + s.log, s.t, hooks = h, poke = poke)
            r.m.assertBox(r.m.ds.cstr(0x017F))
            assertNull(r.outcome)
            assertEquals(listOf("revolt: province 0 lost"), h.turns.single().trace)
        }
        s.click(160, 100).wait(20)
        val h = TurnHooks()
        val r = replay(dir, BOOT + s.log, s.t, hooks = h, poke = poke)
        val st = GameState(r.m.ds)
        assertEquals(BootOutcome.GameOver(MapOutcome.Fallen), r.outcome)
        assertEquals(listOf("revolt: province 0 lost"), h.turns.single().trace)
        assertEquals(0, st.provinceStatus(0))
        assertEquals(1, st.popularity)
        assertEquals(0, st.prestige)
        assertEquals(4, st.turn)
        assertEquals(treasury, st.treasury)
        assertEquals(c092 + 108, r.m.ds.dword(0xC092))
        assertEquals(emptyList(), h.calls)
    }

    /** Click inside 1-based item [item] of `NEGO_MENU` (`DS:4080`), then wait [after] ticks. */
    private fun Script.negoItem(d: MenuDesc, item: Int, after: Int = 80) = apply {
        val i = item - 1
        click(d.x1 + d.boxX1(i) + 1, d.y1 + d.boxY1(i) + 1).wait(after)
    }

    /** Click for a `7CB2` parley prompt (inside the confined menu range `(8..103, 151..197)`), then wait 5 ticks. */
    private fun Script.negoPrompt(d: MenuDesc) = click(d.x1 + d.boxX1(0) + 1, d.y1 + d.boxY1(0) + 1).wait(5)

    private fun runAllianceFromMap(dir: File, before: DsImage): Pair<Run, NegoHooks> {
        val d = MenuDesc(before, NEGO_MENU)
        val s = Script()
            .click(234, 90).wait(5)
            .char('l').wait(5)
            .char('m').wait(5)
            .click(275, 87).wait(5)
            .negoPrompt(d)
            .negoItem(d, 2)
            .negoItem(d, 1)
            .negoItem(d, 3)
            .negoItem(d, 1)
            .negoPrompt(d)
        val hooks = NegoHooks()
        return replay(dir, BOOT + s.log, s.t, hooks = hooks, poke = { it.ds.copyState(before) }) to hooks
    }

    /**
     * `armenia2` end to end from boot through MAIN, Pontus panel (`6CB8(8)`), `4065` Move, `382A(0)`, `Parley.talk`
     * (8 RNG draws: 1 Pontus panel, 2 Armenia scenery, 5 leader lines). `6EFB` exits `6CB8(8)` with `494A(8)` after
     * `382A`'s `494A(20)`, restoring range `0,0,137,B9` and warping the pointer to Pontus `(234,90)` (matching
     * `armenia2-after.bin` `DS:B6/B8`).
     */
    @Test
    fun allianceFromMap() {
        val dir = TestData.dataDirOrSkip() ?: return
        val before = capture("slice11/nego/armenia2-before.bin") ?: return
        val after = capture("slice11/nego/armenia2-after.bin") ?: return
        val (r, hooks) = runAllianceFromMap(dir, before)
        val m = r.m
        val v = NEGO_VECTORS.first { it.name == "armenia2" }
        assertEquals(emptyList(), m.ds.stateEquals(after))
        assertEquals(v.lines, hooks.parleys.single().trace)
        assertEquals("ally", hooks.parleys.single().outcome)
        assertEquals(anchor(m.ds, 8), m.pointer())
        assertEquals(after.u16(0xB6) to after.u16(0xB8), m.pointer())
        assertEquals(listOf(0, 0, 0x137, 0xB9), listOf(0xBC, 0xBE, 0xC0, 0xC2).map { m.ds.u16(it) })
        assertTrue(m.cursor.visible)
        assertEquals(InputContext.StrategicMap, m.context)
        assertNull(r.outcome)
    }

    /**
     * `queen-guards` end to end from boot through MAIN, Syria panel (`6CB8(6)`), `4065` Move, `382A(0)`, Cleopatra's
     * banquet (song 8) and guards dismissal (`pause(144)` then prompt), back to the map (`494A` -> song 1, Q-MAP-03).
     */
    @Test
    fun queenGuardsFromMap() {
        val dir = TestData.dataDirOrSkip() ?: return
        val before = capture("slice20/nego/queen2-before.bin") ?: return
        val after = capture("slice20/nego/queen2-after.bin") ?: return
        val d = MenuDesc(before, NEGO_MENU)
        val s = Script()
            .click(280, 119).wait(5)
            .char('l').wait(5)
            .char('m').wait(5)
            .click(265, 171).wait(5)
            .negoPrompt(d) // scouts
            .negoItem(d, 1)
            .negoItem(d, 1)
            .negoItem(d, 3)
            .negoItem(d, 1)
            .negoPrompt(d) // alliance (62C9)
            .negoPrompt(d) // banquet (6321)
            .negoItem(d, 3, after = 80 + 150) // 72-tick talk pause + 144-tick guards pause (639A)
            .negoPrompt(d) // guards (63AA)
        val hooks = NegoHooks()
        val r = replay(dir, BOOT + s.log, s.t, hooks = hooks, poke = { it.ds.copyState(before) })
        val m = r.m
        val v = NEGO_VECTORS.first { it.name == "queen-guards" }
        assertEquals(emptyList(), m.ds.stateEquals(after))
        val song8 = r.songs.indexOf(8)
        assertTrue(song8 >= 0 && r.songs.drop(song8 + 1).contains(1), "expected song 8 then 1 in ${r.songs}")
        assertEquals(v.lines, hooks.parleys.single().trace)
        assertEquals("ally", hooks.parleys.single().outcome)
        assertEquals(anchor(m.ds, 6), m.pointer())
        assertEquals(after.u16(0xB6) to after.u16(0xB8), m.pointer())
        assertEquals(listOf(0, 0, 0x137, 0xB9), listOf(0xBC, 0xBE, 0xC0, 0xC2).map { m.ds.u16(it) })
        assertTrue(m.cursor.visible)
        assertEquals(InputContext.StrategicMap, m.context)
        assertNull(r.outcome)
    }

    /**
     * Default `GameHooks.parley` with a recording `landBattle` returning the default false (no Plan 4 yet): Pontus ->
     * Armenia, Aggressive -> Go to War (`landBattle(20,0,255)`). Legion 0 stays at Pontus with `+0E` 1, Armenia stays
     * status 0, prestige/alliances/fleets unchanged, map and pointer range restored.
     */
    @Test
    fun warWithDefaultHooks() {
        val dir = TestData.dataDirOrSkip() ?: return
        val before = capture("slice11/nego/armenia1-before.bin") ?: return
        val d = MenuDesc(before, NEGO_MENU)
        val s = Script()
            .click(234, 90).wait(5)
            .char('l').wait(5)
            .char('m').wait(5)
            .click(275, 87).wait(5)
            .negoPrompt(d) // scouts
            .negoItem(d, 3) // Aggressive -> state 7
            .negoItem(d, 1) // Go to War -> landBattle(20,0,255)
        val hooks = object : GameHooks() {
            val calls = mutableListOf<String>()
            override suspend fun GameScheduler.landBattle(m: GameMachine, p: Int, legion: Int, enemy: Int): Boolean {
                calls += "landBattle($p,$legion,$enemy)"
                return false
            }
        }
        val r = replay(dir, BOOT + s.log, s.t, hooks = hooks, poke = { it.ds.copyState(before) })
        val baseline = Script().move(234, 90).let { b ->
            replay(dir, BOOT + b.log, b.t, hooks = GameHooks(), poke = { it.ds.copyState(before) })
        }
        val m = r.m
        val st0 = GameState(before)
        val st = GameState(m.ds)
        assertEquals(listOf("landBattle(20,0,255)"), hooks.calls)
        assertEquals(8, st.legionLoc(0))
        assertEquals(1, st.legionStatus(0))
        assertEquals(0, st.provinceStatus(20))
        assertEquals(st0.prestige, st.prestige)
        assertEquals(before.u16(ALLIANCES), m.ds.u16(ALLIANCES))
        assertEquals((0 until 6).map { st0.fleetStatus(it) }, (0 until 6).map { st.fleetStatus(it) })
        assertContentEquals(baseline.m.display.screen.pixels, m.display.screen.pixels)
        assertEquals("238 BC", m.ds.cstr(0xAC60))
        assertEquals(1, r.songs.last())
        assertEquals(anchor(m.ds, 8), m.pointer())
        assertEquals(listOf(0, 0, 0x137, 0xB9), listOf(0xBC, 0xBE, 0xC0, 0xC2).map { m.ds.u16(it) })
        assertTrue(m.cursor.visible)
        assertEquals(InputContext.StrategicMap, m.context)
        assertNull(r.outcome)
    }

    /** [allianceFromMap] run twice: equal DS snapshot, framebuffer and songs. */
    @Test
    fun deterministicParley() {
        val dir = TestData.dataDirOrSkip() ?: return
        val before = capture("slice11/nego/armenia2-before.bin") ?: return
        val after = capture("slice11/nego/armenia2-after.bin") ?: return
        val (a, ha) = runAllianceFromMap(dir, before)
        val (b, hb) = runAllianceFromMap(dir, before)
        assertEquals(emptyList(), a.m.ds.stateEquals(after))
        assertEquals(ha.parleys.single().trace, hb.parleys.single().trace)
        assertEquals(a.m.snapshot(), b.m.snapshot())
        assertContentEquals(a.m.display.screen.pixels, b.m.display.screen.pixels)
        assertEquals(a.songs, b.songs)
    }

    private fun shippedSaves(dir: File): MemorySaveStorage =
        MemorySaveStorage().also { importShippedSaves(TestData.source(dir), it) }

    private fun runSaveLoadRoundTrip(dir: File, s: Script): Pair<Run, MemorySaveStorage> {
        val saves = shippedSaves(dir)
        val r = replay(dir, BOOT + s.log, s.t, hooks = GameHooks(), saves = saves) { m ->
            m.ds.w8(INVASION_ODDS, 42)
            m.ds.w8(0x800D, 19)
        }
        return r to saves
    }

    /**
     * Boot -> map -> End Turn -> Italia rate 2 -> Save slot 4 ("Turn1") -> Load slot 1 (`0.CSV`, `map-0csv` golden +
     * Q-SAVE-01 unsaved fields preserved) -> Load slot 4 ("Turn1") -> back on map, strictly via `runReplay` `post`->`tick`.
     */
    @Test
    fun saveAndLoadRoundTripFromMap() {
        val dir = TestData.dataDirOrSkip() ?: return
        val s = Script()

        // Step 1: End Turn (turn 0 -> 1, "274 BC", treasury 28, Italia manpower 5175, C092 == 108).
        s.char('E')
        runSaveLoadRoundTrip(dir, s).first.let { r ->
            val st = GameState(r.m.ds)
            assertEquals(1, st.turn)
            assertEquals("274 BC", r.m.ds.cstr(0xAC60))
            assertEquals(28, st.treasury)
            assertEquals(5175, st.manpower(0))
            assertEquals(108L, r.m.ds.dword(TRIBUTE_TOTAL))
        }

        // Step 2: Click Italia (145,117), 't', 'i' (tribute rate -> 2), 'c' (back on map, pointer warped to (125,114)).
        s.click(145, 117).char('t').char('i').char('c')
        runSaveLoadRoundTrip(dir, s).first.let { r ->
            assertEquals(2, GameState(r.m.ds).tributeRate(0))
            assertEquals(125 to 114, r.m.pointer())
            assertEquals("274 BC", r.m.ds.cstr(0xAC60))
        }

        // Step 3: Esc, 's', '4', type "Turn1", Confirm -> saved slot 3 (1,780 bytes), back on map "274 BC", song 1.
        s.esc().char('s').char('4').type("Turn1").key(GameAction.Confirm)
        val slot3Bytes = runSaveLoadRoundTrip(dir, s).let { (r, saves) ->
            val bytes = assertIs<SaveReadResult.Ok>(saves.read(3)).bytes
            assertEquals(SaveChunks.SIZE, bytes.size)
            assertEquals("274 BC", r.m.ds.cstr(0xAC60))
            assertEquals(1, r.songs.last())
            assertEquals(InputContext.StrategicMap, r.m.context)
            bytes
        }

        // Step 4: Esc, 'l', '1' (loads 0.CSV: turn 37, "238 BC", treasury 150, rank 5, 15 provinces) -> map-0csv golden
        // + Q-SAVE-01 unsaved fields preserved.
        s.esc().char('l').char('1')
        runSaveLoadRoundTrip(dir, s).first.let { r ->
            val m = r.m
            val st = GameState(m.ds)
            assertEquals(37, st.turn)
            assertEquals("238 BC", m.ds.cstr(0xAC60))
            assertEquals(150, st.treasury)
            assertEquals(5, st.rank)
            assertEquals(15, (0 until GameState.PROVINCE_COUNT).count { st.provinceStatus(it) != 0 })
            m.checkGolden("map-0csv")
            assertEquals(0x1B0F to 0xE6F9, m.rng.state())
            assertEquals(42, m.ds.u8(INVASION_ODDS))
            assertEquals(19, m.ds.u8(0x800D))
        }

        // Step 5: Esc, 'l', '4' (reloads slot 3 "Turn1") -> full state + unsaved fields restored.
        s.esc().char('l').char('4')
        val (finalRun, finalSaves) = runSaveLoadRoundTrip(dir, s)
        val m = finalRun.m
        val st = GameState(m.ds)
        val storedSlot3 = assertIs<SaveReadResult.Ok>(finalSaves.read(3)).bytes
        assertContentEquals(slot3Bytes, storedSlot3)
        assertEquals("274 BC", m.ds.cstr(0xAC60))
        assertEquals(1, st.turn)
        assertEquals(28, st.treasury)
        assertEquals(2, st.tributeRate(0))
        assertEquals(5175, st.manpower(0))
        assertEquals(108L, m.ds.dword(TRIBUTE_TOTAL))
        assertEquals("Turn1", m.ds.cstr(SAVE_DESC))
        assertContentEquals(storedSlot3, SaveChunks.gather(m.ds))
        assertEquals(42, m.ds.u8(INVASION_ODDS))
        assertEquals(19, m.ds.u8(0x800D))
        assertEquals(0x1B0F to 0xE6F9, m.rng.state())
        assertEquals(InputContext.StrategicMap, m.context)
        assertTrue(m.cursor.visible)
        assertNull(finalRun.outcome)
    }

    /** Debug-modified sidecar persists across Save, is cleared by New Game, and is restored by Load. */
    @Test
    fun saveLoadDebugModifiedEndToEnd() {
        val dir = TestData.dataDirOrSkip() ?: return
        fun run(s: Script): Pair<Run, MemorySaveStorage> {
            val saves = MemorySaveStorage()
            val r = replay(dir, BOOT + s.log, s.t, hooks = GameHooks(), saves = saves) { it.debugModified = true }
            return r to saves
        }

        // Step 1: Save slot 5 ("Cheated") with debugModified == true.
        val s = Script().esc().char('s').char('5').type("Cheated").key(GameAction.Confirm)
        run(s).let { (r, saves) ->
            assertEquals(SaveChunks.SIZE, assertIs<SaveReadResult.Ok>(saves.read(4)).bytes.size)
            assertEquals(SaveMeta(true), saves.readMeta(4))
            assertEquals("Cheated", r.m.ds.cstr(SAVE_DESC))
            assertTrue(r.m.debugModified)
        }

        // Step 2: New Game clears debugModified.
        s.esc().char('n')
        run(s).first.let { r ->
            assertFalse(r.m.debugModified)
            assertEquals("New Game", r.m.ds.cstr(SAVE_DESC))
        }

        // Step 3: Load slot 5 restores debugModified == true from sidecar.
        s.esc().char('l').char('5')
        val (r, saves) = run(s)
        assertEquals(SaveMeta(true), saves.readMeta(4))
        assertTrue(r.m.debugModified)
        assertEquals("Cheated", r.m.ds.cstr(SAVE_DESC))
        assertEquals(InputContext.StrategicMap, r.m.context)
        assertNull(r.outcome)
    }

    /** [saveAndLoadRoundTripFromMap] run twice on fresh storages: equal snapshot, slot 3 bytes, and songs. */
    @Test
    fun deterministicSaveLoad() {
        val dir = TestData.dataDirOrSkip() ?: return
        val s = Script()
            .char('E')
            .click(145, 117).char('t').char('i').char('c')
            .esc().char('s').char('4').type("Turn1").key(GameAction.Confirm)
            .esc().char('l').char('1')
            .esc().char('l').char('4')
        val (a, savesA) = runSaveLoadRoundTrip(dir, s)
        val (b, savesB) = runSaveLoadRoundTrip(dir, s)
        val slot3A = assertIs<SaveReadResult.Ok>(savesA.read(3)).bytes
        val slot3B = assertIs<SaveReadResult.Ok>(savesB.read(3)).bytes
        assertEquals("Turn1", a.m.ds.cstr(SAVE_DESC))
        assertEquals(1, GameState(a.m.ds).turn)
        assertEquals(2, GameState(a.m.ds).tributeRate(0))
        assertEquals(a.m.snapshot(), b.m.snapshot())
        assertContentEquals(slot3A, slot3B)
        assertEquals(a.songs, b.songs)
    }

    private companion object {
        const val MAP = 3100L + 0x2D0
        val BOOT = listOf(100L to GameAction.Confirm, 3100L to GameAction.Skip)

        /** Click (160,150): location 31 (sea, no fleet): `720B(31)`. */
        val NAME_BOX = listOf(
            MAP + 1 to GameAction.PointerMove(160, 150),
            MAP + 1 to GameAction.PointerButton(1, true),
            MAP + 2 to GameAction.PointerButton(1, false),
        )
        val NAME_BOX_CLOSE = listOf(
            MAP + 6 to GameAction.PointerButton(1, true),
            MAP + 7 to GameAction.PointerButton(1, false),
            MAP + 8 to GameAction.PointerMove(125, 114),
        )
        val MENU = listOf(MAP + 1 to GameAction.PointerMove(155, 92), MAP + 2 to GameAction.Cancel)
        val MENU_CLOSE = listOf(MAP + 6 to GameAction.Cancel, MAP + 7 to GameAction.PointerMove(125, 114))
    }
}
