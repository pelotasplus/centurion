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
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.util.findCaseInsensitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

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

    /** Also: closing Settings lets the work go on, leaving the app ends it. */
    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    @Test
    fun theButtonReachesSettings() {
        val ready = readyOrSkip() ?: return
        val data = source(File(System.getenv("CENTURION_DATA_DIR")))
        val maker = FakeMusicMaker()
        val scene = ImageComposeScene(640, 480, Density(1f)) {
            CenturionApp(
                data, "data", ready, saves = MemorySaveStorage(), music = MusicPlayer(MusicStatus.Missing, null, null), musicMaker = maker,
            )
        }
        try {
            var now = 0L
            fun frames() = repeat(5) { now += 14; scene.render(now * 1_000_000) }
            fun nodes(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::nodes)
            fun node(text: String) = scene.semanticsOwners.flatMap { nodes(it.rootSemanticsNode) }
                .singleOrNull { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } }
            frames()
            scene.sendKeyEvent(KeyEvent(Key.F2, KeyEventType.KeyDown))
            scene.sendKeyEvent(KeyEvent(Key.F2, KeyEventType.KeyUp))
            frames()
            val at = assertNotNull(node("Make the music")).boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, at)
            scene.sendPointerEvent(PointerEventType.Release, at)
            frames()
            assertEquals(1, maker.runs)
            assertNotNull(node("Making the music: 0 of 17"))
            scene.sendKeyEvent(KeyEvent(Key.F2, KeyEventType.KeyDown))
            frames()
            assertNull(node("Making the music: 0 of 17"), "closed")
            assertFalse(maker.cancelled)
        } finally {
            scene.close()
        }
        assertTrue(maker.cancelled)
    }

    private fun work(maker: MusicMaker, player: MusicPlayer, ready: LoadResult.Ready) = ShellState(
        source(null), "data", ready, music = player, maker = maker, scope = CoroutineScope(Dispatchers.Unconfined),
    )

    /** On the map, with its own song. */
    @Test
    fun musicStartsWithoutARestart() {
        val ready = readyOrSkip() ?: return
        val player = MusicPlayer(MusicStatus.Missing, null, null)
        val s = mapSession(ready, player)
        val maker = FakeMusicMaker()
        val state = work(maker, player, ready)
        var now = 0L
        s.onFrame(now)
        while (s.machine.context != InputContext.StrategicMap) {
            assertTrue(now < 60_000, "no map")
            s.post(GameAction.Confirm)
            repeat(20) { now += 14; s.onFrame(now) }
        }
        state.makeMusic()
        assertEquals(emptyList(), output.take())
        maker.finish(output)
        assertEquals(listOf("start 1"), output.take())
    }

    @Test
    fun makingMusicDoesNotChangeTheGame() {
        val ready = readyOrSkip() ?: return
        fun play(make: Boolean): Triple<List<Byte>, Pair<Int, Int>, Long> {
            val player = MusicPlayer(MusicStatus.Missing, null, null)
            val maker = FakeMusicMaker()
            val state = work(maker, player, ready)
            val s = GameSession(ready, BootOptions(biosTicks = 4), music = player)
            var now = 0L
            var turns = 0
            s.onFrame(now)
            s.toItalia { n ->
                // From the title to the map: the music arrives on the way.
                if (make) when (turns++) {
                    1 -> state.makeMusic()
                    2 -> maker.progress(1, 17)
                    3 -> maker.finish(output)
                }
                repeat(n) { now += 14; s.onFrame(now) }
            }
            if (make) assertEquals(MusicStatus.Ready, state.musicStatus)
            return Triple(List(0x10000) { s.machine.ds.u8(it).toByte() }, s.machine.rng.state(), s.machine.ticks)
        }
        assertEquals(play(make = false), play(make = true))
        assertContains(output.take(), "start 1")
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
