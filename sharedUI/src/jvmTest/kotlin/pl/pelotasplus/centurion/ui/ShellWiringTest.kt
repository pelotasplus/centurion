package pl.pelotasplus.centurion.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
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
import kotlin.test.assertTrue

/** [Shell] itself, so what it hands to [ShellChrome]: the race's buttons over an idle game without data. */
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

        fun buttons(): Map<String, Offset> {
            fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
            return scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
                .filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }
                .associate { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text } to n.boundsInRoot.center }
        }

        fun touchButtons() = buttons().keys - setOf("Help", "Debug", "Settings")

        private val fingers = LinkedHashMap<Long, Offset>()

        fun press(id: Long, label: String) {
            fingers[id] = buttons().getValue(label)
            send(PointerEventType.Press, lifted = null)
        }

        fun lift(id: Long) {
            send(PointerEventType.Release, lifted = id)
            fingers -= id
        }

        private fun send(type: PointerEventType, lifted: Long?) {
            scene.sendPointerEvent(
                type, fingers.map { (i, p) -> ComposeScenePointer(PointerId(i), p, i != lifted, PointerType.Touch) }, timeMillis = now,
            )
            frames()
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
}
