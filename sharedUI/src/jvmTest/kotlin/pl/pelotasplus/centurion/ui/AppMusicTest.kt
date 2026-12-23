package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.util.findCaseInsensitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** [CenturionApp] and its player. */
class AppMusicTest {
    private val output = RecordingOutput()
    private val music = output.player()
    private val noFiles = LoadResult.Invalid(listOf("CENT.DAT"), emptyList(), "")

    private class Window : WindowInfo {
        override var isWindowFocused by mutableStateOf(false)
    }

    private fun source(dir: File?) = object : DataSource {
        override fun list() = dir?.list()?.toList().orEmpty()
        override fun read(name: String) = findCaseInsensitive(list(), name)?.let { File(dir, it).readBytes() }
    }

    @Test
    fun theAppClosesItsPlayerWhenItLeaves() {
        val scene = ImageComposeScene(320, 200, Density(1f)) {
            CenturionApp(source(null), "none", noFiles, saves = MemorySaveStorage(), music = music)
        }
        repeat(3) { scene.render(it * 14_000_000L) }
        assertEquals(emptyList(), output.take())
        scene.close()
        assertEquals(listOf("close"), output.take())
    }

    @Test
    fun theRememberedVolumeReachesThePlayer() {
        val scene = ImageComposeScene(320, 200, Density(1f)) {
            CenturionApp(
                source(null), "none", noFiles, saves = MemorySaveStorage(), music = music, settings = MemorySettingsStore(Settings(volume = 30)),
            )
        }
        assertEquals(30, music.volume)
        scene.close()
    }

    @Test
    fun aGameInAWindowBehindOthersStartsPaused() {
        val ready = readyOrSkip() ?: return
        val window = Window()
        val data = source(File(System.getenv("CENTURION_DATA_DIR")))
        val scene = ImageComposeScene(320, 200, Density(1f)) {
            CompositionLocalProvider(LocalWindowInfo provides window) {
                CenturionApp(data, "data", ready, saves = MemorySaveStorage(), music = music)
            }
        }
        try {
            // The shell reports the same a moment later; SessionMusicTest covers the start itself.
            assertEquals(listOf("stop", "paused true"), output.take())
            var now = 0L
            fun frames() = repeat(5) { now += 14; scene.render(now * 1_000_000) }
            frames()
            assertEquals(emptyList(), output.take().filter { it.startsWith("paused") })
            window.isWindowFocused = true
            frames()
            assertEquals(listOf("paused false"), output.take().filter { it.startsWith("paused") })
        } finally {
            scene.close()
        }
    }

    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    @Test
    fun theHintReachesSettings() {
        val ready = readyOrSkip() ?: return
        val data = source(File(System.getenv("CENTURION_DATA_DIR")))
        val scene = ImageComposeScene(640, 480, Density(1f)) {
            CenturionApp(
                data, "data", ready, saves = MemorySaveStorage(), music = MusicPlayer(MusicStatus.Missing, null, null), musicHint = "Do this.",
            )
        }
        try {
            var now = 0L
            fun frames() = repeat(5) { now += 14; scene.render(now * 1_000_000) }
            fun texts(n: SemanticsNode): List<String> =
                n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.children.flatMap(::texts)
            frames()
            scene.sendKeyEvent(KeyEvent(Key.F2, KeyEventType.KeyDown))
            frames()
            assertContains(scene.semanticsOwners.flatMap { texts(it.rootSemanticsNode) }, "Music is not prepared.\nDo this.")
        } finally {
            scene.close()
        }
    }

    @Test
    fun theGameIsTheSameWithAndWithoutMusic() {
        val ready = readyOrSkip() ?: return
        fun play(player: MusicPlayer): ByteArray {
            val s = GameSession(ready, BootOptions(biosTicks = 4), music = player)
            var now = 0L
            s.onFrame(now)
            s.toItalia { n -> repeat(n) { now += 14; s.onFrame(now) } }
            return ByteArray(0x10000) { s.machine.ds.u8(it).toByte() }
        }
        assertContentEquals(play(MusicPlayer.silent()), play(music))
        val songs = output.take().filter { it.startsWith("start") }
        assertEquals(listOf("start 0", "start 1"), songs.take(2))
    }
}
