package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.arena.ARENA_SONGS
import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.audio.SONGS
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.StrategicMapEntry
import pl.pelotasplus.centurion.boot.play
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.naval.NAVAL_SONGS
import pl.pelotasplus.centurion.race.RACE_GALLERY_LOADED
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.NEGO_MENU
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.redrawMap
import pl.pelotasplus.centurion.strategic.strategic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The songs of the whole game, scene by scene, each from the map and back to it. The lists start with the map's own
 * song; stops in a row count as one ([merged]), as only the first is heard.
 */
class SongTourTest {

    private fun GameMachine.until(what: String, limit: Int = 30_000, done: () -> Boolean) {
        var n = 0
        while (!done()) {
            assertTrue(n++ < limit, "$what: not after $limit ticks, in $context, '${ds.cstr(MESSAGE)}'")
            tick()
        }
    }

    private fun GameMachine.untilMap(limit: Int = 200) = until("the map", limit) { context == InputContext.StrategicMap && cursor.visible }

    private fun List<Int>.merged() = filterIndexed { i, e -> e != STOP || i == 0 || this[i - 1] != STOP }

    /** The map of `0.CSV`, then [setup]. */
    private fun csvMap(setup: (GameMachine) -> Unit = {}): MapRun? = mapLoop { run ->
        run.loadSave("0.CSV")
        setup(run.m)
        redrawMap(run.m, NONE)
    }

    /** Clicks [item] (from 0) of the parley's menu, or its "continue" prompt, then waits. */
    private fun GameMachine.parley(item: Int, wait: Int) {
        val d = MenuDesc(ds, NEGO_MENU)
        click(d.x1 + d.boxX1(item) + 1, d.y1 + d.boxY1(item) + 1)
        repeat(wait) { tick() }
    }

    // ------------------------------------------------------------------ the scenes

    /** The whole boot, no key after the question. */
    private fun titleToMapRun(): MapRun? {
        val ready = readyOrSkip() ?: return null
        val dir = TestData.dataDirOrSkip() ?: return null
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
        val events = mutableListOf<Int>()
        val sink = object : MusicSink {
            override fun play(song: Int) { events += song }
            override fun stop() { events += STOP }
        }
        val m = GameMachine(ds, GameAssets.boot(ready), sink, GameAssets.strategic(ready))
        m.start { play(m, StrategicMapEntry()) }
        while (m.ticks < 99) m.tick()
        assertEquals(emptyList(), events, "the question is silent")
        m.post(GameAction.Confirm)
        m.untilMap(limit = 10_000)
        return MapRun(m, dir, events)
    }

    /** Legion I from Pontus to war in Armenia, which is no barbarian province; to the report and back. */
    private fun battleRun(): MapRun? {
        val r = csvMap { GameState(it.ds).setLegionStatus(0, 0) } ?: return null
        val m = r.m
        m.clickAnchor(8, button = 2)
        m.clickAnchor(20)
        m.parley(0, 5) // the scouts
        m.parley(2, 80) // Aggressive
        m.parley(0, 0) // Go to War
        m.until("the battle", 200) { m.context == InputContext.LandBattle }
        with(BattleEndToEndTest()) { m.pickBalancedFrontalAssault() }
        m.until("the report") { m.ds.cstr(MESSAGE).startsWith("A Glorious Victory!") }
        m.click(160, 100)
        m.untilMap()
        return r
    }

