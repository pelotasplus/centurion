package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.unit.Density
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.state.MemorySaveStorage
import kotlin.test.Test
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

    @Test
    fun theAppClosesItsPlayerWhenItLeaves() {
        val scene = ImageComposeScene(320, 200, Density(1f)) {
            CenturionApp("none", noFiles, saves = MemorySaveStorage(), music = music)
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
                "none", noFiles, saves = MemorySaveStorage(), music = music, settings = MemorySettingsStore(Settings(volume = 30)),
            )
        }
        assertEquals(30, music.volume)
        scene.close()
    }

    @Test
    fun aGameInAWindowBehindOthersRuns() {
        val ready = readyOrSkip() ?: return
        val window = Window()
        val scene = ImageComposeScene(320, 200, Density(1f)) {
            CompositionLocalProvider(LocalWindowInfo provides window) {
                CenturionApp("data", ready, saves = MemorySaveStorage(), music = music)
            }
        }
        try {
            var now = 0L
            fun frames() = repeat(5) { now += 14; scene.render(now * 1_000_000) }
            for (focused in listOf(false, true, false)) {
                window.isWindowFocused = focused
                frames()
                assertEquals(emptyList(), output.take().filter { it.startsWith("paused") }, "focused: $focused")
            }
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
