package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.strategic.RecordingHooks
import pl.pelotasplus.centurion.strategic.StrategicHooks
import pl.pelotasplus.centurion.strategic.SyntheticMap
import pl.pelotasplus.centurion.timing.GameScheduler
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StrategicEntryTest {
    @Test
    fun stubClearsWithDs9AFAAfterHandoff() {
        val ds = SyntheticBoot.ds().also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
        val m = GameMachine(ds, SyntheticBoot.assets())
        val handoffs = mutableListOf<Pair<Long, Int>>()
        var colourAtHandoff = -1
        m.start { play(m, onHandoff = { handoffs += it.timer.now to it.display.screen.get(129, 91); colourAtHandoff = it.ds.u16(0x9AFA) }) }
        m.post(GameAction.Confirm)
        m.tick()
        val t0 = m.timer.now
        m.post(GameAction.Char('x'.code))
        while (m.context != InputContext.StrategicMap) m.tick()
        // Key at t0+1: box over ROMULUS at t0+1, handoff 0x2D0 later.
        assertEquals(listOf(t0 + 1 + 0x2D0 to 15), handoffs)
        assertEquals(t0 + 1 + 0x2D0, m.timer.now)
        // MAIN 017f:07D0 mov [9AFA], di (DI = 0 from 07A6), then fill: colour 0, not the 0x1A left by B18A.
        assertEquals(0x1A, colourAtHandoff)
        assertEquals(0, ds.u16(0x9AFA))
        val screen = m.display.screen
        assertTrue((0 until 200).all { y -> (0 until 320).all { x -> screen.get(x, y) == 0 } })
        repeat(100) { m.tick() }
        assertEquals(InputContext.StrategicMap, m.context)
        assertEquals(1, handoffs.size)
        assertNotEquals(0, m.ticks)
    }

    /** MAIN 07D0..07E9 then the loop; Quit leaves through `GameMachine.gameOver` (the stub never returns). */
    @Test
    fun mapEntryReturnsGameOverOnQuit() {
        val music = mutableListOf<String>()
        val sink = object : MusicSink {
            override fun play(song: Int) { music += "play($song)" }
            override fun stop() { music += "stop" }
        }
        val m = SyntheticMap.machine(sink)
        val hooks = RecordingHooks()
        var outcome: BootOutcome? = null
        var colourAtHandoff = -1
        m.start { outcome = play(m, StrategicMapEntry(hooks), onHandoff = { colourAtHandoff = it.ds.u16(0x9AFA); music.clear() }) }
        m.post(GameAction.Confirm)
        m.tick()
        m.post(GameAction.Char('x'.code))
        while (m.context != InputContext.StrategicMap) m.tick()
        assertEquals(0x1A, colourAtHandoff)
        assertEquals(InputContext.StrategicMap, m.context)
        assertEquals(listOf("play(1)"), music)
        assertTrue(m.cursor.visible)
        assertNull(m.gameOver)
        repeat(10) { m.tick() }
        assertNull(outcome)
        m.post(GameAction.Char('q'.code))
        repeat(4) { m.tick() }
        m.post(GameAction.Char('y'.code))
        repeat(4) { m.tick() }
        assertEquals(MapOutcome.Quit, m.gameOver)
        assertEquals(BootOutcome.GameOver(MapOutcome.Quit), outcome)
        assertEquals(emptyList(), hooks.calls)
    }

    private class Events : MusicSink {
        val list = mutableListOf<String>()
        override fun play(song: Int) { list += "play($song)" }
        override fun stop() { list += "stop" }
    }

    /**
     * MAIN `09AE` -> `0EE7` -> `5D20`: whatever ended the loop, the song stops once, last. The victory leaves song 0
     * on (`ov4:C216`), Quit and the loss box the map's song 1. A restarted game then starts its own music.
     */
    @Test
    fun songStopsOnceHoweverTheGameEnds() {
        for (end in MapOutcome.entries) {
            val music = Events()
            val m = SyntheticMap.machine(music)
            m.ds.w8(GameMachine.CURRENT_SONG_DS, 0xFF)
            when (end) {
                MapOutcome.Quit -> {}
                MapOutcome.Fallen -> for (p in 0 until 27) m.ds.w8(GameState.PROVINCES + 32 * p + 0x19, 0)
                MapOutcome.Victory -> m.ds.w8(0x5971, 8)
            }
            val recording = RecordingHooks()
            val hooks = object : StrategicHooks by recording {
                override suspend fun GameScheduler.victory(m: GameMachine) = m.playSong(0)
            }
            m.start { with(StrategicMapEntry(hooks)) { run(m) } }
            assertEquals(listOf("play(1)"), music.list, "$end")
            for (c in "qyx") {
                if (m.gameOver == null) m.post(GameAction.Char(c.code))
                repeat(4) { m.tick() }
            }
            assertEquals(end, m.gameOver)
            assertEquals(if (end == MapOutcome.Victory) listOf("play(1)", "play(0)", "stop") else listOf("play(1)", "stop"), music.list)
            assertEquals(0xFF, m.ds.u8(GameMachine.CURRENT_SONG_DS), "$end")

            music.list.clear()
            val again = SyntheticMap.machine(music)
            again.ds.w8(GameMachine.CURRENT_SONG_DS, 0xFF)
            again.start { play(again, StrategicMapEntry(RecordingHooks())) }
            again.post(GameAction.Confirm)
            again.tick()
            again.post(GameAction.Char('x'.code))
            while (again.context != InputContext.StrategicMap) again.tick()
            assertEquals(listOf("stop", "play(0)", "stop", "play(1)"), music.list, "restart after $end")
        }
    }
}
