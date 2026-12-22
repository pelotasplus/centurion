package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButtons as HostButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.text.FontLoader
import pl.pelotasplus.centurion.util.findCaseInsensitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Q-RACE-06 from the host's events to the race's own words, with the game data: a [GameSession] in `GameHooks.race`
 * under the app's canvas pointer and touch buttons.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class RaceInputTest {
    private fun ready(): LoadResult.Ready? {
        val path = System.getenv("CENTURION_DATA_DIR")
        if (path.isNullOrBlank()) {
            println("SKIPPED: CENTURION_DATA_DIR not set")
            return null
        }
        val dir = File(path)
        val source = object : DataSource {
            override fun list() = dir.list()?.toList().orEmpty()
            override fun read(name: String) = findCaseInsensitive(list(), name)?.let { File(dir, it).readBytes() }
        }
        return assertIs<LoadResult.Ready>(GameDataLoader.validate(source))
    }

    private val data by lazy(::ready)

    private inner class Host(ready: LoadResult.Ready, val w: Int = 360, val h: Int = 640, density: Float = 1f) {
        val s = GameSession(ready, BootOptions(biosTicks = 0), script = { m ->
            m.context = InputContext.StrategicMap
            m.display.dac.loadCmap(m.assets.cmap)
            m.cursor.setSprite(m.assets.init[0], 0)
            m.cursor.push(false)
            m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
            m.rng.seed(0, 0)
            GameState(m.ds).treasury = 200
            with(GameHooks()) { race(m) }
            BootOutcome.GameOver(MapOutcome.Quit)
        })
        val pointer = CanvasPointer()
        val scene = ImageComposeScene((w * density).toInt(), (h * density).toInt(), Density(density)) {
            val frame = s.frameVersion
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    GameCanvas(
                        s.machine.display.screen, s.machine.display.dac.toPalette(),
                        Modifier.fillMaxSize().gamePointer(s, pointer), frameVersion = frame,
                    )
                    ShellChrome(s.machine.context, true, false, pointer.touch, s::post, {}, {}, {}, {})
                }
            }
        }
        val ds get() = s.machine.ds
        private var now = 0L

        /** `DS:8A9E`: 1 right, 2 left, 4 up, 8 down. */
        val direction get() = ds.u8(0x8A9E)
        val buttons get() = ds.u16(MouseDriver.BUTTONS)
        val held get() = ds.u8(0xA2)
        val depth get() = ds.u8(SoftwareCursor.DEPTH)
        private val frames get() = ds.u16(0xC322)

        fun ticks(n: Int) {
            repeat(n) { now += 14; s.onFrame(now) }
            scene.render(now * 1_000_000)
        }

        /** To the next frame of the race, which reads the input. */
        fun frame() {
            val f = frames
            var n = 0
            while (frames == f) { assertTrue(n++ < 10, "the race stands still"); now += 14; s.onFrame(now) }
            scene.render(now * 1_000_000)
        }

        fun type(vararg keys: Char) = keys.forEach { s.post(GameAction.Char(it.code)); ticks(3) }

        fun toTrack() = apply {
            ticks(2)
            type('l', 'x', 'r', 'y', ' ')
            var n = 0
            while (!s.relativePointer) { assertTrue(n++ < 60, "no race"); ticks(1) }
            frame(); frame()
        }

        fun mouse(x: Int, y: Int = 320, down: Int = 0, type: PointerEventType = PointerEventType.Move) {
            scene.sendPointerEvent(
                type, Offset(x.toFloat(), y.toFloat()), timeMillis = now,
                buttons = HostButtons(isPrimaryPressed = down and 1 != 0, isSecondaryPressed = down and 2 != 0),
            )
            scene.render(now * 1_000_000)
        }

        private val fingers = LinkedHashMap<Long, Offset>()

        /** Finger [id] at [at], or lifted when null; the others stay. */
        fun finger(id: Long, at: Offset?) {
            val type = if (at == null) PointerEventType.Release else if (id in fingers) PointerEventType.Move else PointerEventType.Press
            val lifted = fingers[id]
            if (at != null) fingers[id] = at
            scene.sendPointerEvent(
                type,
                fingers.map { (i, p) -> ComposeScenePointer(PointerId(i), if (at == null && i == id) lifted!! else p, !(at == null && i == id), PointerType.Touch) },
                timeMillis = now,
            )
            if (at == null) fingers -= id
            scene.render(now * 1_000_000)
        }

        fun button(label: String): Offset {
            fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
            val node = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
                .first { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true }
            return node.boundsInRoot.center
        }

        fun key(key: Key, ch: Char, down: Boolean) = s.hostKey((HostKeys.map(key, ch.code, down) as HostInput.Game).key)

        fun endTrack() { ds.w16(0xC32C, 1); ticks(10); assertFalse(s.relativePointer) }

        fun assertNothingHeld(label: String) =
            assertEquals(listOf(0, 0, 0), listOf(held, s.machine.mouse.buttons, buttons), label)
    }

    private fun host(w: Int = 360, h: Int = 640, density: Float = 1f, test: Host.() -> Unit) {
        val host = Host(data ?: return, w, h, density)
        try { host.test() } finally { host.scene.close() }
    }

    @Test
    fun Q_RACE_06_mouseMovesAndButtonsReachTheRace() = host {
        toTrack()
        mouse(100)
        frame()
        assertEquals(0, direction, "coming onto the canvas")
        for ((x, y, bits) in listOf(Triple(90, 320, 2), Triple(100, 320, 1), Triple(100, 332, 8), Triple(100, 320, 4))) {
            mouse(x, y)
            frame()
            assertEquals(bits, direction, "$x,$y")
            frame()
            assertEquals(0, direction, "at rest")
        }
        mouse(100, down = 1, type = PointerEventType.Press)
        frame()
        assertEquals(1, buttons)
        mouse(100, down = 3, type = PointerEventType.Press)
        frame()
        assertEquals(3, buttons)
        mouse(100, down = 2, type = PointerEventType.Release)
        mouse(100, type = PointerEventType.Release)
        frame()
        assertEquals(0, buttons)
    }

    /** One finger drags, a second one uses the buttons. */
    @Test
    fun Q_RACE_06_touchDragAndButtonsReachTheRaceTogether() = host {
        toTrack()
        finger(1, Offset(200f, 320f))
        frame()
        assertEquals(listOf(0, 0), listOf(direction, buttons), "a finger down is no lash")
        finger(1, Offset(190f, 320f))
        frame()
        assertEquals(listOf(2, 0), listOf(direction, buttons))
        finger(2, button(WHIP))
        ticks(1)
        assertEquals(8, held)
        finger(1, Offset(180f, 320f))
        frame()
        assertEquals(listOf(2 or 4, 0), listOf(direction, buttons), "steered with the whip up")
        finger(1, null)
        ticks(2)
        assertEquals(8, held, "the button stays down")
        finger(2, null)
        frame()
        frame()
        assertEquals(listOf(0, 0, 0), listOf(held, direction, s.machine.mouse.buttons))

        for ((label, bits) in listOf(TURN_LEFT to 2, TURN_RIGHT to 1, BRAKE to 8)) {
            finger(3, button(label))
            frame()
            assertEquals(bits, direction, label)
            finger(3, null)
            frame()
            assertEquals(0, direction, label)
        }
    }

    @Test
    fun Q_RACE_06_steeringLettersReachTheRaceButTypeInThePreparation() = host {
        ticks(2)
        type('l', 'x')
        val menu = depth
        val before = s.machine.display.screen.pixels.copyOf()
        key(Key.S, 's', true)
        ticks(3)
        assertEquals(0, held)
        assertFalse(before.contentEquals(s.machine.display.screen.pixels), "S opens the skulduggery")
        key(Key.S, 's', false)
        s.post(GameAction.Cancel)
        ticks(3)
        assertEquals(menu, depth)
        mouse(100)
        ticks(1)
        assertEquals(88, s.machine.mouse.x, "the pointer follows the mouse")
        type('r', 'y', ' ')
        while (!s.relativePointer) ticks(1)
        frame(); frame()
        for ((k, ch, bits) in listOf(Triple(Key.A, 'a', 2), Triple(Key.D, 'd', 1), Triple(Key.S, 's', 8))) {
            key(k, ch, true)
            frame()
            assertEquals(bits, direction, "$ch")
            key(k, ch, false)
            frame()
            assertEquals(0, direction, "$ch up")
        }
    }

    /** Everything held over the finish: nothing stays down, and the result box waits for a click of its own. */
    @Test
    fun Q_RACE_06_nothingIsHeldOrClickedAfterTheTrack() {
        host {
            toTrack()
            mouse(100)
            mouse(100, down = 1, type = PointerEventType.Press)
            mouse(100, down = 3, type = PointerEventType.Press)
            key(Key.D, 'd', true)
            ticks(4)
            assertEquals(1, held)
            endTrack()
            val box = depth
            assertNothingHeld("box")
            repeat(3) { key(Key.D, 'd', true); mouse(101 + it, down = 3); ticks(5) }
            key(Key.D, 'd', false)
            mouse(103, down = 1, type = PointerEventType.Release)
            mouse(103, type = PointerEventType.Release)
            ticks(20)
            assertNothingHeld("let go")
            assertEquals(2, box)
            assertEquals(box, depth, "the box is up")
            assertNull(s.outcome)
            mouse(103, down = 1, type = PointerEventType.Press)
            mouse(103, type = PointerEventType.Release)
            ticks(6)
            assertNotNull(s.outcome, "a new click closes it")
        }
        host {
            toTrack()
            finger(1, Offset(200f, 320f))
            finger(2, button(LASH_LEFT))
            ticks(2)
            assertEquals(10, held)
            endTrack()
            assertNothingHeld("touch")
            finger(1, Offset(150f, 320f))
            ticks(60)
            finger(1, null)
            finger(2, null)
            ticks(20)
            assertNothingHeld("fingers up")
            assertEquals(2, depth, "the box is up")
            finger(3, Offset(150f, 320f))
            finger(3, null)
            ticks(6)
            assertNotNull(s.outcome, "a tap closes it")
        }
    }

    @Test
    fun Q_RACE_06_pauseAndFocusLossLetGo() {
        for (reason in listOf(GameSession.Pause.UserPaused, GameSession.Pause.FocusLost)) host {
            toTrack()
            mouse(100)
            mouse(100, down = 1, type = PointerEventType.Press)
            key(Key.A, 'a', true)
            finger(1, button(WHIP))
            ticks(4)
            assertEquals(10, held)
            s.setPaused(reason, true)
            pointer.clear() // as Shell does
            s.setPaused(reason, false)
            ticks(4)
            frame()
            assertNothingHeld("$reason")

            mouse(100)
            mouse(80) // not applied yet
            s.setPaused(reason, true)
            s.setPaused(reason, false)
            frame()
            assertEquals(0, direction, "$reason: the move is dropped")
        }
    }

    /** Whipped until the driver falls: the medics run on with everything let go, and clicks do not cut them. */
    @Test
    fun Q_RACE_06_theMedicsStartWithNothingHeld() = host {
        toTrack()
        finger(1, button(WHIP))
        var n = 0
        while (s.relativePointer) { assertTrue(n++ < 5000, "no fall"); ticks(1) }
        assertEquals(1, depth, "no box yet")
        ticks(2)
        assertNothingHeld("medics")
        finger(1, null)
        finger(2, Offset(150f, 320f))
        finger(2, null)
        ticks(70)
        assertEquals(1, depth, "the medics are on")
    }

    /** Pictures of the live race under its touch buttons, for the eye. */
    @Test
    fun raceControlsPictures() {
        val dir = System.getenv("CENTURION_EVIDENCE_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        dir.mkdirs()
        for ((w, h) in listOf(360 to 640, 640 to 360)) host(w, h, density = 2f) {
            toTrack()
            repeat(20) { frame() }
            finger(1, button(WHIP))
            val png = assertNotNull(scene.render(1_000_000_000_000).encodeToData(EncodedImageFormat.PNG))
            File(dir, "task-10-race-touch-${w}x$h-after.png").writeBytes(png.bytes)
        }
    }
}
