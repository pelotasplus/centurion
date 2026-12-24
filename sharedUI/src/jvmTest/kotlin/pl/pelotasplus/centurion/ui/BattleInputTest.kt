package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import pl.pelotasplus.centurion.boot.StrategicEntry
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.strategic.GameHooks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import androidx.compose.ui.input.pointer.PointerButtons as HostButtons

/**
 * A land battle under a [GameSession], with the game data and the app's own canvas pointer: what is held as the command
 * bar opens. Only this shows that the host does not press it again.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class BattleInputTest {
    private class Host(ready: LoadResult.Ready, noMouse: Boolean = false) {
        val s = GameSession(
            ready, BootOptions(biosTicks = 4, noMouse = noMouse),
            entry = StrategicEntry { m ->
                m.context = InputContext.StrategicMap
                with(GameHooks()) { landBattle(m, 11, 0, 0xFF) }
            },
        )
        val canvas = CanvasPointer()
        val scene = ImageComposeScene(640, 480, Density(1f)) { Box(Modifier.fillMaxSize().gamePointer(s, canvas)) }
        private var now = 0L
        private val m get() = s.machine
        private var barDepth = 0

        fun ticks(n: Int) = repeat(n) { now += 14; s.onFrame(now) }

        /** The mouse or a finger over Retreat. */
        fun pointer(mouse: Boolean, e: PointerEventType, right: Boolean = false, dx: Float = 0f) {
            val image = CanvasMapping.destRect(640f, 480f)
            val at = Offset(image.left + 266.5f / 320 * image.width + dx, image.top + 10.5f / 200 * image.height)
            val down = e != PointerEventType.Release
            scene.sendPointerEvent(
                e, listOf(ComposeScenePointer(PointerId(1), at, down, if (mouse) PointerType.Mouse else PointerType.Touch)), timeMillis = now,
                buttons = HostButtons(isPrimaryPressed = down && mouse && !right, isSecondaryPressed = down && mouse && right),
            )
            scene.render(now * 1_000_000)
        }

        /** Fingers over Retreat, id -> down. */
        fun fingers(e: PointerEventType, vararg down: Pair<Long, Boolean>, dx: Float = 0f) {
            val image = CanvasMapping.destRect(640f, 480f)
            val at = Offset(image.left + 266.5f / 320 * image.width + dx, image.top + 10.5f / 200 * image.height)
            scene.sendPointerEvent(e, down.map { (id, d) -> ComposeScenePointer(PointerId(id), at, d, PointerType.Touch) }, timeMillis = now)
            scene.render(now * 1_000_000)
        }

        /** A pause opened and closed, as `Shell` does it. */
        fun pauseAndBack() {
            s.setPaused(GameSession.Pause.HelpOpen, true)
            canvas.clear()
            ticks(3)
            s.setPaused(GameSession.Pause.HelpOpen, false)
        }

        fun key(key: Key, ch: Char, down: Boolean) = s.hostKey((HostKeys.map(key, ch.code, down) as HostInput.Game).key)

        /** To tick 100 of the fanfare. */
        fun toFanfare() {
            s.onFrame(0)
            scene.render(0)
            var n = 0
            while (m.context != InputContext.LandBattle) {
                assertTrue(n++ < 100, "no battle")
                s.post(GameAction.Confirm)
                ticks(20)
            }
            for (key in "b1") { s.post(GameAction.Char(key.code)); ticks(5) }
            while (m.cursor.visible) { assertTrue(n++ < 700, "no fanfare"); ticks(1) }
            ticks(100)
            assertTrue(m.soundOn)
            assertFalse(m.cursor.visible, "the fanfare")
        }

        /** [eachTick]: before each tick until the bar is open. */
        fun toBar(eachTick: () -> Unit = {}) {
            var n = 0
            // What was pressed only ended the fanfare (Q-AUDIO-06).
            ticks(3)
            s.post(GameAction.Char(' '.code))
            barDepth = m.ds.u8(SoftwareCursor.DEPTH)
            while (!m.cursor.visible) {
                assertEquals(barDepth, m.ds.u8(SoftwareCursor.DEPTH), "a box opened with the bar")
                assertTrue(n++ < 400, "no bar")
                eachTick()
                ticks(1)
            }
        }

        fun assertBarWaits(label: String, eachTick: () -> Unit = {}) = repeat(60) {
            assertTrue(m.cursor.visible, "$label: the bar is open")
            assertEquals(barDepth, m.ds.u8(SoftwareCursor.DEPTH), "$label: no box")
            eachTick()
            ticks(1)
        }

        fun assertNoBar() = repeat(60) { ticks(1); assertFalse(m.cursor.visible, "no bar") }

        fun assertRetreatBox(label: String) {
            ticks(3)
            assertEquals(barDepth + 1, m.ds.u8(SoftwareCursor.DEPTH), "$label: the retreat box")
        }

        fun pointerAt() = m.ds.u16(MouseDriver.POS_X) to m.ds.u16(MouseDriver.POS_Y)
    }

    private fun battle(noMouse: Boolean = false, test: Host.() -> Unit) {
        val h = Host(readyOrSkip() ?: return, noMouse)
        try {
            h.toFanfare()
            h.test()
        } finally {
            h.scene.close()
        }
    }

    /** In a battle a finger is the left button for as long as it is down. */
    @Test
    fun Q_INPUT_06_whatIsHeldSinceTheFanfareDoesNothingInTheBar() {
        for ((label, mouse, right) in listOf(Triple("left button", true, false), Triple("right button", true, true), Triple("finger", false, false))) battle {
            pointer(mouse, PointerEventType.Press, right)
            toBar()
            assertBarWaits("$label held")
            pointer(mouse, PointerEventType.Move, right, dx = 3f)
            assertBarWaits("$label held, moved")
            pointer(mouse, PointerEventType.Release, right)
            assertBarWaits("$label let go")
            pointer(mouse, PointerEventType.Press, right)
            assertRetreatBox("$label pressed anew")
        }
    }

    @Test
    fun Q_INPUT_06_aSecondFingerHeldSinceTheFanfareDoesNothingInTheBar() = battle {
        fingers(PointerEventType.Press, 1L to true)
        fingers(PointerEventType.Press, 1L to true, 2L to true)
        toBar()
        fingers(PointerEventType.Release, 1L to false, 2L to true)
        fingers(PointerEventType.Move, 2L to true, dx = 3f)
        assertBarWaits("the second finger moved")
        fingers(PointerEventType.Release, 2L to false)
        fingers(PointerEventType.Press, 3L to true)
        assertRetreatBox("pressed anew")
    }

    @Test
    fun Q_INPUT_06_aPauseDoesNotPressWhatIsHeldAgain() {
        for ((label, mouse, right) in listOf(Triple("left button", true, false), Triple("right button", true, true), Triple("finger", false, false))) battle {
            pointer(mouse, PointerEventType.Press, right)
            toBar()
            pauseAndBack()
            pointer(mouse, PointerEventType.Move, right, dx = 3f)
            assertBarWaits("$label moved after a pause")
            pointer(mouse, PointerEventType.Release, right)
            pointer(mouse, PointerEventType.Press, right)
            assertRetreatBox("$label pressed anew")
        }
    }

    @Test
    fun Q_AUDIO_06_aTapOnlyEndsTheFanfare() {
        for (mouse in listOf(true, false)) battle {
            pointer(mouse, PointerEventType.Press)
            pointer(mouse, PointerEventType.Release)
            assertNoBar()
            toBar()
            assertBarWaits("mouse $mouse")
            pointer(mouse, PointerEventType.Press)
            assertRetreatBox("mouse $mouse, pressed in the bar")
        }
    }

    /** There Space is the button and the arrows move the pointer: both must be pressed again in the bar. */
    @Test
    fun Q_INPUT_06_withoutAMouseHeldKeysDoNothingInTheBar() = battle(noMouse = true) {
        fun space(down: Boolean) = key(Key.Spacebar, ' ', down)
        fun left(down: Boolean) = key(Key.DirectionLeft, '\u0000', down)
        left(true)
        space(true)
        val repeats = { left(true); space(true) }
        val at = pointerAt()
        toBar(repeats)
        assertBarWaits("held", repeats)
        assertEquals(at, pointerAt(), "the pointer stands")
        left(false)
        space(false)
        assertBarWaits("let go")
        left(true)
        ticks(20)
        left(false)
        ticks(3)
        assertTrue(pointerAt().first < at.first, "pressed anew, it moves: $at, ${pointerAt()}")
    }
}
