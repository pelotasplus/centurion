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
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.text.TextLayout
import java.io.File
import kotlin.test.assertNotNull

/** The app's canvas and touch buttons over [s], in a window of [w]x[h] dp. [now]: the time of the last frame, in ms. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
internal class SessionScene(
    private val s: GameSession, val w: Int, val h: Int, private val density: Float, fontScale: Float = 1f, private val now: () -> Long,
) {
    val pointer = CanvasPointer()
    val scene = ImageComposeScene((w * density).toInt(), (h * density).toInt(), Density(density, fontScale)) {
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
    private val fingers = LinkedHashMap<Long, Offset>()

    fun render() { scene.render(now() * 1_000_000) }

    /** The phone turned, or the window resized, to [w]x[h] pixels, the fingers still down. */
    fun rotate(w: Int, h: Int) {
        scene.constraints = Constraints(maxWidth = w, maxHeight = h)
        render()
    }

    /** Finger [id] at [at], or lifted when null; the others stay. */
    fun finger(id: Long, at: Offset?) {
        val type = if (at == null) PointerEventType.Release else if (id in fingers) PointerEventType.Move else PointerEventType.Press
        val lifted = fingers[id]
        if (at != null) fingers[id] = at
        scene.sendPointerEvent(
            type,
            fingers.map { (i, p) -> ComposeScenePointer(PointerId(i), if (at == null && i == id) lifted!! else p, !(at == null && i == id), PointerType.Touch) },
            timeMillis = now(),
        )
        if (at == null) fingers -= id
        render()
    }

    /** Where the buttons are, by their text, once the scene has nothing left to draw. */
    fun buttonRects(): Map<String, Rect> {
        var n = 0
        while (scene.hasInvalidations() && n++ < 10) render()
        fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
        return scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
            .mapNotNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.let { t -> t.joinToString("") { it.text } to n.boundsInRoot } }.toMap()
    }

    fun button(label: String): Offset = buttonRects().getValue(label).center

    /** The touch buttons in view, without the shell's own three. */
    fun touchButtons() = buttonRects().keys - setOf("Help", "Debug", "Settings")

    /** Game pixels [x1],[y1] up to [x2],[y2] on the canvas. */
    fun gameRect(x1: Int, y1: Int, x2: Int, y2: Int): Rect {
        val image = CanvasMapping.destRect(w * density, h * density)
        fun x(v: Int) = image.left + v * image.width / 320
        fun y(v: Int) = image.top + v * image.height / 200
        return Rect(x(x1), y(y1), x(x2), y(y2))
    }

    /** Item [i] on the canvas, its mark and label; the box that takes the click goes on to the right. */
    fun itemRect(d: MenuDesc, i: Int): Rect {
        val left = d.x1 + d.boxX1(i)
        val right = left + 0x0B + TextLayout.measure(s.machine.gfx.font(), d.label(i))
        return gameRect(left, d.y1 + d.boxY1(i), right, d.y1 + d.boxY2(i) + 1)
    }

    /** What takes the click for item [i] (`017f:552B`, both ends included). */
    fun itemHitRect(d: MenuDesc, i: Int): Rect =
        gameRect(d.x1 + d.boxX1(i), d.y1 + d.boxY1(i), minOf(d.x1 + d.boxX2(i), d.x2) + 1, minOf(d.y1 + d.boxY2(i), d.y2) + 1)

    fun save(file: File) {
        val png = assertNotNull(scene.render(1_000_000_000_000).encodeToData(EncodedImageFormat.PNG))
        file.writeBytes(png.bytes)
    }
}
