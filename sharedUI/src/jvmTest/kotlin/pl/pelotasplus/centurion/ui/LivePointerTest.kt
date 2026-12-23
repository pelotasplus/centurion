package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import pl.pelotasplus.centurion.input.InputContext
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import androidx.compose.ui.input.pointer.PointerButtons as HostButtons

/** [gamePointer] passes [GameSession.live] on. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class LivePointerTest {
    @Test
    fun whatIsDownOnTheCanvasAtTheEndOfTheBoutIsNoClick() {
        for (type in listOf(PointerType.Touch, PointerType.Mouse)) {
            var live = true
            val s = TestSessions.session(TestSessions::keypadDs).also {
                it.machine.context = InputContext.Arena
                it.liveProvider = { live }
            }
            val scene = ImageComposeScene(320, 240, Density(1f)) { Box(Modifier.fillMaxSize().gamePointer(s, CanvasPointer())) }
            try {
                var now = 0L
                val pressed = mutableListOf<Long>()
                s.onFrame(0)
                fun ticks(n: Int) = repeat(n) {
                    now += 14
                    s.onFrame(now)
                    if (s.machine.mouse.buttons != 0) pressed += now
                }
                fun send(e: PointerEventType, x: Float) {
                    val down = e != PointerEventType.Release
                    scene.sendPointerEvent(
                        e, listOf(ComposeScenePointer(PointerId(1), Offset(x, 120f), down, type)), timeMillis = now,
                        buttons = HostButtons(isPrimaryPressed = down && type == PointerType.Mouse),
                    )
                    scene.render(now * 1_000_000)
                }
                scene.render(0)
                ticks(1)
                send(PointerEventType.Press, 100f)
                ticks(2)
                live = false
                ticks(2)
                pressed.clear()
                send(PointerEventType.Move, 110f)
                ticks(3)
                send(PointerEventType.Release, 110f)
                ticks(3)
                assertEquals(emptyList(), pressed, "$type")
                send(PointerEventType.Press, 110f)
                ticks(1)
                send(PointerEventType.Release, 110f)
                ticks(3)
                assertTrue(pressed.isNotEmpty(), "$type: the next one clicks")
            } finally {
                scene.close()
            }
        }
    }

    /** Down as the context ends: no click on the map after the arena or the race. After the sea duel it still is one. */
    @Test
    fun aFingerDownOverTheEndOfTheContextClicksAfterTheSeaDuelOnly() {
        for ((context, clicks) in listOf(InputContext.Arena to false, InputContext.ChariotRace to false, InputContext.SeaDuel to true)) {
            val s = TestSessions.session(TestSessions::keypadDs).also { it.machine.context = context }
            val scene = ImageComposeScene(320, 240, Density(1f)) { Box(Modifier.fillMaxSize().gamePointer(s, CanvasPointer())) }
            try {
                var now = 0L
                var clicked = false
                fun ticks(n: Int) = repeat(n) { now += 14; s.onFrame(now); if (s.machine.mouse.buttons != 0) clicked = true }
                fun finger(down: Boolean) {
                    scene.sendPointerEvent(
                        if (down) PointerEventType.Press else PointerEventType.Release,
                        listOf(ComposeScenePointer(PointerId(1), Offset(100f, 120f), down, PointerType.Touch)), timeMillis = now,
                    )
                    scene.render(now * 1_000_000)
                }
                s.onFrame(0)
                scene.render(0)
                ticks(1)
                finger(true)
                ticks(2)
                s.machine.context = InputContext.StrategicMap
                ticks(2)
                finger(false)
                ticks(3)
                assertEquals(clicks, clicked, "$context")
                clicked = false
                finger(true)
                finger(false)
                ticks(3)
                assertTrue(clicked, "$context: a new tap")
            } finally {
                scene.close()
            }
        }
    }

    /** No event comes between the press and the deadline, so only the timeout can make the click. The wait is real time. */
    @Test
    fun aFingerHeldStillWhileLiveIsARightClick() = runBlocking {
        val s = TestSessions.session(TestSessions::keypadDs).also {
            it.machine.context = InputContext.Arena
            it.liveProvider = { true }
        }
        val scene = ImageComposeScene(320, 240, Density(1f), coroutineContext[ContinuationInterceptor]!!) {
            Box(Modifier.fillMaxSize().gamePointer(s, CanvasPointer()))
        }
        try {
            s.onFrame(0)
            scene.render(0)
            scene.sendPointerEvent(PointerEventType.Press, Offset(100f, 120f), timeMillis = 0, type = PointerType.Touch)
            var now = 0L
            var seen = 0
            withTimeoutOrNull(5_000) {
                while (seen == 0) {
                    delay(10)
                    now += 14
                    s.onFrame(now)
                    seen = s.machine.mouse.buttons
                }
            }
            assertEquals(2, seen)
        } finally {
            scene.close()
        }
    }
}
