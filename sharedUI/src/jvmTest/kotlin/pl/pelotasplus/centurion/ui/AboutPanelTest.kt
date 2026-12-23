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
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class AboutPanelTest {
    private val about = AboutInfo(
        "1.2.3",
        List(3) { n -> "Library $n" to List(12) { "Paragraph $it of licence $n.\nIt has a second line, and it is long enough for a narrow window." }.joinToString("\n\n") },
    )
    private val intro = "Centurion 1.2.3. A fan remake of Centurion: Defender of Rome (1990). It contains no original game files."

    private inner class Host(val w: Int, val h: Int, fontScale: Float) : AutoCloseable {
        var closed = 0
        private var now = 0L
        private val scene = ImageComposeScene(w, h, Density(1f, fontScale)) { MaterialTheme { AboutPanel(about, { closed++ }) } }

        fun frames(n: Int) = repeat(n) { now += 14; scene.render(now * 1_000_000) }

        private fun nodes(): List<SemanticsNode> {
            fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
            return scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
        }

        /** The texts whose last line is in view, and where they are. */
        fun shown(): Map<String, Offset> = nodes().mapNotNull { n ->
            val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
            val view = n.boundsInRoot
            if (text == null || !n.layoutInfo.isPlaced || view.height <= 0f || view.bottom < n.positionInRoot.y + n.size.height - 0.5f) null else text to view.center
        }.toMap()

        fun finger(type: PointerEventType, at: Offset) {
            scene.sendPointerEvent(
                type, listOf(ComposeScenePointer(PointerId(1), at, type != PointerEventType.Release, PointerType.Touch)), timeMillis = now,
            )
            frames(1)
        }

        fun key(key: Key) {
            for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) scene.sendKeyEvent(KeyEvent(key, type))
            frames(2)
        }

        override fun close() = scene.close()
    }

    /** By finger and by keyboard, to the last line, with Close in view all the time. */
    @Test
    fun everyLicenceCanBeRead() {
        for ((w, h) in listOf(960 to 720, 640 to 450, 640 to 320, 360 to 640)) for (fontScale in listOf(1f, 2f)) for (keys in listOf(true, false)) {
            Host(w, h, fontScale).use { host ->
                val label = "${w}x$h font $fontScale keys $keys"
                host.frames(4)
                assertTrue(intro in host.shown(), "$label: ${host.shown().keys}")
                val seen = LinkedHashSet<String>()
                var n = 0
                while ("Paragraph 11 of licence 2." !in host.shown().keys.joinToString() && n++ < 1000) {
                    val shown = host.shown()
                    seen += shown.keys
                    assertTrue((shown["Close"] ?: Offset(0f, -1f)).y in 0f..h.toFloat(), "$label: Close")
                    if (keys) {
                        host.key(Key.DirectionDown)
                    } else {
                        val from = Offset(w / 2f, h * 0.6f)
                        host.finger(PointerEventType.Press, from)
                        for (i in 1..4) host.finger(PointerEventType.Move, from - Offset(0f, 20f * i))
                        repeat(3) { host.finger(PointerEventType.Move, from - Offset(0f, 80f)) }
                        host.finger(PointerEventType.Release, from - Offset(0f, 80f))
                        host.frames(20)
                    }
                }
                seen += host.shown().keys
                for ((name, text) in about.licences) {
                    assertTrue(name in seen, "$label: $name")
                    val all = seen.joinToString("\n\n")
                    for (paragraph in text.split("\n\n")) assertTrue(paragraph in all, "$label: $name: $paragraph")
                }
                host.finger(PointerEventType.Press, host.shown().getValue("Close"))
                host.finger(PointerEventType.Release, host.shown().getValue("Close"))
                assertEquals(1, host.closed, label)
            }
        }
    }

    @Test
    fun theKeysScroll() = Host(640, 360, 1f).use { host ->
        host.frames(4)
        val top = host.shown().keys
        host.key(Key.PageDown)
        assertTrue(intro !in host.shown(), "${host.shown().keys}")
        host.key(Key.PageUp)
        assertEquals(top, host.shown().keys)
        host.key(Key.MoveEnd)
        assertTrue(host.shown().keys.any { "Paragraph 11 of licence 2." in it })
        host.key(Key.MoveHome)
        assertEquals(top, host.shown().keys)
    }
}
