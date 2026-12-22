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
import androidx.compose.ui.geometry.Rect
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
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.text.FontLoader
import pl.pelotasplus.centurion.text.TextLayout
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Q-RACE-06 from the host's events to the race's own words, with the game data: a [GameSession] in `GameHooks.race`
 * under the app's canvas pointer and touch buttons.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class RaceInputTest {
    private val data by lazy(::readyOrSkip)
    private val steering = setOf(TURN_LEFT, TURN_RIGHT, BRAKE, WHIP, LASH_LEFT, LASH_RIGHT)
    private val phoneSizes = listOf(360 to 640, 640 to 360, 800 to 360)

    private inner class Host(ready: LoadResult.Ready, val w: Int, val h: Int, private val density: Float, races: Int) {
        val s = GameSession(ready, BootOptions(biosTicks = 0), script = { m ->
            m.context = InputContext.StrategicMap
            m.display.dac.loadCmap(m.assets.cmap)
            m.cursor.setSprite(m.assets.init[0], 0)
            m.cursor.push(false)
            m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
            m.rng.seed(0, 0)
            GameState(m.ds).treasury = 200
            repeat(races) {
                with(GameHooks()) { race(m) }
                if (it < races - 1) repeat(5) { nextTick() }
            }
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
                    ShellChrome(s.machine.context, true, false, pointer.touch, s.actionStarted, s::post, {}, {}, {}, {})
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
        val song get() = ds.u8(GameMachine.CURRENT_SONG_DS)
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

        /** The phone turned, or the window resized, to [w]x[h] pixels, the fingers still down. */
        fun rotate(w: Int, h: Int) {
            scene.constraints = Constraints(maxWidth = w, maxHeight = h)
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

        /** Where the buttons are, by their text, once the scene has nothing left to draw. */
        fun buttonRects(): Map<String, Rect> {
            var n = 0
            while (scene.hasInvalidations() && n++ < 10) scene.render(now * 1_000_000)
            fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
            return scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
                .mapNotNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.let { t -> t.joinToString("") { it.text } to n.boundsInRoot } }.toMap()
        }

        fun button(label: String): Offset = buttonRects().getValue(label).center

        /** The touch buttons in view, without the shell's own three. */
        fun touchButtons() = buttonRects().keys - setOf("Help", "Debug", "Settings")

        /** Item [i] on the canvas, its mark and label; the box that takes the click goes on to the right. */
        fun itemRect(d: MenuDesc, i: Int): Rect {
            val image = CanvasMapping.destRect(w * density, h * density)
            fun x(v: Int) = image.left + v * image.width / 320
            fun y(v: Int) = image.top + v * image.height / 200
            val left = d.x1 + d.boxX1(i)
            val right = left + 0x0B + TextLayout.measure(s.machine.gfx.font(), d.label(i))
            return Rect(x(left), y(d.y1 + d.boxY1(i)), x(right), y(d.y1 + d.boxY2(i) + 1))
        }

        fun key(key: Key, ch: Char, down: Boolean) = s.hostKey((HostKeys.map(key, ch.code, down) as HostInput.Game).key)

        /** To the start wait: the gallery is cut, the track not on yet. */
        fun toStartWait() = apply {
            ticks(2)
            type('l', 'x', 'r', 'y', ' ')
            assertFalse(s.relativePointer)
        }

        fun toFinish() { ds.w16(0xC32C, 1) }

        /** The player one step from the finish, the others still running. */
        fun aboutToWin() {
            val player = 0xC2BE + 3 * 0x12
            ds.w8(0xC350, 2)
            ds.w8(player + 6, 2); ds.w8(player + 0xB, 30); ds.w16(player, 368 * 75 - 1); ds.w16(0xC30A + 4 * 3 + 2, 367)
        }

        fun endTrack() { ds.w16(0xC32C, 1); ticks(10); assertFalse(s.relativePointer) }

        fun tap(at: Offset) { finger(9, at); ticks(2); finger(9, null); ticks(30) }

        /** Taps where the steering buttons were on the track; [scene] must be on before and after each. */
        fun tapSteering(places: Map<String, Offset>, label: String, scene: Host.() -> Boolean) {
            for (b in steering) {
                assertTrue(scene(), "$label, before $b")
                tap(places.getValue(b))
                assertTrue(scene(), "$label: $b ends it")
                assertNothingHeld("$label: $b")
            }
        }

        fun assertNothingHeld(label: String) =
            assertEquals(listOf(0, 0, 0), listOf(held, s.machine.mouse.buttons, buttons), label)
    }

    private fun host(w: Int = 360, h: Int = 640, density: Float = 1f, races: Int = 1, test: Host.() -> Unit) {
        val host = Host(data ?: return, w, h, density, races)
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
    fun Q_RACE_06_touchDragAndButtonsReachTheRaceTogether() {
        for ((w, h) in phoneSizes) host(w, h) {
            val ctx = "${w}x$h"
            // On the picture, clear of the buttons in rows and in columns.
            val x = w / 2f
            toTrack()
            finger(1, Offset(x, h / 2f))
            frame()
            assertEquals(listOf(0, 0), listOf(direction, buttons), "$ctx: a finger down is no lash")
            finger(1, Offset(x - 10, h / 2f))
            frame()
            assertEquals(listOf(2, 0), listOf(direction, buttons), ctx)
            finger(2, button(WHIP))
            ticks(1)
            assertEquals(8, held, ctx)
            finger(1, Offset(x - 20, h / 2f))
            frame()
            assertEquals(listOf(2 or 4, 0), listOf(direction, buttons), "$ctx: steered with the whip up")
            finger(1, null)
            ticks(2)
            assertEquals(8, held, "$ctx: the button stays down")
            finger(2, null)
            frame()
            frame()
            assertEquals(listOf(0, 0, 0), listOf(held, direction, s.machine.mouse.buttons), ctx)

            for ((label, bits) in listOf(TURN_LEFT to 2, TURN_RIGHT to 1, BRAKE to 8)) {
                finger(3, button(label))
                frame()
                assertEquals(bits, direction, "$ctx: $label")
                finger(3, null)
                frame()
                assertEquals(0, direction, "$ctx: $label")
            }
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
            assertEquals(steering + CANCEL, touchButtons())
            endTrack()
            assertEquals(steering + CANCEL, touchButtons())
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

    /** Pressed in the start wait and let go on the track without a move between. */
    @Test
    fun Q_RACE_06_aMouseButtonFromBeforeTheStartComesUp() = host {
        toStartWait()
        mouse(100)
        mouse(100, down = 1, type = PointerEventType.Press)
        while (!s.relativePointer) ticks(1)
        frame()
        assertEquals(1, buttons, "still down")
        mouse(100, type = PointerEventType.Release)
        frame(); frame()
        assertNothingHeld("let go")
    }

    /** The key repeats on every tick, so one repeat is always in the last frame. */
    @Test
    fun Q_RACE_06_noKeyHeldOverTheFinishClosesTheBox() {
        for ((key, ch) in listOf(Key.NumPad4 to '4', Key.D to 'd', Key.Spacebar to ' ')) for (early in listOf(false, true)) host {
            val label = "$key, before the start: $early"
            toStartWait()
            if (early) key(key, ch, true)
            while (!s.relativePointer) ticks(1)
            frame()
            repeat(20) { key(key, ch, true); ticks(1) }
            toFinish()
            repeat(40) { key(key, ch, true); ticks(1) }
            assertNull(s.outcome, "$label: the box is closed")
            assertEquals(2, depth, "$label: the box is up")
            assertNothingHeld(label)
            key(key, ch, false)
            ticks(5)
            assertNull(s.outcome, label)
            key(key, ch, true)
            ticks(6)
            assertNotNull(s.outcome, "$label: pressed anew it closes the box")
        }
    }

    /** The parade after a win ends at any key or click, but not at one held since the track. */
    @Test
    fun Q_RACE_06_whatIsHeldOverAWinDoesNotCutTheParade() = host {
        toTrack()
        mouse(100)
        mouse(100, down = 1, type = PointerEventType.Press)
        key(Key.NumPad6, '6', true)
        aboutToWin()
        var n = 0
        while (s.relativePointer) { assertTrue(n++ < 30, "no finish"); key(Key.NumPad6, '6', true); ticks(1) }
        repeat(20) { key(Key.NumPad6, '6', true); mouse(100, down = 1); ticks(1) }
        assertEquals(2, depth, "the box is up")
        s.post(GameAction.Char('x'.code))
        ticks(4)
        assertEquals(1, depth, "the parade")
        repeat(300) { key(Key.NumPad6, '6', true); mouse(100 + it % 2, down = 1); ticks(1) }
        assertNothingHeld("parade")
        assertNull(s.outcome, "it runs on")
        assertEquals(steering + CANCEL, touchButtons())
        key(Key.NumPad6, '6', false)
        mouse(100, type = PointerEventType.Release)
        ticks(20)
        assertNull(s.outcome)
        mouse(100, down = 1, type = PointerEventType.Press)
        mouse(100, type = PointerEventType.Release)
        ticks(15) // the rest of its frame and the next one
        assertNotNull(s.outcome, "a new click cuts it")
    }

    /** A tap is posted as a press and a release, so it is down for one tick: enough on any of a frame's seven. */
    @Test
    fun Q_INPUT_04_oneTouchTapEndsTheGalleryAndTheParade() {
        val at = Offset(150f, 320f)
        fun Host.tapOnce() { finger(1, at); finger(1, null); ticks(15) }
        for (phase in 0..6) {
            for (start in listOf(20, 350)) host { // the gallop, the pawing
                ticks(2)
                type('l', 'x', 'r', 'y')
                ticks(start + phase)
                assertEquals(2, song, "the gallery")
                tapOnce()
                assertEquals(3, song, "gallery, tick ${start + phase}: the race starts")
            }
            for (start in listOf(20, 750)) host { // the chariots pass, the player poses
                toTrack()
                aboutToWin()
                var n = 0
                while (s.relativePointer) { assertTrue(n++ < 30, "no finish"); ticks(1) }
                type('x')
                ticks(start + phase)
                assertEquals(2, song, "the parade")
                assertNull(s.outcome)
                tapOnce()
                assertNotNull(s.outcome, "parade, tick ${start + phase}")
            }
        }
    }

    /** Whipped with a NumLock 8 until the driver falls, and held on. */
    @Test
    fun Q_RACE_06_escCutsTheMedicsWithAKeyHeld() = host {
        toTrack()
        fun hold(ticks: Int) = repeat(ticks) { key(Key.NumPad8, '8', true); ticks(1) }
        var n = 0
        while (s.relativePointer) { assertTrue(n++ < 5000, "no fall"); hold(1) }
        hold(30)
        assertNothingHeld("medics")
        assertEquals(1, depth, "the medics are on")
        assertEquals(steering + CANCEL, touchButtons())
        key(Key.Escape, '\u001B', true)
        key(Key.Escape, '\u001B', false)
        hold(20)
        assertEquals(2, depth, "the box is up")
        hold(40)
        assertEquals(2, depth, "and stays")
        assertNull(s.outcome)
    }

    /** The player's next tap after the finish is still meant for the track. */
    @Test
    fun Q_RACE_06_aSteeringTapRightAfterTheFinishLeavesTheBoxOpen() {
        for ((w, h) in phoneSizes) for (b in steering) for (wait in listOf(0, 12)) host(w, h) {
            val label = "$b at ${w}x$h after $wait ticks"
            toTrack()
            val at = button(b)
            tap(at)
            toFinish()
            var n = 0
            while (s.relativePointer) { assertTrue(n++ < 10, "no finish"); ticks(1) }
            if (wait > 0) ticks(wait)
            tap(at)
            ticks(20)
            assertNull(s.outcome, "$label: the box is closed")
            assertEquals(2, depth, "$label: the box is up")
            assertNothingHeld(label)
        }
    }

    /** From the medics to the box, by the places the buttons had on the track; Cancel works in both. */
    @Test
    fun Q_RACE_06_steeringTapsCutNeitherTheMedicsNorTheBox() {
        for ((w, h) in phoneSizes) host(w, h) {
            toTrack()
            val places = buttonRects().mapValues { it.value.center }
            finger(1, places.getValue(WHIP))
            var n = 0
            while (s.relativePointer) { assertTrue(n++ < 5000, "no fall"); ticks(1) }
            finger(1, null)
            tapSteering(places, "medics ${w}x$h") { s.outcome == null && depth == 1 }
            tap(places.getValue(CANCEL))
            assertEquals(2, depth, "Cancel cuts the medics")
            tapSteering(places, "box ${w}x$h") { s.outcome == null && depth == 2 }
            tap(places.getValue(CANCEL))
            assertNotNull(s.outcome, "Cancel closes the box")
        }
    }

    @Test
    fun Q_RACE_06_steeringTapsDoNotCutTheParade() {
        for ((w, h) in phoneSizes) host(w, h) {
            toTrack()
            val places = buttonRects().mapValues { it.value.center }
            aboutToWin()
            var n = 0
            while (s.relativePointer) { assertTrue(n++ < 30, "no finish"); ticks(1) }
            tapSteering(places, "box ${w}x$h") { s.outcome == null && depth == 2 }
            tap(places.getValue(CANCEL))
            tapSteering(places, "parade ${w}x$h") { s.outcome == null && depth == 1 }
            tap(places.getValue(CANCEL))
            assertNotNull(s.outcome, "Cancel cuts the parade")
        }
    }

    /** Between the buttons and beside them, in the bars: no drag on the track, no click on the box. */
    @Test
    fun aTapInAColumnGapReachesNothing() {
        for ((w, h) in listOf(640 to 360, 800 to 360)) host(w, h) {
            fun drag(from: Offset): List<Int> {
                finger(1, from)
                frame()
                finger(1, from + Offset(-10f, 0f))
                frame()
                val steered = listOf(direction, buttons)
                finger(1, null)
                frame(); frame()
                return steered
            }
            toTrack()
            val rects = buttonRects()
            val (left, right) = assertNotNull(columnActions(InputContext.ChariotRace))
            val gaps = listOf(left, right).flatMap { column ->
                val places = column.map(rects::getValue)
                val between = places.zipWithNext { a, b ->
                    assertTrue(b.top > a.bottom, "a gap between $a and $b")
                    Offset(a.center.x, (a.bottom + b.top) / 2)
                }
                between + Offset(places[0].left - 2, places[0].center.y) + Offset(places[0].right + 2, places[0].center.y)
            }
            val above = Offset(rects.getValue(WHIP).center.x, rects.getValue(WHIP).top - 20)
            assertEquals(listOf(2, 0), drag(above), "${w}x$h: a drag in the bar above the buttons steers")
            for (gap in gaps) assertEquals(listOf(0, 0), drag(gap), "${w}x$h: a drag from $gap")
            endTrack()
            ticks(20)
            for (gap in gaps) {
                tap(gap)
                assertNull(s.outcome, "${w}x$h: a tap at $gap closes the box")
                assertEquals(2, depth, "${w}x$h: $gap")
            }
            tap(Offset(w / 2f, h / 2f))
            assertNotNull(s.outcome, "${w}x$h: a tap on the picture closes it")
        }
    }

    /** Between rows and columns the buttons are new ones: the old lets go once, and the finger left over does nothing. */
    @Test
    fun rotationLetsGoOfAHeldRaceButton() = assertSizeChangeLetsGo(640 to 360, 360 to 640)

    /** The same without a turn: the window gets too low for the columns, or high enough. */
    @Test
    fun aResizeOverTheColumnsHeightLetsGoOfAHeldRaceButton() {
        assertSizeChangeLetsGo(640 to 288, 640 to 287)
        assertSizeChangeLetsGo(640 to 360, 640 to 240)
    }

    private fun assertSizeChangeLetsGo(columns: Pair<Int, Int>, rows: Pair<Int, Int>) {
        for ((from, to) in listOf(columns to rows, rows to columns)) {
            for ((label, bits) in listOf(WHIP to 8, TURN_LEFT to 2, LASH_RIGHT to 9)) host(from.first, from.second) {
                val ctx = "$label, $from to $to"
                fun trace(n: Int) = List(n) { ticks(1); held }
                toTrack()
                val at = button(label)
                finger(1, at)
                ticks(2)
                assertEquals(bits, held, ctx)
                rotate(to.first, to.second)
                assertEquals(listOf(0), trace(10).dropWhile { it == bits }.distinct(), "$ctx: let go")
                assertTrue(s.relativePointer, "$ctx: the race runs on")
                assertFalse(buttonRects().getValue(label).contains(at), "$ctx: the button moved from under the finger")
                finger(1, at + Offset(3f, 3f))
                assertEquals(listOf(0), trace(5).distinct(), "$ctx: the finger moves")
                // Another finger presses the new button; the first one going up is not its release.
                finger(2, button(label))
                ticks(2)
                assertEquals(bits, held, "$ctx: pressed anew")
                finger(1, null)
                assertEquals(listOf(bits), trace(5).distinct(), "$ctx: the first finger up")
                finger(2, null)
                ticks(2)
                assertNothingHeld(ctx)
            }
        }
    }

    @Test
    fun Q_RACE_06_theNextRaceStartsWithCancelOnly() = host(races = 2) {
        toTrack()
        endTrack()
        assertEquals(steering + CANCEL, touchButtons())
        tap(button(CANCEL))
        ticks(10)
        assertEquals(InputContext.ChariotRace, s.machine.context)
        assertEquals(setOf(CANCEL), touchButtons(), "the next chariot menu")
        type('l', 'x')
        assertEquals(setOf(CANCEL), touchButtons(), "the next preparation")
        type('r', 'y')
        assertFalse(s.relativePointer)
        assertEquals(setOf(CANCEL), touchButtons(), "the next gallery")
        type(' ')
        var n = 0
        while (!s.relativePointer) { assertTrue(n++ < 60, "no race"); ticks(1) }
        assertEquals(steering + CANCEL, touchButtons())
    }

    /** At 640x360 the canvas's buttons lie over the picture; they must leave every menu item free. */
    @Test
    fun Q_RACE_06_noButtonCoversThePreparation() = host(640, 360) {
        fun assertFree(at: Int, label: String) {
            val menu = MenuDesc(ds, at)
            assertTrue(menu.count >= 3, label)
            assertEquals(setOf(CANCEL), touchButtons(), label)
            for (i in 0 until menu.count) for ((name, rect) in buttonRects()) {
                val item = itemRect(menu, i)
                assertFalse(item.overlaps(rect), "$label: $name $rect over '${menu.label(i)}' $item")
            }
        }
        ticks(4)
        assertFree(0x88E6, "chariots")
        // The middle of the first item, by finger.
        val treasury = GameState(ds).treasury
        val item = itemRect(MenuDesc(ds, 0x88E6), 0).center
        finger(1, item)
        finger(1, null)
        ticks(8)
        assertTrue(GameState(ds).treasury < treasury, "a tap buys the chariot")
        type('x')
        assertFree(0x88F8, "preparation")
        type('b')
        assertFree(0x890A, "bet")
        type('d', 's')
        assertFree(0x891C, "skulduggery")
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
        fun Host.save(name: String) {
            val png = assertNotNull(scene.render(1_000_000_000_000).encodeToData(EncodedImageFormat.PNG))
            File(dir, "task-10-race-$name-${w}x$h-after.png").writeBytes(png.bytes)
        }
        for ((w, h) in phoneSizes) host(w, h, density = 2f) {
            toTrack()
            repeat(20) { frame() }
            finger(1, button(WHIP))
            save("touch")
        }
        host(640, 360, density = 2f) {
            ticks(4)
            save("chariots")
        }
        host(640, 360, density = 2f) {
            ticks(2)
            type('l', 'x')
            save("prep")
        }
        host(640, 360, density = 2f) {
            toTrack()
            repeat(20) { frame() }
            endTrack()
            ticks(20)
            save("box")
        }
    }
}
