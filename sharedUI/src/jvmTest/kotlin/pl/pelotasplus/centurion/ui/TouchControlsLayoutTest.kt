package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TouchControlsLayoutTest {
    private val phoneSizes = listOf(
        360 to 640,
        640 to 360,
        800 to 360,
    )

    private val shellLabels = listOf("Help", "Debug", "Settings")

    private fun collectNodes(root: SemanticsNode, out: MutableList<SemanticsNode> = mutableListOf()): List<SemanticsNode> {
        out += root
        root.children.forEach { collectNodes(it, out) }
        return out
    }

    private fun nodeText(node: SemanticsNode): String? =
        node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun findByText(scene: ImageComposeScene, label: String, merged: Boolean = true): SemanticsNode? {
        for (owner in scene.semanticsOwners) {
            val root = if (merged) owner.rootSemanticsNode else owner.unmergedRootSemanticsNode
            val match = collectNodes(root).firstOrNull { nodeText(it) == label }
            if (match != null) return match
        }
        return null
    }

    private fun textLayoutOf(scene: ImageComposeScene, label: String): TextLayoutResult {
        val node = assertNotNull(findByText(scene, label, merged = false), "missing unmerged text node '$label'")
        val results = mutableListOf<TextLayoutResult>()
        val action = assertNotNull(
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action,
            "missing GetTextLayoutResult on '$label'",
        )
        assertTrue(action.invoke(results), "GetTextLayoutResult returned false for '$label'")
        return results.single()
    }

    private fun assertSingleLineFits(scene: ImageComposeScene, label: String, buttonRect: Rect, ctx: String) {
        val textNode = assertNotNull(findByText(scene, label, merged = false), "$ctx: missing text node '$label'")
        val layout = textLayoutOf(scene, label)
        assertEquals(1, layout.lineCount, "$ctx: '$label' wrapped to ${layout.lineCount} lines")
        val lineWidth = layout.getLineRight(0) - layout.getLineLeft(0)
        assertTrue(lineWidth > 0f, "$ctx: '$label' has empty line width $lineWidth")
        assertTrue(
            layout.size.width.toFloat() >= lineWidth - 0.5f,
            "$ctx: '$label' text box width ${layout.size.width} < rendered line width $lineWidth",
        )
        val textRect = textNode.boundsInRoot
        assertTrue(
            textRect.width >= lineWidth - 0.5f && textRect.height > 0f,
            "$ctx: '$label' text bounds $textRect too narrow for line width $lineWidth",
        )
        assertTrue(
            textRect.left >= buttonRect.left - 0.5f && textRect.right <= buttonRect.right + 0.5f &&
                textRect.top >= buttonRect.top - 0.5f && textRect.bottom <= buttonRect.bottom + 0.5f,
            "$ctx: '$label' text bounds $textRect exceed button bounds $buttonRect",
        )
    }

    private fun overlaps(a: Rect, b: Rect): Boolean {
        val eps = 0.5f
        return a.left < b.right - eps && a.right > b.left + eps && a.top < b.bottom - eps && a.bottom > b.top + eps
    }

    private fun assertInsideViewport(label: String, rect: Rect, widthPx: Float, heightPx: Float, ctx: String) {
        assertTrue(rect.width > 0f && rect.height > 0f, "$ctx: '$label' has empty bounds $rect")
        assertTrue(rect.left >= -0.5f, "$ctx: '$label' clips left edge ($rect)")
        assertTrue(rect.top >= -0.5f, "$ctx: '$label' clips top edge ($rect)")
        assertTrue(rect.right <= widthPx + 0.5f, "$ctx: '$label' clips right edge ($rect, viewport $widthPx)")
        assertTrue(rect.bottom <= heightPx + 0.5f, "$ctx: '$label' clips bottom edge ($rect, viewport $heightPx)")
    }

    private fun unionRect(rects: List<Rect>): Rect = Rect(
        left = rects.minOf { it.left },
        top = rects.minOf { it.top },
        right = rects.maxOf { it.right },
        bottom = rects.maxOf { it.bottom },
    )

    private fun withChromeScene(
        widthDp: Int,
        heightDp: Int,
        density: Float = 1f,
        context: InputContext,
        touchControls: Boolean,
        post: (GameAction) -> Unit = {},
        block: (ImageComposeScene, Image) -> Unit,
    ) {
        val widthPx = (widthDp * density).toInt()
        val heightPx = (heightDp * density).toInt()
        val scene = ImageComposeScene(
            width = widthPx,
            height = heightPx,
            density = Density(density),
        ) {
            val touchPress = TouchPress()
            val showTextEntry = textEntryVisible(context, touchControls)
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF141820))) {
                    // Neutral 4:3 viewport placeholder (no game graphics) for visual layout clarity.
                    Box(Modifier.fillMaxSize().background(Color(0xFF1B2430)))
                    ShellChrome(
                        context = context,
                        touchControls = touchControls,
                        showTextEntry = showTextEntry,
                        touchPress = touchPress,
                        post = post,
                        onTypeAnswer = {},
                        onToggleHelp = {},
                        onToggleDebug = {},
                        onToggleSettings = {},
                        textEntry = {
                            Surface(Modifier.width(240.dp).height(56.dp), shape = MaterialTheme.shapes.small) {
                                Box(Modifier.fillMaxSize()) { Text(textEntryLabel(context)) }
                            }
                        },
                    )
                }
            }
        }
        try {
            val img = scene.render(0L)
            block(scene, img)
        } finally {
            scene.close()
        }
    }

    @Test
    fun seaDuelTouchButtonsWrapVisibleSingleLineAndNeverOverlapShellRow() {
        val actions = overlayActions(InputContext.SeaDuel, touch = true)
        val holdables = setOf(OAR_UP, OAR_DOWN, TURN_LEFT, TURN_RIGHT)
        val evidenceDir = System.getenv("CENTURION_EVIDENCE_DIR")?.takeIf { it.isNotBlank() }?.let(::File)

        for ((widthDp, heightDp) in phoneSizes) {
            val density = if (evidenceDir != null) 2f else 1f
            val ctx = "SeaDuel ${widthDp}x${heightDp}dp"
            withChromeScene(
                widthDp = widthDp,
                heightDp = heightDp,
                density = density,
                context = InputContext.SeaDuel,
                touchControls = true,
            ) { scene, img ->
                val widthPx = widthDp * density
                val heightPx = heightDp * density

                val shellBounds = shellLabels.map { label ->
                    val node = assertNotNull(findByText(scene, label), "$ctx: missing shell button '$label'")
                    val rect = node.boundsInRoot
                    assertInsideViewport(label, rect, widthPx, heightPx, ctx)
                    assertSingleLineFits(scene, label, rect, ctx)
                    rect
                }
                val shellRowRect = unionRect(shellBounds)

                val touchBounds = actions.map { label ->
                    val node = assertNotNull(findByText(scene, label), "$ctx: missing touch button '$label'")
                    val rect = node.boundsInRoot
                    assertInsideViewport(label, rect, widthPx, heightPx, ctx)
                    assertSingleLineFits(scene, label, rect, ctx)

                    if (label in holdables) {
                        val widthInDp = rect.width / density
                        val heightInDp = rect.height / density
                        assertTrue(
                            widthInDp >= 48f - 0.5f && heightInDp >= 48f - 0.5f,
                            "$ctx: holdable '$label' touch target ${widthInDp}x${heightInDp}dp < 48dp",
                        )
                    }

                    assertFalse(
                        overlaps(rect, shellRowRect),
                        "$ctx: touch button '$label' ($rect) overlaps Help/Debug/Settings row ($shellRowRect)",
                    )
                    label to rect
                }

                // No pair of touch buttons overlaps.
                for (i in touchBounds.indices) {
                    for (j in i + 1 until touchBounds.size) {
                        val (aLabel, aRect) = touchBounds[i]
                        val (bLabel, bRect) = touchBounds[j]
                        assertFalse(
                            overlaps(aRect, bRect),
                            "$ctx: '$aLabel' ($aRect) overlaps '$bLabel' ($bRect)",
                        )
                    }
                }

                // Portrait 360dp wide must wrap onto multiple rows rather than crushing buttons into one row.
                if (widthDp == 360) {
                    val distinctRows = touchBounds.map { (_, r) -> (r.top / density).toInt() }.toSet()
                    assertTrue(
                        distinctRows.size >= 2,
                        "$ctx: expected wrapped rows at 360dp portrait, got row tops $distinctRows",
                    )
                }

                if (evidenceDir != null) {
                    evidenceDir.mkdirs()
                    val png = assertNotNull(img.encodeToData(EncodedImageFormat.PNG))
                    File(evidenceDir, "task-9-touch-${widthDp}x${heightDp}-after.png").writeBytes(png.bytes)
                }
            }
        }
    }

    @Test
    fun touchButtonsNeverOverlapShellRowInAnyContext() {
        for (inputContext in InputContext.entries) {
            val actions = overlayActions(inputContext, touch = true)
            for ((widthDp, heightDp) in phoneSizes) {
                val ctx = "$inputContext ${widthDp}x${heightDp}dp"
                withChromeScene(
                    widthDp = widthDp,
                    heightDp = heightDp,
                    context = inputContext,
                    touchControls = true,
                ) { scene, _ ->
                    val shellRowRect = unionRect(
                        shellLabels.map { label ->
                            assertNotNull(findByText(scene, label), "$ctx: missing shell button '$label'").boundsInRoot
                        },
                    )
                    for (label in actions) {
                        val node = assertNotNull(findByText(scene, label), "$ctx: missing touch button '$label'")
                        val rect = node.boundsInRoot
                        assertInsideViewport(label, rect, widthDp.toFloat(), heightDp.toFloat(), ctx)
                        assertFalse(
                            overlaps(rect, shellRowRect),
                            "$ctx: '$label' ($rect) overlaps Help/Debug/Settings ($shellRowRect)",
                        )
                    }
                }
            }
        }
    }

    @Test
    fun holdableDirectionButtonShowsVisiblePressedStateAndPostsDirection() {
        val posted = mutableListOf<GameAction>()
        withChromeScene(
            widthDp = 360,
            heightDp = 640,
            context = InputContext.SeaDuel,
            touchControls = true,
            post = { posted += it },
        ) { scene, unpressedImg ->
            val node = assertNotNull(findByText(scene, OAR_UP), "missing '$OAR_UP'")
            val rect = node.boundsInRoot
            val beforePixels = readRegionPixels(unpressedImg, rect)

            val center = Offset((rect.left + rect.right) / 2f, (rect.top + rect.bottom) / 2f)
            scene.sendPointerEvent(PointerEventType.Press, center, timeMillis = 10L)
            val pressedImg = scene.render(16_000_000L)
            assertEquals(listOf<GameAction>(GameAction.Direction(8, pressed = true)), posted)

            val pressedPixels = readRegionPixels(pressedImg, rect)
            assertFalse(
                beforePixels.contentEquals(pressedPixels),
                "holding '$OAR_UP' must visibly change its rendered appearance",
            )

            scene.sendPointerEvent(PointerEventType.Release, center, timeMillis = 100L)
            val releasedImg = scene.render(120_000_000L)
            assertEquals(
                listOf<GameAction>(GameAction.Direction(8, pressed = true), GameAction.Direction(8, pressed = false)),
                posted,
            )

            val afterPixels = readRegionPixels(releasedImg, rect)
            assertTrue(
                beforePixels.contentEquals(afterPixels),
                "releasing '$OAR_UP' must restore its unpressed appearance",
            )
        }
    }

    @Test
    fun desktopWithoutTouchControlsKeepsShellRowAtBottomRight() {
        withChromeScene(
            widthDp = 800,
            heightDp = 600,
            context = InputContext.SeaDuel,
            touchControls = false,
        ) { scene, _ ->
            for (label in overlayActions(InputContext.SeaDuel, touch = true)) {
                assertEquals(null, findByText(scene, label), "desktop must not show touch button '$label'")
            }
            val shellRect = unionRect(
                shellLabels.map { label ->
                    assertNotNull(findByText(scene, label), "missing shell button '$label'").boundsInRoot
                },
            )
            assertTrue(shellRect.bottom >= 600f - 24f, "desktop shell row should stay at bottom ($shellRect)")
            assertTrue(shellRect.right >= 800f - 24f, "desktop shell row should stay at right ($shellRect)")
            assertTrue(shellRect.top > 300f, "desktop shell row should remain in bottom half ($shellRect)")
        }
    }

    private fun readRegionPixels(img: Image, rect: Rect): ByteArray {
        val x = rect.left.toInt().coerceIn(0, img.width - 1)
        val y = rect.top.toInt().coerceIn(0, img.height - 1)
        val w = (rect.right.toInt() - x).coerceIn(1, img.width - x)
        val h = (rect.bottom.toInt() - y).coerceIn(1, img.height - y)
        val info = ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.PREMUL)
        val bmp = Bitmap().apply { allocPixels(info) }
        assertTrue(img.readPixels(bmp, x, y), "readPixels failed for $rect")
        return assertNotNull(bmp.readPixels(), "Bitmap.readPixels returned null")
    }
}
