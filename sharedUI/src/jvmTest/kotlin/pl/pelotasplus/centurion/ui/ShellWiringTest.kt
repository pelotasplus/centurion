package pl.pelotasplus.centurion.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.InputContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** [Shell] itself, so what it hands to [ShellChrome]: its buttons over an idle game without data. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class ShellWiringTest {
    private class Host(w: Int, h: Int) {
        var live = false
        val s = TestSessions.session(TestSessions::keypadDs).also {
            it.machine.context = InputContext.ChariotRace
            it.liveProvider = { live }
        }
        private val noData = object : DataSource {
            override fun list() = emptyList<String>()
            override fun read(name: String): ByteArray? = null
        }
        val state = ShellState(noData, "test-data", touchControls = true) { LoadResult.Ready(emptyMap()) }
        val scene = ImageComposeScene(w, h, Density(1f)) {
            MaterialTheme { Shell(state, s, PointerIcon.Default, onRestart = {}, onClose = null) }
        }
        private var now = 0L
        val held get() = s.machine.ds.u8(0xA2)

        /** The shell's own frame loop runs the game. */
        fun frames(n: Int = 4) = repeat(n) { now += 14; scene.render(now * 1_000_000) }

        private fun nodes(): List<SemanticsNode> {
            fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
            return scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
        }

        private fun text(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }

        fun buttons(): Map<String, Offset> =
            nodes().filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }.associate { text(it) to it.boundsInRoot.center }

        /** What the panels say: the texts that are no button. */
        fun texts(): List<String> =
            nodes().filter { it.config.getOrNull(SemanticsProperties.Role) != Role.Button }.map(::text).filter { it.isNotEmpty() }

        /** The text field has the focus; null without a field. */
        fun fieldFocused(): Boolean? =
            nodes().firstOrNull { SemanticsProperties.EditableText in it.config }?.config?.getOrNull(SemanticsProperties.Focused)

        fun touchButtons() = buttons().keys - setOf("Help", "Debug", "Settings")

        private val fingers = LinkedHashMap<Long, Offset>()

        fun press(id: Long, label: String) = press(id, buttons().getValue(label))

        fun press(id: Long, at: Offset) {
            fingers[id] = at
            send(PointerEventType.Press, lifted = null)
        }

        fun tap(label: String) { press(9, label); lift(9) }

        /** [eachFrame]: after every frame that follows. */
        fun lift(id: Long, eachFrame: () -> Unit = {}) {
            send(PointerEventType.Release, lifted = id, eachFrame)
            fingers -= id
        }

        private fun send(type: PointerEventType, lifted: Long?, eachFrame: () -> Unit = {}) {
            scene.sendPointerEvent(
                type, fingers.map { (i, p) -> ComposeScenePointer(PointerId(i), p, i != lifted, PointerType.Touch) }, timeMillis = now,
            )
            repeat(4) { frames(1); eachFrame() }
        }
    }

    private fun host(w: Int, h: Int, test: Host.() -> Unit) {
        val host = Host(w, h)
        try {
            host.frames()
            assertFalse(host.s.paused, "the scene has the focus")
            host.test()
        } finally {
            host.scene.close()
        }
    }

    private val sizes = listOf(360 to 640, 640 to 360)
    private val all = overlayActions(InputContext.ChariotRace, touch = true, actionStarted = true).toSet()

    @Test
    fun buttonsReachTheGame() {
        for ((w, h) in sizes) host(w, h) {
            live = true
            frames()
            press(1, TURN_LEFT)
            assertEquals(2, held, "${w}x$h: down")
            frames(10)
            assertEquals(2, held, "${w}x$h: held")
            lift(1)
            assertEquals(0, held, "${w}x$h: up")
            s.machine.keyboard.flush()
            press(1, CANCEL)
            lift(1)
            assertEquals(0x1B, s.machine.keyboard.read(), "${w}x$h: Cancel")
        }
    }

    @Test
    fun helpPausesAndLetsGo() {
        for ((w, h) in sizes) host(w, h) {
            live = true
            frames()
            press(1, WHIP)
            assertEquals(8, held)
            press(2, "Help")
            lift(2)
            assertTrue(state.helpOpen)
            assertEquals(setOf(GameSession.Pause.HelpOpen), s.pauses)
            val ticks = s.machine.ticks
            frames(10)
            assertEquals(ticks, s.machine.ticks, "paused")
            press(2, "Help")
            lift(2)
            assertFalse(s.paused)
            frames()
            assertEquals(0, held, "${w}x$h: let go with the finger still down")
            lift(1)
            assertEquals(0, held)
            press(1, WHIP)
            assertEquals(8, held, "${w}x$h: pressed anew")
        }
    }

    @Test
    fun raceButtonsShowFromTheTrackOn() {
        for ((w, h) in sizes) host(w, h) {
            assertEquals(setOf(CANCEL), touchButtons(), "preparation")
            live = true
            frames()
            assertEquals(all, touchButtons(), "track")
            val places = buttons()
            assertEquals(w > h, places.getValue(TURN_LEFT).x == places.getValue(TURN_RIGHT).x, "${w}x$h: columns")
            live = false
            frames()
            assertEquals(places, buttons(), "after the track")
            s.machine.context = InputContext.StrategicMap
            frames()
            assertEquals(setOf(RIGHT_CLICK, MENU), touchButtons(), "the map")
            s.machine.context = InputContext.ChariotRace
            frames()
            assertEquals(setOf(CANCEL), touchButtons(), "the next preparation")
        }
    }

    /** Each of the three opens its own panel, with its own content, and closes it again. */
    @Test
    fun shellButtonsOpenTheirPanels() {
        for ((w, h) in sizes) host(w, h) {
            s.machine.context = InputContext.StrategicMap
            frames()
            fun open() = listOf(state.helpOpen, state.debugOpen, state.settingsOpen)
            assertEquals(emptyList(), texts(), "no panel")
            for ((i, panel) in listOf(
                "Help" to listOf("Keys: Strategic map") + helpBindings(InputContext.StrategicMap).flatMap { listOf(it.keys, it.action) },
                "Debug" to listOf("Debug", "tick N\ncontext StrategicMap"),
                "Settings" to listOf("Settings", "Game data: test-data", "Touch controls"),
            ).withIndex()) {
                val (button, content) = panel
                tap(button)
                assertEquals(List(3) { it == i }, open(), "${w}x$h: $button")
                assertEquals(content, texts().map { it.replace(Regex("^tick \\d+"), "tick N") }, "${w}x$h: $button")
                tap(button)
                assertEquals(List(3) { false }, open(), "${w}x$h: $button again")
                assertEquals(emptyList(), texts(), "${w}x$h: $button closed")
            }
        }
    }

    /** In the race and the arena: in and out by touch, before the action and in it, in every layout. */
    @Test
    fun debugOpensThroughSettings() {
        for (context in listOf(InputContext.ChariotRace, InputContext.Arena)) for ((w, h) in sizes + (640 to 300)) for (on in listOf(false, true)) host(w, h) {
            val label = "$context ${w}x$h live $on"
            s.machine.context = context
            live = on
            frames()
            assertFalse("Debug" in buttons(), "$label: no Debug in the row")
            if (on) {
                press(1, touchButtons().first { it != CANCEL })
                assertNotEquals(0, held, label)
            }
            tap("Settings")
            assertEquals(listOf("Settings", "Game data: test-data", "Touch controls"), texts(), label)
            assertEquals(setOf(GameSession.Pause.SettingsOpen), s.pauses, label)
            tap("Debug")
            assertEquals(listOf("Debug", "tick N\ncontext $context"), texts().map { it.replace(Regex("^tick \\d+"), "tick N") }, label)
            assertEquals(setOf(GameSession.Pause.DebugOpen), s.pauses, label)
            tap("Settings")
            tap("Close debug")
            assertEquals(emptyList(), texts(), "$label: closed")
            assertFalse(s.paused, label)
            assertEquals(0, held, "$label: let go with the finger still down")
        }
    }

    /** Settings is the only way to Debug by touch there: the long help must not push it out of sight. */
    @Test
    fun settingsStandAboveAnOpenHelp() {
        for (context in listOf(InputContext.ChariotRace, InputContext.Arena)) for ((w, h) in sizes) host(w, h) {
            s.machine.context = context
            frames()
            tap("Help")
            tap("Settings")
            tap("Debug")
            assertTrue(state.debugOpen, "$context ${w}x$h")
        }
    }

    @Test
    fun f12OpensDebugInTheRaceAndTheArena() {
        for (context in listOf(InputContext.ChariotRace, InputContext.Arena)) host(640, 360) {
            s.machine.context = context
            frames()
            for (open in listOf(true, false)) {
                for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) scene.sendKeyEvent(KeyEvent(Key.F12, type))
                frames()
                assertEquals(open, state.debugOpen, "$context")
            }
        }
    }

    /** Elsewhere the Settings panel is as it was. */
    @Test
    fun settingsOfferNoDebugElsewhere() = host(640, 360) {
        s.machine.context = InputContext.StrategicMap
        frames()
        val before = buttons().keys
        tap("Settings")
        assertEquals(before, buttons().keys)
    }

    @Test
    fun aPauseByThePlayerShowsItsPanel() {
        for ((w, h) in sizes) host(w, h) {
            s.togglePaused(GameSession.Pause.UserPaused)
            frames()
            assertEquals(listOf("Paused", "Press Pause to continue."), texts(), "${w}x$h")
            s.togglePaused(GameSession.Pause.UserPaused)
            frames()
            assertEquals(emptyList(), texts(), "${w}x$h: on again")
        }
    }

    @Test
    fun touchButtonsFollowTheSetting() {
        for ((w, h) in sizes) host(w, h) {
            live = true
            frames()
            assertEquals(all, touchButtons())
            state.toggleTouchControls()
            frames()
            assertEquals(emptySet(), touchButtons(), "${w}x$h: off")
            state.toggleTouchControls()
            frames()
            assertEquals(all, touchButtons(), "${w}x$h: on again")
        }
    }

    /** "Right click" arms the canvas's own next tap, and only that one. */
    @Test
    fun rightClickArmsTheNextTapOnTheCanvas() {
        for ((w, h) in sizes) host(w, h) {
            s.machine.context = InputContext.StrategicMap
            frames()
            fun clicks(): List<Int> {
                press(1, Offset(w / 2f, h / 2f))
                val seen = mutableListOf<Int>()
                lift(1) { seen += s.machine.mouse.buttons }
                return seen.filter { it != 0 }.distinct()
            }
            assertEquals(listOf(1), clicks(), "${w}x$h: a tap")
            tap(RIGHT_CLICK)
            assertEquals(listOf(2), clicks(), "${w}x$h: armed")
            assertEquals(listOf(1), clicks(), "${w}x$h: once")
        }
    }

    @Test
    fun typeButtonsFocusTheTextField() {
        for ((w, h) in sizes) for ((context, button) in listOf(InputContext.CopyProtection to TYPE_ANSWER, InputContext.SaveDescription to TYPE_DESCRIPTION)) host(w, h) {
            assertEquals(null, fieldFocused(), "${w}x$h: no field in the race")
            s.machine.context = context
            frames()
            assertEquals(false, fieldFocused(), "${w}x$h $context: the field shows")
            tap(button)
            assertEquals(true, fieldFocused(), "${w}x$h $context: $button")
        }
    }
}
