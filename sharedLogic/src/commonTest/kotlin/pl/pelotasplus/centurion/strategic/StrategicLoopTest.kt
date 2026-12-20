package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** MAIN `017f:07EF..09A7` on [SyntheticMap]. */
class StrategicLoopTest {
    private class Run(val m: GameMachine, val hooks: RecordingHooks, val music: MutableList<String>) {
        var outcome: MapOutcome? = null
        fun ticks(n: Int = 4) = repeat(n) { m.tick() }

        fun click(x: Int, y: Int, button: Int = 1) {
            m.post(GameAction.PointerMove(x, y))
            m.post(GameAction.PointerButton(button, true))
            m.post(GameAction.PointerButton(button, false))
            ticks()
        }

        fun key(c: Char) {
            m.post(GameAction.Char(c.code))
            ticks()
        }
    }

    private fun run(setup: (GameMachine) -> Unit = {}): Run {
        val music = mutableListOf<String>()
        val sink = object : MusicSink {
            override fun play(song: Int) { music += "play($song)" }
            override fun stop() { music += "stop" }
        }
        val m = SyntheticMap.machine(sink).also(setup)
        val r = Run(m, RecordingHooks(), music)
        m.start { r.outcome = strategicLoop(m, r.hooks) }
        r.ticks(1)
        return r
    }

    @Test
    fun leftOnItaliaStopsMusicThenItalia() {
        val r = run()
        r.click(50, 100)
        assertEquals(listOf("italia"), r.hooks.calls)
        assertEquals(listOf("stop"), r.music)
        assertEquals(0, r.m.ds.u8(0xC080))
        assertNull(r.outcome)
    }

    @Test
    fun leftOnOwnedProvinceOpensIt() {
        val r = run()
        r.click(120, 100)
        assertEquals(listOf("province(4)"), r.hooks.calls)
        assertEquals(listOf("stop"), r.music)
        assertEquals(4, r.m.ds.u8(0xC080))
    }

    @Test
    fun rightOnOwnedProvinceShowsLocalLegions() {
        val r = run()
        r.click(120, 100, button = 2)
        assertEquals(listOf("localLegions(4)"), r.hooks.calls)
        assertEquals(emptyList(), r.music)
        assertEquals(4, r.m.ds.u8(0xC080))
    }

    @Test
    fun endTurnRectIsInclusive() {
        // DS:3C42 = (227,2,275,18), map-new.bin; 8238 is inclusive.
        val r = run()
        r.click(227, 2)
        r.click(275, 18, button = 2)
        assertEquals(listOf("endTurn", "endTurn"), r.hooks.calls)
    }

    @Test
    fun justRightOfEndTurnIsNotEndTurn() {
        // (276,18) is between 3C42 (..275) and 3C4A (277..): 6C67 -> sea 31, no fleet -> name box.
        val r = run()
        val before = r.m.display.screen.pixels.copyOf()
        r.click(276, 18)
        assertEquals(emptyList(), r.hooks.calls)
        assertBoxShown(r, before)
    }

    @Test
    fun unownedProvinceShowsNameBox() {
        val r = run()
        val before = r.m.display.screen.pixels.copyOf()
        r.click(160, 100)
        assertEquals(emptyList(), r.hooks.calls)
        assertEquals(0, r.m.ds.u8(0xC080))
        assertBoxShown(r, before)
    }

    @Test
    fun borderClickDoesNothing() {
        // 6C67 -> 0xFF: 0889 jumps straight to 096E; no hook, no redraw (494A restarts song 1).
        val r = run()
        val before = r.m.display.screen.pixels.copyOf()
        r.click(180, 100)
        r.click(180, 100, button = 2)
        assertEquals(emptyList(), r.hooks.calls)
        assertEquals(emptyList(), r.music)
        assertContentEquals(before, r.m.display.screen.pixels)
        assertNull(r.outcome)
    }

    @Test
    fun keysRoute() {
        val r = run()
        for (c in "eflpx") r.key(c)
        assertEquals(listOf("endTurn", "fleetList", "legionList", "provinceList"), r.hooks.calls)
        assertNull(r.outcome)
    }

    @Test
    fun mRedrawsTheMap() {
        val r = run()
        r.key('m')
        assertEquals(listOf("play(1)"), r.music)
    }

    @Test
    fun middleOnlyPressDoesNothing() {
        val r = run()
        r.click(120, 100, button = 3)
        assertEquals(emptyList(), r.hooks.calls)
        assertEquals(emptyList(), r.music)
        assertNull(r.outcome)
    }

    @Test
    fun qThenYesQuits() {
        val r = run()
        r.key('q')
        assertNull(r.outcome)
        r.key('y')
        assertEquals(MapOutcome.Quit, r.outcome)
    }

    @Test
    fun qThenNoKeepsPlaying() {
        val r = run()
        r.key('q')
        r.key('n')
        assertNull(r.outcome)
        r.key('e')
        assertEquals(listOf("endTurn"), r.hooks.calls)
    }

