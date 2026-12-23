package pl.pelotasplus.centurion.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataManifest
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.state.MemorySaveStorage
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class SetupScreenTest {
    private val required = GameDataManifest.required.map { it.name }.sorted()
    private val folder = "/Users/somebody/Games/Centurion"
    private val choose = "Choose the game folder…"
    private val notRemembered = "Your choice will not be remembered: the settings cannot be saved."

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
        repeat(3) { render(it * 14_000_000L) }
        return semanticsOwners.flatMap { all(it.rootSemanticsNode) }
    }

    private fun text(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }

    private fun ImageComposeScene.texts() = nodes().map(::text).filter { it.isNotEmpty() }

    private fun ImageComposeScene.button() = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }

    private fun ImageComposeScene.click(at: Offset) {
        sendPointerEvent(PointerEventType.Press, at)
        sendPointerEvent(PointerEventType.Release, at)
        render(100_000_000L)
    }

    private fun <T> screen(
        reason: SetupReason, onChoose: (() -> Unit)? = {}, busy: Boolean = false, remembers: Boolean = true,
        w: Int = 960, h: Int = 760, use: (ImageComposeScene) -> T,
    ): T {
        val scene = ImageComposeScene(w, h, Density(1f)) { SetupScreen(reason, onChoose, busy, remembers) }
        return try { use(scene) } finally { scene.close() }
    }

    private fun texts(reason: SetupReason, remembers: Boolean = true) = screen(reason, remembers = remembers) { it.texts() }

    @Test
    fun aFirstStartSaysWhatIsNeeded() {
        val texts = texts(SetupReason.FirstStart)
        assertContains(
            texts,
            "Centurion needs the files of the original game (GOG or your own copy). They stay where they are and are only read.",
        )
        assertContains(texts, choose)
        assertFalse(notRemembered in texts)
    }

    @Test
    fun missingFilesAreListed() {
        val texts = texts(SetupReason.Unusable(folder, listOf("BATL.DAT", "CENT.DIR"), emptyList()))
        assertContains(texts, "This folder is not complete: $folder")
        assertEquals(listOf("Missing files", "• BATL.DAT", "• CENT.DIR"), texts.dropWhile { it != "Missing files" }.take(3))
        assertFalse("These files are from another version" in texts)
    }

    @Test
    fun aFolderWithoutAnyOfTheFilesHasNoList() {
        val texts = texts(SetupReason.Unusable(folder, required, emptyList()))
        assertContains(texts, "There are no Centurion files in this folder: $folder")
        assertFalse(texts.any { it == "Missing files" || it.startsWith("•") })
    }

    @Test
    fun wrongFilesAreListed() {
        val title = "These files are from another version"
        val only = texts(SetupReason.Unusable(folder, emptyList(), listOf("CENT.DAT")))
        assertEquals(listOf(title, "• CENT.DAT"), only.dropWhile { it != title }.take(2))
        assertContains(only, "This folder cannot be used: $folder")
        assertFalse(only.any { "not complete" in it || it == "Missing files" })

        val both = texts(SetupReason.Unusable(folder, required - "CENT.DAT", listOf("CENT.DAT")))
        for (text in listOf("This folder is not complete: $folder", "Missing files", title)) assertContains(both, text)
    }

    @Test
    fun aFolderThatIsGoneIsNamed() {
        assertContains(texts(SetupReason.Gone(folder)), "The game folder is not there: $folder")
    }

    @Test
    fun aFolderThatMayNotBeReadIsNamed() {
        assertContains(texts(SetupReason.Unreadable(folder)), "This folder cannot be read: $folder")
    }

    /** At once it would flash at every start. */
    @Test
    fun aLongSearchIsAnnounced() {
        val scene = ImageComposeScene(480, 320) { SearchScreen() }
        try {
            scene.render(0)
            assertEquals(emptyList(), scene.texts())
            Thread.sleep(700)
            scene.render(700_000_000)
            assertEquals(listOf("Looking for the game files…"), scene.texts())
        } finally {
            scene.close()
        }
    }

    @Test
    fun aChoiceThatWillBeForgottenIsAnnouncedBelowTheButton() {
        val texts = texts(SetupReason.FirstStart, remembers = false)
        assertTrue(texts.indexOf(choose) in 0 until texts.indexOf(notRemembered), "$texts")
    }

    /** In the smallest window with the longest lists too. */
    @Test
    fun theButtonChooses() {
        val long = SetupReason.Unusable(folder, required.drop(9), required.take(9))
        for ((w, h) in listOf(960 to 760, 320 to 240)) {
            var chosen = 0
            screen(long, { chosen++ }, w = w, h = h) { it.click(assertNotNull(it.button()).boundsInRoot.center) }
            assertEquals(1, chosen, "$w x $h")
        }
    }

    @Test
    fun whileTheFilesAreCheckedTheButtonWaits() {
        var chosen = 0
        screen(SetupReason.FirstStart, { chosen++ }, busy = true) {
            assertContains(it.texts(), "Checking the files…")
            it.click(assertNotNull(it.button()).boundsInRoot.center)
        }
        assertEquals(0, chosen)
    }

    @Test
    fun withoutAPickerThereIsNoButton() {
        val noData = object : DataSource {
            override fun list() = emptyList<String>()
            override fun read(name: String): ByteArray? = null
        }
        screen(SetupReason.FirstStart, onChoose = null, remembers = false) {
            assertEquals(null, it.button())
            assertFalse(notRemembered in it.texts())
        }
        val scene = ImageComposeScene(960, 760, Density(1f)) {
            CenturionApp(noData, folder, LoadResult.Invalid(listOf("CENT.DAT"), emptyList(), ""), saves = MemorySaveStorage())
        }
        try {
            assertContains(scene.texts(), "This folder is not complete: $folder")
            assertContains(scene.texts(), "• CENT.DAT")
            assertEquals(null, scene.button())
        } finally {
            scene.close()
        }
    }

    /** For the eye. */
    @Test
    fun setupPictures() {
        val dir = System.getenv("CENTURION_EVIDENCE_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        dir.mkdirs()
        fun picture(name: String, reason: SetupReason, busy: Boolean = false, remembers: Boolean = true) {
            for ((w, h) in listOf(960 to 760, 480 to 320)) {
                val scene = ImageComposeScene(w * 2, h * 2, Density(2f)) { SetupScreen(reason, {}, busy, remembers) }
                try {
                    val png = assertNotNull(scene.render(0).encodeToData(EncodedImageFormat.PNG))
                    File(dir, "setup-$name-${w}x$h.png").writeBytes(png.bytes)
                } finally {
                    scene.close()
                }
            }
        }
        picture("first-start", SetupReason.FirstStart)
        picture("busy", SetupReason.FirstStart, busy = true)
        picture("not-remembered", SetupReason.FirstStart, remembers = false)
        picture("gone", SetupReason.Gone(folder))
        picture("no-files", SetupReason.Unusable(folder, required, emptyList()))
        picture("missing", SetupReason.Unusable(folder, required.drop(4), emptyList()))
        picture("wrong", SetupReason.Unusable(folder, emptyList(), listOf("CENT.DAT", "OVL0.OVL")))
        picture("missing-and-wrong", SetupReason.Unusable(folder, required.drop(9), required.take(9)))
    }
}
