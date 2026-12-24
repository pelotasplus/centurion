package pl.pelotasplus.centurion.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.SaveReadResult
import pl.pelotasplus.centurion.strategic.StrategicHooks
import pl.pelotasplus.centurion.strategic.strategicLoop
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The debug panel in the [Shell], over the map. */
class DebugPanelTest {
    private val ShellWiringTest.Host.m get() = s.machine
    private val ShellWiringTest.Host.money get() = GameState(m.ds).treasury

    /** The last key the map took. */
    private val ShellWiringTest.Host.mapKey get() = m.ds.u8(0xC07F)

    private fun host(session: GameSession, w: Int = 640, h: Int = 360, touch: Boolean = true, test: ShellWiringTest.Host.() -> Unit) {
        val settings = MemorySettingsStore(Settings(volume = 100, touchControls = touch))
        val host = ShellWiringTest.Host(w, h, 1f, MusicPlayer.silent(), null, settings, window = false, about = null, session = session)
        try {
            host.frames()
            host.test()
        } finally {
            host.scene.close()
        }
    }

    /** The map's own loop, with [money], but nothing to draw it with. */
    private fun mapHost(money: Int = 120, w: Int = 640, h: Int = 360, touch: Boolean = true, test: ShellWiringTest.Host.() -> Unit) {
        val session = GameSession(
            LoadResult.Ready(emptyMap()), BootOptions(biosTicks = 4),
            machineFactory = { _, _ -> GameMachine(TestSessions.keypadDs(), TestSessions.assets) },
            script = { m ->
                m.context = InputContext.StrategicMap
                GameState(m.ds).treasury = money
                strategicLoop(m, object : StrategicHooks {})
                BootOutcome.Exit(0)
            },
        )
        host(session, w, h, touch) {
            assertEquals(DebugPoint.Map, m.debugPoint)
            test()
        }
    }

    /** The real map; null without the game data. */
    private fun realMap(saves: MemorySaveStorage = MemorySaveStorage(), w: Int = 640, h: Int = 360, test: ShellWiringTest.Host.() -> Unit) {
        val ready = readyOrSkip() ?: return
        host(mapSession(ready, saves = saves), w, h, touch = h < 500) {
            var n = 0
            while (m.debugPoint != DebugPoint.Map) {
                assertTrue(n++ < 100, "no map")
                if (m.context != InputContext.StrategicMap) s.post(GameAction.Confirm)
                frames(20)
            }
            test()
        }
    }

    private fun ShellWiringTest.Host.button(start: String): SemanticsNode =
        nodes().single { SemanticsProperties.Role in it.config && text(it).startsWith(start) }

    private fun ShellWiringTest.Host.enabled(start: String) = SemanticsProperties.Disabled !in button(start).config

    /** Drags the panel with a finger until all of the button is in view. */
    private fun ShellWiringTest.Host.scrollTo(start: String) {
        for (step in listOf(-60f, 60f)) repeat(20) {
            val node = button(start)
            if (node.boundsInRoot.height >= node.size.height - 0.5f) return
            val at = Offset(w - 100f, h / 2f)
            press(5, at)
            for (i in 1..4) move(5, at + Offset(0f, step * i / 4))
            lift(5)
        }
        error("$start is out of reach")
    }

    private fun ShellWiringTest.Host.tapHelper(start: String) = tap(text(button(start)))

    @Test
    fun aFingerCanPressEveryHelper() = mapHost {
        tap("Debug")
        // A long log, so that the panel is higher than the window.
        repeat(25) { scrollTo("Money"); tapHelper("Money") }
        assertEquals(2620, money)
        assertEquals(20, texts().count { "→" in it }, "the last lines of the log")
        val shell = setOf("Help", "Debug", "Settings", RIGHT_CLICK, MENU)
        val own = buttons().keys - shell
        assertEquals(2, own.size, "$own")
        for (label in own) {
            scrollTo(label)
            assertTrue(button(label).size.height >= 48, label)
        }
        scrollTo("Undo")
        tapHelper("Undo")
        assertEquals(2520, money)
    }

    @Test
    fun aGreyHelperSaysWhy() = mapHost(money = 9999) {
        tap("Debug")
        assertFalse(enabled("Money"))
        assertTrue("9999 is the most." in texts(), "${texts()}")
        tapHelper("Money")
        assertFalse(m.debugModified)
        assertFalse(enabled("Undo"))
    }

