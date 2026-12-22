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
import pl.pelotasplus.centurion.input.InputContext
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
}
