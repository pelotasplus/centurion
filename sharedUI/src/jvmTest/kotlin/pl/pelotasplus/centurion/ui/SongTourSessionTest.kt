package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.debug.DebugMenu
import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.debug.Inspector
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.render.toArgb
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The whole game in a [GameSession], as the app runs it, with and without music files. */
class SongTourSessionTest {

    private class Point(
        val name: String, val ticks: Long, val rng: Pair<Int, Int>, val ds: ByteArray, val screen: IntArray, val debug: DebugPoint?,
    )

    /**
     * Boot, the bare map, Italia, a chariot race to the player's wreck, and a show into its bout; a [Point] after each
     * step, then [stop], which gets the time of the last frame.
     */
    private fun tour(ready: LoadResult.Ready, music: MusicPlayer, stop: (GameSession, Long) -> Unit = { _, _ -> }): List<Point> {
        val s = mapSession(ready, music)
        val m = s.machine
        val points = mutableListOf<Point>()
        var now = 0L
        fun ticks(n: Int) = repeat(n) { now += 14; s.onFrame(now) }
        fun type(vararg keys: Char) = keys.forEach { s.post(GameAction.Char(it.code)); ticks(3) }
        fun tap(x: Int, y: Int) {
            s.hostPointer(GameAction.PointerMove(x, y))
            for (down in listOf(true, false)) { s.hostPointer(GameAction.PointerButton(1, down)); ticks(3) }
        }
        fun until(what: String, limit: Int, done: () -> Boolean) {
            var n = 0
            while (!done()) { assertTrue(n++ < limit, "$what: not after $limit frames, in ${m.context}"); ticks(1) }
        }
        fun ctrlS() = repeat(2) {
            val key = GameAction.Key(0x1F, 0x13, pressed = true, biosFlags = HostKeys.FLAG_CTRL)
            s.hostKey(key)
            s.hostKey(key.copy(pressed = false))
            ticks(20)
            assertEquals(it == 1, m.soundOn)
        }
        fun point(name: String) {
            val screen = m.display.screen.toArgb(m.display.dac.toPalette())
            points += Point(name, m.ticks, m.rng.state(), m.ds.bytes.copyOf(), screen, m.debugPoint)
            stop(s, now)
        }

        s.onFrame(now)
        point("start")
        s.post(GameAction.Confirm)
        ticks(300)
        assertEquals(InputContext.Attract, m.context)
        point("title")
        until("the map", 2000) {
            if (m.context != InputContext.StrategicMap && m.inputIdle) s.post(GameAction.Confirm)
            m.debugPoint == DebugPoint.Map
        }
        point("map")
        ticks(5)
        point("later on the map") // a key too many still shows in DS here
        s.toItalia(::ticks)
        point("Italia")

        type('h', 'r', 'l', 'x', 'r', 'y')
        ticks(100)
        point("gallery")
        type(' ')
        until("the track", 60) { s.relativePointer }
        s.post(GameAction.Direction(8, true))
        ticks(100)
        ctrlS()
        point("race")
        // A pause lets go of the whip, so the player does it in every tour.
        for (down in listOf(false, true)) s.post(GameAction.Direction(8, down))
        until("the wreck", 7 * 600) { !s.relativePointer }
        s.post(GameAction.Direction(8, false))
        s.setPaused(GameSession.Pause.UserPaused, true)
        ticks(50)
        s.setPaused(GameSession.Pause.UserPaused, false)
        ticks(10)
        s.post(GameAction.Cancel) // the medics
        ticks(20)
        type('x')
        assertEquals(InputContext.StrategicMap, m.context)
        point("after the race")

        type('h', 'g')
        assertEquals(InputContext.Arena, m.context)
        ticks(50)
        type('x', 'x')
        tap(106 / 2, 47) // the first card
        type('1', 'x')
        tap(106 + 52, 147) // the fifth
        type('1', 'x')
        assertTrue(m.live, "the bout")
        ticks(300)
        point("bout")
        ticks(100)
        point("later in the bout")
        return points
    }

    @Test
    fun musicFilesDoNotChangeTheGame() {
        val ready = readyOrSkip() ?: return
        val output = RecordingOutput()
        val silent = tour(ready, MusicPlayer.silent())
        assertEquals(emptyList(), output.take())
        val playing = tour(ready, output.player())

        // Both have been where the music and the random numbers are.
        val songs = output.take()
        assertEquals(listOf(0, 1, 2, 3, 4, 7, 5, 4, 5).map { "start $it" }, songs.filter { it.startsWith("start") }.take(9))
        assertTrue(songs.containsAll(listOf("gain 0.0", "gain 1.0", "paused true", "paused false")), "$songs")
        assertEquals(silent.size, silent.map { it.ticks }.toSet().size)
        assertTrue(silent.map { it.rng }.toSet().size > 4, "${silent.map { it.rng }}")

        assertSameGame(silent, playing)
    }

    @Test
    fun openingTheDebugMenuDoesNotChangeTheGame() {
        val ready = readyOrSkip() ?: return
        val plain = tour(ready, MusicPlayer.silent())
        val opened = tour(ready, MusicPlayer.silent()) { s, now ->
            val ticks = s.machine.ticks
            s.setPaused(GameSession.Pause.DebugOpen, true)
            for (later in listOf(0, 500, 1000)) s.onFrame(now + later)
            DebugMenu(s.machine).run {
                val point = s.machine.debugPoint
                assertEquals(point != null, helpers().isNotEmpty())
                if (point != null) for (h in helpers()) { h.value(s.machine.ds, point, 0); h.why(s.machine.ds, point, 0) }
                Inspector(this).run { places().forEach { row(it.at) }; seed }
                assertEquals(emptyList(), log)
                undo()
                closed()
            }
            s.setPaused(GameSession.Pause.DebugOpen, false)
            s.onFrame(now) // the first frame after a pause only sets the time
            assertEquals(ticks, s.machine.ticks)
        }
        assertSameGame(plain, opened)
        val debug = plain.filter { it.debug != null }.associate { it.name to it.debug }
        val expected = mapOf(
            "map" to DebugPoint.Map, "later on the map" to DebugPoint.Map,
            "race" to DebugPoint.Race, "bout" to DebugPoint.Bout, "later in the bout" to DebugPoint.Bout,
        )
        assertEquals(expected, debug)
    }

    private fun assertSameGame(expected: List<Point>, actual: List<Point>) {
        assertEquals(expected.map { it.name }, actual.map { it.name })
        for ((a, b) in expected zip actual) {
            assertEquals(a.ticks, b.ticks, "ticks, ${a.name}")
            assertEquals(a.rng, b.rng, "random numbers, ${a.name}")
            assertContentEquals(a.ds, b.ds, "DS, ${a.name}")
            assertContentEquals(a.screen, b.screen, "screen, ${a.name}")
            assertEquals(a.debug, b.debug, "debug point, ${a.name}")
        }
    }
}