    @Test
    fun aNewValueShowsAtOnce() = mapHost {
        tap("Debug")
        assertEquals("Money +100 (now 120)", text(button("Money")))
        assertFalse(GAME_CHANGED in texts())
        for (now in listOf(220, 320)) {
            tapHelper("Money")
            assertEquals("Money +100 (now $now)", text(button("Money")))
        }
        assertEquals(listOf("Money +100: 220 → 320", "Money +100: 120 → 220"), texts().filter { "→" in it })
        assertTrue(GAME_CHANGED in texts())
        tapHelper("Undo")
        assertEquals("Money +100 (now 220)", text(button("Money")))
        assertFalse(enabled("Undo"))
        assertTrue("Undo Money +100: 320 → 220" in texts())
    }

    @Test
    fun keysWorkThePanelNotTheGame() = mapHost(touch = false) {
        key(Key.F12)
        tabTo { button("Money") }
        key(Key.Enter)
        assertEquals(220, money)
        key(Key.Enter)
        assertEquals(320, money, "the focus stays")
        tabTo { button("Undo") }
        for (key in listOf(Key.DirectionUp, Key.DirectionDown, Key.Escape, Key.E, Key.Q)) key(key)
        assertEquals(0, mapKey)
        assertTrue(m.inputIdle)
        assertEquals(DebugPoint.Map, m.debugPoint)
    }

    /** A button that greys under the focus would take the keys with it. */
    @Test
    fun theKeysWorkOnAfterAButtonGreys() {
        for (last in listOf("Money", "Undo")) mapHost(money = 9850, touch = false) {
            key(Key.F12)
            tabTo { button("Money") }
            key(Key.Enter)
            tabTo { button(last) }
            key(Key.Enter)
            assertFalse(enabled(last), last)
            key(Key.F1)
            assertTrue(state.helpOpen, last)
            tabTo { button(if (last == "Money") "Undo" else "Money") }
        }
    }

    /** Down since the panel, its repeats would count on the map. */
    @Test
    fun aKeyHeldInThePanelIsSilentUntilLetGo() = mapHost(touch = false) {
        fun x(down: Boolean) = keyEvent(Key.X, down, 'x'.code)
        key(Key.F12)
        x(true)
        key(Key.F12)
        assertFalse(s.paused)
        repeat(3) { x(true) }
        assertEquals(0, mapKey)
        x(false)
        x(true)
        assertEquals('x'.code, mapKey, "pressed anew")
    }

    @Test
    fun closingDrawsTheMapAgain() {
        val ways = mapOf<String, ShellWiringTest.Host.() -> Unit>(
            "F12" to { key(Key.F12) },
            "the button" to { tap("Debug") },
            "Settings" to { state.debugFromSettings(); frames() },
        )
        for ((way, close) in ways) realMap {
            tap("Debug")
            close()
            assertFalse(s.paused, way)
            assertEquals(0, mapKey, "$way: nothing changed")
            tap("Debug")
            tapHelper("Money")
            assertEquals(300, money)
            assertEquals(0, mapKey)
            close()
            assertEquals('M'.code, mapKey, way)
            frames(20)
            assertEquals(DebugPoint.Map, m.debugPoint, way)
            assertTrue(m.inputIdle, way)
        }
    }

    @Test
    fun savedAndLoadedGamesStayMarked() {
        val saves = MemorySaveStorage()
        realMap(saves) {
            fun type(keys: String) = keys.forEach { s.post(GameAction.Char(it.code)); frames(6) }
            fun menu(keys: String) { s.post(GameAction.Cancel); frames(6); type(keys) }
            tap("Debug")
            tapHelper("Money")
            tap("Debug")
            frames(10)
            menu("s5Rich")
            s.post(GameAction.Confirm)
            frames(20)
            assertEquals(SaveChunks.SIZE, assertIs<SaveReadResult.Ok>(saves.read(4)).bytes.size)
            assertTrue(saves.readMeta(4)!!.debugModified)

            menu("n")
            frames(20)
            tap("Debug")
            assertFalse(m.debugModified || GAME_CHANGED in texts(), "New Game")
            assertFalse(enabled("Undo"))
            tap("Debug")
            menu("l5")
            frames(20)
            assertEquals(300, money)
            tap("Debug")
            assertTrue(m.debugModified && GAME_CHANGED in texts(), "loaded")
            assertFalse(enabled("Undo"))
        }
    }

    /** For the eye: `task6b-debug-<size>.png`. */
    @Test
    fun debugPictures() {
        val dir = System.getenv("CENTURION_EVIDENCE_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        for ((w, h) in listOf(960 to 720, 640 to 360)) realMap(w = w, h = h) {
            tap("Debug")
            repeat(3) { tapHelper("Money") }
            tapHelper("Undo")
            frames(40)
            File(dir, "task6b-debug-${w}x$h.png").writeBytes(picture())
        }
    }
}