    /** Syria's legion to Egypt: the alliance, dinner with Cleopatra, and her guards (`captures/slice20/nego/queen2`). */
    private fun banquetRun(): MapRun? {
        TestData.dataDirOrSkip() ?: return null
        val before = capture("slice20/nego/queen2-before.bin") ?: return null
        val r = mapLoop { run ->
            run.m.ds.copyState(before)
            redrawMap(run.m, NONE)
        } ?: return null
        val m = r.m
        m.click(280, 119)
        m.char('l')
        m.char('m')
        m.click(265, 171)
        m.parley(0, 5) // the scouts
        for (item in listOf(0, 0, 2, 0)) m.parley(item, 80)
        assertEquals(STOP, r.events.last(), "the talk is silent")
        m.parley(0, 5) // the alliance
        assertEquals(8, r.events.last(), "the banquet")
        m.parley(0, 5) // the banquet's prompt
        m.parley(2, 230)
        assertEquals(8, r.events.last(), "to the guards' prompt")
        m.parley(0, 5)
        m.untilMap()
        return r
    }

    /** Caesar on the map, the boxes, the parade and all of the end credits; [atParadeEnd] sees the credits' first tick. */
    private fun victoryRun(atParadeEnd: (List<Int>) -> Unit = {}): MapRun? {
        var ended = false
        val r = mapHandoff { run ->
            run.loadSave("0.CSV")
            run.m.rank(8)
            with(StrategicMapEntry()) { run(run.m) }
            ended = true
        } ?: return null
        val m = r.m
        m.click(300, 20) // Scythia's name; the rank is looked at after it
        m.char('x')
        repeat(20) { m.tick() }
        repeat(2) { m.click(160, 100); repeat(20) { m.tick() } } // his career, the known world
        assertEquals(0xFFFF, m.ds.u16(RACE_GALLERY_LOADED), "the parade")
        m.until("the parade's end", 2_000) { m.ds.u16(RACE_GALLERY_LOADED) == 0 }
        atParadeEnd(r.events.toList())
        m.until("the end of the game", 5_000) { ended }
        assertEquals(MapOutcome.Victory, m.gameOver)
        return r
    }

    // ------------------------------------------------------------------ their songs

    /** `ov1:B75F`; `017f:4A16`. */
    @Test
    fun titleToMap() {
        val r = titleToMapRun() ?: return
        assertEquals(listOf(STOP, 0, STOP, 1), r.events.merged())
    }

    /** Q-MAP-03: `5D29` does nothing while song 1 is current. */
    @Test
    fun endTurnAndRedrawKeepTheTune() {
        val r = mapLoop() ?: return
        r.m.char('m')
        assertEquals(listOf(1), r.events, "redraw")
        val turn = GameState(r.m.ds).turn
        r.m.char('e')
        r.m.untilMap()
        assertEquals(turn + 1, GameState(r.m.ds).turn)
        assertEquals(listOf(1), r.events, "End Turn")
    }

    /** `0866`. */
    @Test
    fun provincePanelAndBack() {
        val r = csvMap() ?: return
        r.m.clickAnchor(11)
        assertEquals(listOf(1, STOP), r.events, "the panel is silent")
        r.m.char('c')
        r.m.untilMap()
        assertEquals(listOf(1, STOP, 1), r.events)
    }

    /** `398F`, `ov2:DF31`; `E064`, `E077`; `E236`, `E4ED`; `E1F4`. */
    @Test
    fun battleAndBack() {
        val r = battleRun() ?: return
        assertEquals(listOf(1, STOP, 11, 12, STOP, 11, STOP, 1), r.events.merged())
    }

    /** As [battleAndBack], in Alpes: `ov2:BC9B..BCCB` picks the barbarians' pair. */
    @Test
    fun barbarianBattleAndBack() {
        val r = BattleEndToEndTest().runWarFromStrategicMap() ?: return
        assertEquals(listOf(1, STOP, 9, 10, STOP, 9, STOP, 1), r.events.merged())
    }

    /** `0866` the panel, `4A16` the map to move on, `398F`; `62CF`, `6473`. */
    @Test
    fun banquetAndBack() {
        val r = banquetRun() ?: return
        assertEquals(listOf(1, STOP, 1, STOP, 8, STOP, 1), r.events.merged())
    }

