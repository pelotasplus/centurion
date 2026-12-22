package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import java.io.File
import kotlin.math.abs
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

    @OptIn(ExperimentalComposeUiApi::class)
    private fun findButtonByText(scene: ImageComposeScene, label: String): SemanticsNode? {
        for (owner in scene.semanticsOwners) {
            val match = collectNodes(owner.rootSemanticsNode).firstOrNull {
                nodeText(it) == label && it.config.getOrNull(SemanticsProperties.Role) == Role.Button
            }
            if (match != null) return match
        }
        return null
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun findByRole(scene: ImageComposeScene, role: Role): SemanticsNode? {
        for (owner in scene.semanticsOwners) {
            val match = collectNodes(owner.rootSemanticsNode).firstOrNull {
                it.config.getOrNull(SemanticsProperties.Role) == role
            }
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

    private fun assertShellRowBottomRight(
        shellRowRect: Rect,
        widthPx: Float,
        heightPx: Float,
        density: Float,
        ctx: String,
    ) {
        assertInsideViewport("Help/Debug/Settings", shellRowRect, widthPx, heightPx, ctx)
        assertTrue(
            shellRowRect.bottom >= heightPx - 24f * density,
            "$ctx: shell row should stay at bottom ($shellRowRect, height=$heightPx)",
        )
        assertTrue(
            shellRowRect.right >= widthPx - 24f * density,
            "$ctx: shell row should stay at right ($shellRowRect, width=$widthPx)",
        )
        assertTrue(
            shellRowRect.top > heightPx / 2f,
            "$ctx: shell row should stay in bottom half ($shellRowRect, height=$heightPx)",
        )
    }

    private fun assertAbove(upperLabel: String, upper: Rect, lowerLabel: String, lower: Rect, ctx: String) {
        assertTrue(
            upper.bottom <= lower.top + 0.5f,
            "$ctx: '$upperLabel' ($upper) must sit above '$lowerLabel' ($lower)",
        )
        assertFalse(
            overlaps(upper, lower),
            "$ctx: '$upperLabel' ($upper) overlaps '$lowerLabel' ($lower)",
        )
    }

    private fun assertHorizontallyCentered(label: String, rect: Rect, widthPx: Float, density: Float, ctx: String) {
        val center = (rect.left + rect.right) / 2f
        val target = widthPx / 2f
        assertTrue(
            abs(center - target) <= 2f * density,
            "$ctx: '$label' ($rect) is not horizontally centered (center=$center, viewportCenter=$target)",
        )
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
        actionStarted: () -> Boolean = { false },
        post: (GameAction) -> Unit = {},
        panels: @Composable () -> Unit = {},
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
                        actionStarted = actionStarted(),
                        post = post,
                        onTypeAnswer = {},
                        onToggleHelp = {},
                        onToggleDebug = {},
                        onToggleSettings = {},
                        panels = panels,
                        textEntry = {
                            Surface(
                                Modifier.width(240.dp).height(56.dp).semantics(mergeDescendants = true) {},
                                shape = MaterialTheme.shapes.small,
                            ) {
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
    fun seaDuelTouchButtonsWrapVisibleSingleLineAndNeverOverlapShellRow() = assertHoldableLayout(
        InputContext.SeaDuel, setOf(OAR_UP, OAR_DOWN, TURN_LEFT, TURN_RIGHT), densities = listOf(1f), evidence = "task-9-touch",
    )

    @Test
    fun chariotRaceTouchButtonsWrapVisibleSingleLineAndNeverOverlapShellRow() = assertHoldableLayout(
        InputContext.ChariotRace, setOf(TURN_LEFT, TURN_RIGHT, BRAKE, WHIP, LASH_LEFT, LASH_RIGHT), densities = listOf(1f, 2f), evidence = null,
    )

    private fun assertHoldableLayout(context: InputContext, holdables: Set<String>, densities: List<Float>, evidence: String?) {
        val actions = overlayActions(context, touch = true, actionStarted = true)
        assertEquals(7, actions.size)
        val evidenceDir = System.getenv("CENTURION_EVIDENCE_DIR")?.takeIf { it.isNotBlank() && evidence != null }?.let(::File)

        for ((widthDp, heightDp) in phoneSizes) for (density in if (evidenceDir != null) listOf(2f) else densities) {
            val ctx = "$context x$density ${widthDp}x${heightDp}dp"
            withChromeScene(
                widthDp = widthDp,
                heightDp = heightDp,
                density = density,
                context = context,
                touchControls = true,
                actionStarted = { true },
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
                assertShellRowBottomRight(shellRowRect, widthPx, heightPx, density, ctx)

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

                    assertAbove(label, rect, "Help/Debug/Settings", shellRowRect, ctx)
                    label to rect
                }

                assertHorizontallyCentered(
                    "$context touch buttons",
                    unionRect(touchBounds.map { it.second }),
                    widthPx,
                    density,
                    ctx,
                )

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
                    File(evidenceDir, "$evidence-${widthDp}x${heightDp}-after.png").writeBytes(png.bytes)
                }
            }
        }
    }

    /** Nothing else on the screen changes here: the buttons must follow the session by themselves, both ways. */
    @Test
    fun Q_RACE_06_steeringButtonsStayFromTheStartOfTheTrackToTheEndOfTheRace() {
        var relative = false
        val s = TestSessions.session(TestSessions::keypadDs).also {
            it.machine.context = InputContext.ChariotRace
            it.liveProvider = { relative }
        }
        var now = 0L
        val steering = listOf(TURN_LEFT, TURN_RIGHT, BRAKE, WHIP, LASH_LEFT, LASH_RIGHT)
        s.onFrame(0)
        withChromeScene(360, 640, context = InputContext.ChariotRace, touchControls = true, actionStarted = { s.actionStarted }, post = s::post) { scene, _ ->
            fun step(on: Boolean, context: InputContext = InputContext.ChariotRace) {
                relative = on
                s.machine.context = context
                repeat(3) { now += 14; s.onFrame(now) }
                // A state change may reach the composition one frame later; the scene says so.
                var n = 0
                do scene.render(now * 1_000_000) while (scene.hasInvalidations() && n++ < 10)
            }
            fun assertShown(on: Boolean, label: String) {
                for (b in steering) assertEquals(on, findByText(scene, b) != null, "$label: $b")
                assertNotNull(findByText(scene, CANCEL), label)
            }
            fun places() = (steering + CANCEL).map { findByText(scene, it)?.boundsInRoot }
            assertShown(false, "preparation")
            step(true)
            assertShown(true, "track")
            val places = places()
            val at = assertNotNull(findByText(scene, WHIP)).boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = now)
            step(true)
            assertEquals(8, s.machine.ds.u8(0xA2))
            step(false)
            assertShown(true, "after the track")
            assertEquals(places, places(), "after the track")
            assertEquals(0, s.machine.ds.u8(0xA2), "let go")
            scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = now)
            step(false)
            assertShown(true, "finger up")
            assertEquals(0, s.machine.ds.u8(0xA2), "finger up")
            step(false, InputContext.StrategicMap)
            assertShown(false, "race over")
            step(false)
            assertShown(false, "the next preparation")
            step(true)
            assertShown(true, "the next track")
            assertEquals(0, s.machine.ds.u8(0xA2))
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
                    val widthPx = widthDp.toFloat()
                    val heightPx = heightDp.toFloat()
                    val shellRowRect = unionRect(
                        shellLabels.map { label ->
                            val rect = assertNotNull(
                                findByText(scene, label),
                                "$ctx: missing shell button '$label'",
                            ).boundsInRoot
                            assertInsideViewport(label, rect, widthPx, heightPx, ctx)
                            rect
                        },
                    )
                    assertShellRowBottomRight(shellRowRect, widthPx, heightPx, density = 1f, ctx)

                    val touchRects = actions.map { label ->
                        val node = assertNotNull(findByText(scene, label), "$ctx: missing touch button '$label'")
                        val rect = node.boundsInRoot
                        assertInsideViewport(label, rect, widthPx, heightPx, ctx)
                        assertAbove(label, rect, "Help/Debug/Settings", shellRowRect, ctx)
                        rect
                    }
                    val touchGroupRect = unionRect(touchRects)
                    assertHorizontallyCentered("$inputContext touch buttons", touchGroupRect, widthPx, density = 1f, ctx)

                    if (textEntryVisible(inputContext, touch = true)) {
                        val fieldLabel = textEntryLabel(inputContext)
                        val fieldRect = assertNotNull(
                            findByText(scene, fieldLabel),
                            "$ctx: missing text entry '$fieldLabel'",
                        ).boundsInRoot
                        assertInsideViewport(fieldLabel, fieldRect, widthPx, heightPx, ctx)
                        assertHorizontallyCentered(fieldLabel, fieldRect, widthPx, density = 1f, ctx)
                        assertAbove(fieldLabel, fieldRect, "Help/Debug/Settings", shellRowRect, ctx)
                        assertAbove(fieldLabel, fieldRect, "touch buttons", touchGroupRect, ctx)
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
        val sizes = listOf(800 to 600) + phoneSizes
        for ((widthDp, heightDp) in sizes) {
            val ctx = "touch=false ${widthDp}x${heightDp}dp"
            withChromeScene(
                widthDp = widthDp,
                heightDp = heightDp,
                context = InputContext.SeaDuel,
                touchControls = false,
                panels = { Panel("Paused", "Press Pause to continue.") },
            ) { scene, _ ->
                for (label in overlayActions(InputContext.SeaDuel, touch = true)) {
                    assertEquals(null, findByText(scene, label), "$ctx: must not show touch button '$label'")
                }
                val shellRect = unionRect(
                    shellLabels.map { label ->
                        assertNotNull(findButtonByText(scene, label), "$ctx: missing shell button '$label'").boundsInRoot
                    },
                )
                assertShellRowBottomRight(shellRect, widthDp.toFloat(), heightDp.toFloat(), density = 1f, ctx)
                val pausedRect = assertNotNull(findByText(scene, "Paused"), "$ctx: missing Paused panel").boundsInRoot
                assertInsideViewport("Paused", pausedRect, widthDp.toFloat(), heightDp.toFloat(), ctx)
                assertAbove("Paused", pausedRect, "Help/Debug/Settings", shellRect, ctx)
            }
        }
    }

    @Test
    fun openPanelSitsAboveShellRowDrawsOnTopAndStaysUsableWithTouchControls() = assertPanelsOnTop(InputContext.SeaDuel, RETREAT)

    @Test
    fun openPanelsDrawOnTopOfTheChariotRaceButtons() = assertPanelsOnTop(InputContext.ChariotRace, CANCEL)

    /** [covered]: the last touch button, which open panels cover. */
    private fun assertPanelsOnTop(context: InputContext, covered: String) {
        val noData = object : DataSource {
            override fun read(name: String): ByteArray? = null
            override fun list(): List<String> = emptyList()
        }
        for ((widthDp, heightDp) in phoneSizes) {
            val widthPx = widthDp.toFloat()
            val heightPx = heightDp.toFloat()

            // Verify all four real panels (Paused, Help, Debug, Settings) keep shell bar at BottomEnd and sit above it.
            val panelSpecs = listOf<Pair<String, @Composable () -> Unit>>(
                "Paused" to { Panel("Paused", "Press Pause to continue.") },
                "Keys: ${contextLabel(context)}" to { KeyboardHelpOverlay(context) },
                "Debug" to { Panel("Debug", "tick 0\ncontext $context") },
            )
            for ((title, panelContent) in panelSpecs) {
                val ctx = "$context+$title ${widthDp}x${heightDp}dp"
                withChromeScene(
                    widthDp = widthDp,
                    heightDp = heightDp,
                    context = context,
                    touchControls = true,
                    actionStarted = { true },
                    panels = panelContent,
                ) { scene, _ ->
                    val shellRect = unionRect(
                        shellLabels.map { label ->
                            assertNotNull(findButtonByText(scene, label), "$ctx: missing shell button '$label'").boundsInRoot
                        },
                    )
                    assertShellRowBottomRight(shellRect, widthPx, heightPx, density = 1f, ctx)
                    val titleRect = assertNotNull(findByText(scene, title), "$ctx: missing panel '$title'").boundsInRoot
                    assertAbove(title, titleRect, "Help/Debug/Settings", shellRect, ctx)
                }
            }

            // Real SettingsPanel covering the touch buttons: draws on top, and its Touch controls Switch
            // stays usable without triggering covered touch buttons.
            var baselineImg: Image? = null
            var coveredRect = Rect.Zero
            withChromeScene(
                widthDp = widthDp,
                heightDp = heightDp,
                context = context,
                touchControls = true,
                actionStarted = { true },
            ) { scene, img ->
                coveredRect = assertNotNull(findButtonByText(scene, covered)).boundsInRoot
                baselineImg = img
            }

            // Non-interactive Debug panel drawn over covered touch button region: draws on top and blocks pointer events.
            val debugPosted = mutableListOf<GameAction>()
            val debugCtx = "$context+DebugCover ${widthDp}x${heightDp}dp"
            withChromeScene(
                widthDp = widthDp,
                heightDp = heightDp,
                context = context,
                touchControls = true,
                actionStarted = { true },
                post = { debugPosted += it },
                panels = { Panel("Debug", "tick 0\ncontext $context") },
            ) { scene, img ->
                val debugPanelRect = assertNotNull(
                    findByText(scene, "Debug", merged = false)?.parent,
                    "$debugCtx: missing Debug panel node",
                ).boundsInRoot
                if (overlaps(debugPanelRect, coveredRect)) {
                    val intersection = debugPanelRect.intersect(coveredRect)
                    val coveredPixels = readRegionPixels(img, intersection)
                    val baselineIntersectionPixels = readRegionPixels(assertNotNull(baselineImg), intersection)
                    assertFalse(
                        baselineIntersectionPixels.contentEquals(coveredPixels),
                        "$debugCtx: Debug panel must draw on top of covered '$covered' region $intersection",
                    )
                    val hitPoint = Offset(
                        (intersection.left + intersection.right) / 2f,
                        (intersection.top + intersection.bottom) / 2f,
                    )
                    scene.sendPointerEvent(PointerEventType.Press, hitPoint, timeMillis = 10L)
                    scene.sendPointerEvent(PointerEventType.Release, hitPoint, timeMillis = 40L)
                    scene.render(50_000_000L)
                    assertEquals(
                        emptyList(),
                        debugPosted,
                        "$debugCtx: tapping Debug panel surface over '$covered' ($hitPoint) must not trigger touch button",
                    )
                }
            }

            val state = ShellState(noData, "test-data", touchControls = true) { LoadResult.Ready(emptyMap()) }
            val posted = mutableListOf<GameAction>()
            val settingsCtx = "$context+Settings ${widthDp}x${heightDp}dp"
            withChromeScene(
                widthDp = widthDp,
                heightDp = heightDp,
                context = context,
                touchControls = true,
                actionStarted = { true },
                post = { posted += it },
                panels = { SettingsPanel(state) },
            ) { scene, img ->
                val shellRect = unionRect(
                    shellLabels.map { label ->
                        assertNotNull(findButtonByText(scene, label), "$settingsCtx: missing shell button '$label'").boundsInRoot
                    },
                )
                assertShellRowBottomRight(shellRect, widthPx, heightPx, density = 1f, settingsCtx)

                val settingsPanelRect = assertNotNull(
                    findByText(scene, "Settings", merged = false)?.parent,
                    "$settingsCtx: missing Settings panel node",
                ).boundsInRoot
                assertInsideViewport("Settings", settingsPanelRect, widthPx, heightPx, settingsCtx)
                assertAbove("Settings", settingsPanelRect, "Help/Debug/Settings", shellRect, settingsCtx)

                if (overlaps(settingsPanelRect, coveredRect)) {
                    val intersection = settingsPanelRect.intersect(coveredRect)
                    val coveredPixels = readRegionPixels(img, intersection)
                    val baselineIntersectionPixels = readRegionPixels(assertNotNull(baselineImg), intersection)
                    assertFalse(
                        baselineIntersectionPixels.contentEquals(coveredPixels),
                        "$settingsCtx: Settings panel must draw on top of covered '$covered' region $intersection",
                    )
                }

                // Tapping the Switch inside SettingsPanel works and does not trigger touch buttons underneath.
                val switchNode = assertNotNull(findByRole(scene, Role.Switch), "$settingsCtx: missing Touch controls Switch")
                val switchRect = switchNode.boundsInRoot
                assertInsideViewport("Touch controls Switch", switchRect, widthPx, heightPx, settingsCtx)
                assertAbove("Touch controls Switch", switchRect, "Help/Debug/Settings", shellRect, settingsCtx)
                val switchCenter = Offset(
                    (switchRect.left + switchRect.right) / 2f,
                    (switchRect.top + switchRect.bottom) / 2f,
                )
                assertTrue(state.touchControls)
                scene.sendPointerEvent(PointerEventType.Press, switchCenter, timeMillis = 100L)
                scene.sendPointerEvent(PointerEventType.Release, switchCenter, timeMillis = 130L)
                scene.render(150_000_000L)
                assertFalse(state.touchControls, "$settingsCtx: tapping Touch controls Switch in SettingsPanel must toggle it")
                assertEquals(emptyList(), posted, "$settingsCtx: tapping Switch must not trigger touch controls")
            }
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