    @Test
    fun keysAboveQAreIgnored() {
        // 092C: ja 096E, so 'R'..'Z' (and 'r'..'z' after toupper) do nothing.
        val r = run()
        for (c in "rz") r.key(c)
        assertEquals(emptyList(), r.hooks.calls)
        assertEquals(emptyList(), r.music)
    }

    @Test
    fun noProvinceLeftShowsTheLossBoxThenFallen() {
        val r = run { m -> for (p in 0 until 27) m.ds.w8(0x526C + 32 * p + 0x19, 0) }
        r.click(180, 100)
        assertNull(r.outcome)
        assertEquals(lossBox(180, 100), r.m.display.screen.pixels.toList())
        r.click(180, 100)
        assertEquals(MapOutcome.Fallen, r.outcome)
    }

    @Test
    fun rank8RunsVictory() {
        val r = run { m -> m.ds.w8(0x5971, 8) }
        r.click(180, 100)
        assertEquals(listOf("victory"), r.hooks.calls)
        assertEquals(MapOutcome.Victory, r.outcome)
    }

    @Test
    fun quitWithNoProvinceLeftIsFallen() {
        // 096E..09A7 run after every event, Quit included.
        val r = run { m -> for (p in 0 until 27) m.ds.w8(0x526C + 32 * p + 0x19, 0) }
        r.key('q')
        r.key('y')
        assertNull(r.outcome)
        r.click(180, 100)
        assertEquals(MapOutcome.Fallen, r.outcome)
    }

    @Test
    fun quitWithNoProvinceLeftAndRank8IsVictory() {
        val r = run { m ->
            for (p in 0 until 27) m.ds.w8(0x526C + 32 * p + 0x19, 0)
            m.ds.w8(0x5971, 8)
        }
        r.key('q')
        r.key('y')
        r.click(180, 100)
        assertEquals(listOf("victory"), r.hooks.calls)
        assertEquals(MapOutcome.Victory, r.outcome)
    }

    /** Plan 4 / 3e hook defaults: no battle won, no duel won, no parley entered; [RecordingHooks] records all three. */
    @Test
    fun recordingHooksDefaults() {
        val m = SyntheticMap.machine()
        val rec = RecordingHooks()
        val got = mutableListOf<Any>()
        m.start {
            with(NoHooks) { got += landBattle(m, 9, 0, 0); got += seaDuel(m, 0, 3); got += parley(m, 20, 0) }
            with(rec) { landBattle(m, 9, 0, 0xFF); seaDuel(m, 0, 3); parley(m, 20, 1) }
        }
        m.tick()
        assertEquals(listOf<Any>(false, 0, 0), got)
        assertEquals(listOf("landBattle(9,0,255)", "seaDuel(0,3)", "parley(20,1)"), rec.calls)
    }

    @Test
    fun seaRightWithFleetShowsLocalLegions() {
        val r = run { m -> SyntheticMap.fleet(m.ds, 1, SyntheticMap.SEA) }
        r.click(200, 100, button = 2)
        assertEquals(listOf("localLegions(30)"), r.hooks.calls)
    }

    @Test
    fun seaLeftWithRomanFleetOpensIt() {
        val r = run { m -> SyntheticMap.fleet(m.ds, 1, SyntheticMap.SEA) }
        r.click(200, 100)
        assertEquals(listOf("fleet(30,1)"), r.hooks.calls)
        assertEquals(emptyList(), r.music)
    }

    @Test
    fun seaLeftTakesTheLastFleetThere() {
        // 089D..08B5 keeps the last active match: slot 4 (>= 3) -> name box, although slot 1 is there too.
        val r = run { m ->
            SyntheticMap.fleet(m.ds, 1, SyntheticMap.SEA)
            SyntheticMap.fleet(m.ds, 4, SyntheticMap.SEA)
        }
        val before = r.m.display.screen.pixels.copyOf()
        r.click(200, 100)
        assertEquals(emptyList(), r.hooks.calls)
        assertBoxShown(r, before)
    }

    @Test
    fun seaWithoutFleetShowsNameBoxForEitherButton() {
        val r = run()
        val before = r.m.display.screen.pixels.copyOf()
        r.click(200, 100, button = 2)
        assertEquals(emptyList(), r.hooks.calls)
        assertBoxShown(r, before)
        r.click(200, 100)
        assertBoxShown(r, before)
    }

    private fun assertBoxShown(r: Run, before: ByteArray) {
        assertFalse(before.contentEquals(r.m.display.screen.pixels), "a box is up")
        r.click(0, 0)
        assertContentEquals(before, r.m.display.screen.pixels)
        assertEquals(emptyList(), r.hooks.calls)
    }

    /** The screen of `59D4(DS:017F)` on a twin machine with the pointer at ([x], [y]). */
    private fun lossBox(x: Int, y: Int): List<Byte> {
        val m = SyntheticMap.machine()
        m.start { messageBox(m, SyntheticMap.FALLEN) }
        m.post(GameAction.PointerMove(x, y))
        repeat(2) { m.tick() }
        return m.display.screen.pixels.toList()
    }
}
