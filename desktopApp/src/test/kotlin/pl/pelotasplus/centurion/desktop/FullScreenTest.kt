package pl.pelotasplus.centurion.desktop

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import pl.pelotasplus.centurion.ui.FileSettingsStore
import pl.pelotasplus.centurion.ui.MemorySettingsStore
import pl.pelotasplus.centurion.ui.Settings
import pl.pelotasplus.centurion.ui.SettingsStore
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

@OptIn(InternalComposeUiApi::class)
class FullScreenTest {
    private val root = Files.createTempDirectory("centurion-full-screen-test").toFile()

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private val clock = TestTimeSource()
    private fun screen(settings: SettingsStore) = FullScreen(firstWindow(settings), settings, clock)

    private fun FullScreen.key(key: Key, down: Boolean, chord: Boolean = false): Boolean =
        onKey(KeyEvent(key, if (down) KeyEventType.KeyDown else KeyEventType.KeyUp, isCtrlPressed = chord, isMetaPressed = chord))

    /** [placement] set from outside is what the green button and the system do. */
    @Test
    fun everyChangeIsKeptAndComesBack() = runBlocking {
        val file = File(root, "settings.txt")
        val settings = FileSettingsStore(file)
        settings.update { it.copy(touchControls = true, dataDir = "/games/centurion") }
        val screen = screen(settings)
        assertEquals(WindowPlacement.Floating, screen.window.placement)
        assertEquals(DpSize(960.dp, 760.dp), screen.window.size)
        val keeper = launch(start = CoroutineStart.UNDISPATCHED) { screen.keep() }
        fun stored() = FileSettingsStore(file).current
        suspend fun settle() {
            Snapshot.sendApplyNotifications()
            repeat(5) { yield() }
        }
        settle()
        for (on in listOf(true, false)) {
            clock += 1.seconds
            screen.toggle()
            settle()
            assertEquals(Settings(touchControls = true, dataDir = "/games/centurion", fullScreen = on), stored(), "by the game")
        }
        for (on in listOf(true, false, true)) {
            screen.window.placement = if (on) WindowPlacement.Fullscreen else WindowPlacement.Floating
            settle()
            assertEquals(on, stored().fullScreen, "by the system")
        }
        screen.toggle()
        assertEquals(WindowPlacement.Fullscreen, screen.window.placement, "the system is still at it")
        clock += 1.seconds
        screen.toggle()
        assertEquals(WindowPlacement.Floating, screen.window.placement)
        screen.window.placement = WindowPlacement.Fullscreen
        keeper.cancel()
        assertEquals(WindowPlacement.Fullscreen, firstWindow(FileSettingsStore(file)).placement)
    }

    /** On a Mac the window is reported as maximized, and stays as large as the screen, when the game leaves full screen. */
    @Test
    fun leavingGivesTheSmallWindowBack() = runBlocking {
        val settings = MemorySettingsStore(Settings(fullScreen = true))
        val screen = screen(settings)
        val keeper = launch(start = CoroutineStart.UNDISPATCHED) { screen.keep() }
        suspend fun reported(placement: WindowPlacement): WindowPlacement {
            screen.window.placement = placement
            Snapshot.sendApplyNotifications()
            delay(600)
            return screen.window.placement
        }
        assertEquals(WindowPlacement.Maximized, reported(WindowPlacement.Maximized), "by the player")
        reported(WindowPlacement.Fullscreen)
        clock += 1.seconds
        screen.toggle()
        assertEquals(WindowPlacement.Floating, reported(WindowPlacement.Maximized))
        assertFalse(settings.current.fullScreen)
        Snapshot.sendApplyNotifications()
        delay(50)
        assertEquals(WindowPlacement.Maximized, reported(WindowPlacement.Maximized), "by the player, soon after")
        keeper.cancel()
    }

    /** The system is still changing the window then, and would end in the other state. */
    @Test
    fun aSecondToggleAtOnceIsIgnored() {
        val screen = screen(MemorySettingsStore())
        fun full() = screen.window.placement == WindowPlacement.Fullscreen
        screen.toggle()
        clock += 900.milliseconds
        screen.toggle()
        assertTrue(full())
        clock += 100.milliseconds
        screen.toggle()
        assertFalse(full())
        screen.toggle()
        assertFalse(full())
    }

    /** On the setup screen, where there is no game to take the keys. */
    @Test
    fun theKeysCountOncePerPress() {
        val screen = screen(MemorySettingsStore())
        fun full() = screen.window.placement == WindowPlacement.Fullscreen
        assertTrue(screen.key(Key.F11, down = true))
        assertTrue(screen.key(Key.F11, down = true))
        clock += 1.seconds
        assertTrue(screen.key(Key.F11, down = true))
        assertTrue(full(), "held")
        assertFalse(screen.key(Key.F11, down = false))
        screen.key(Key.F, down = true, chord = true)
        assertFalse(full())
        for (key in listOf(Key.F, Key.Tab, Key.F2, Key.Spacebar)) assertFalse(screen.key(key, down = true), "the screen's own: $key")
        assertFalse(full())
    }
}