    /** `ov4:BE2D`, `BF4F`; `D0B8`, `D162`; the parade `BFCB`, `C21C`. */
    @Test
    fun circusAndBack() {
        val r = RaceEndToEndTest().wonRace() ?: return
        assertEquals(listOf(1, STOP, 2, STOP, 3, STOP, 2, STOP, 1), r.events.merged())
    }

    /** `ov3:B1A6`, `B1C5`, `B208`, `B291`, `B2F0`; in the bout the crowd's mood (`BBBF`); `BB30`, `B327`. */
    @Test
    fun arenaAndBack() {
        val events = (ArenaEndToEndTest().wonShow() ?: return).events.merged()
        val start = listOf(1, STOP, 4, 7, 5, 4, 5)
        assertEquals(start, events.take(start.size))
        val rest = events.drop(start.size)
        val crowd = rest.takeWhile { it != STOP }
        assertTrue(crowd.isNotEmpty() && crowd.all { it in 5..7 }, "the crowd: $crowd")
        assertEquals(listOf(STOP, 1), rest.drop(crowd.size))
    }

    /** `ov5:BD90`; `C0FA`; the oars at speed 2 and 3 (`C4C7`); boarding `B38B`; the end `B41F`, `C350`. */
    @Test
    fun seaAndBack() {
        val r = NavalEndToEndTest().wonDuel() ?: return
        assertEquals(listOf(1, STOP, 13, 14, 15, 16, 13, STOP, 1), r.events.merged())
    }

    /** `ov4:BFB1` with no stop before it, none at the parade's end (`C216`), one when the game ends (`017f:0EEF`). */
    @Test
    fun victoryPlaysTheTitleSong() {
        var atParadeEnd: List<Int>? = null
        val r = victoryRun { atParadeEnd = it } ?: return
        assertEquals(listOf(1, 0), atParadeEnd)
        assertEquals(listOf(1, 0, STOP), r.events)
    }

    /** `0828` stops for the control menu; the load itself does nothing; `494A` starts the map's song. */
    @Test
    fun loadingAGameRestartsOnlyThroughTheMap() {
        val dir = TestData.dataDirOrSkip() ?: return
        val r = mapLoop(saves = shippedSaves(dir)) ?: return
        val m = r.m
        m.esc()
        m.char('l')
        assertEquals(listOf(1, STOP), r.events, "the menus are silent")
        assertEquals(0, GameState(m.ds).turn)
        m.char('1')
        m.untilMap()
        assertEquals(37, GameState(m.ds).turn, "0.CSV")
        assertEquals(listOf(1, STOP, 1), r.events)
        for (at in listOf(GameMachine.CURRENT_SONG_DS, GameMachine.SOUND_ON_DS)) {
            assertNull(SaveChunks.table(m.ds).find { (from, n) -> at in from until from + n }, "no save holds %04X".format(at))
        }
    }

    /** Every scene once more, and the two tables that pick a song: Rome's oars and the crowd's mood. */
    @Test
    fun everySongIsReached() {
        val scenes = listOf<() -> MapRun?>(
            ::titleToMapRun, ::battleRun, { BattleEndToEndTest().runWarFromStrategicMap() }, ::banquetRun,
            { RaceEndToEndTest().wonRace() }, { ArenaEndToEndTest().wonShow() }, { NavalEndToEndTest().wonDuel() }, { victoryRun() },
        ).map { it() ?: return }
        val ds = scenes[0].m.ds
        val oars = (1..4).map { ds.u8(NAVAL_SONGS + it) }
        val moods = (0..2).map { ds.u8(ARENA_SONGS + it) }
        assertEquals(listOf(13, 14, 15, 16), oars)
        assertEquals(listOf(7, 5, 6), moods)
        val heard = scenes.flatMap { it.songs } + oars + moods
        assertEquals(SONGS.map { it.id }.toSet(), heard.toSet())
        assertEquals((0..16).toSet(), heard.toSet())
    }
}
