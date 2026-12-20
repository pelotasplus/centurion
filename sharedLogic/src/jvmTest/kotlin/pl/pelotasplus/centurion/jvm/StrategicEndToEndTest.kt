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
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.strategic.RecordingHooks
import pl.pelotasplus.centurion.strategic.StrategicHooks
import pl.pelotasplus.centurion.strategic.anchor
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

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

    /** [hooks] replace [Run.hooks] in the entry; [save] (a game file) is scattered into DS at the handoff. */
    private fun replay(
        dir: File,
        log: List<Pair<Long, GameAction>>,
        ticks: Long,
        hooks: StrategicHooks? = null,
        save: String? = null,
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
                GameMachine(ds, GameAssets.boot(ready), sink, GameAssets.strategic(ready))
            },
            script = { m ->
                r.outcome = play(m, StrategicMapEntry(hooks ?: r.hooks), onHandoff = {
                    r.songs.clear()
                    if (save != null) SaveChunks.scatter(it.ds, TestData.readGameFile(dir, save))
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
        fun esc() = key(GameAction.Cancel)
        fun click(x: Int, y: Int) = apply {
            log += t to GameAction.PointerMove(x, y)
            log += t to GameAction.PointerButton(1, true)
            log += t + 1 to GameAction.PointerButton(1, false)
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
