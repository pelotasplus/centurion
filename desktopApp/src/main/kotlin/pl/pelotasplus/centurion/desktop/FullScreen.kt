package pl.pelotasplus.centurion.desktop

import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import kotlinx.coroutines.delay
import pl.pelotasplus.centurion.ui.HostInput
import pl.pelotasplus.centurion.ui.HostKeys
import pl.pelotasplus.centurion.ui.KeyRepeatFilter
import pl.pelotasplus.centurion.ui.SettingsStore
import pl.pelotasplus.centurion.ui.ShellAction
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** As the player left it. */
internal fun firstWindow(settings: SettingsStore) = WindowState(
    placement = if (settings.current.fullScreen) WindowPlacement.Fullscreen else WindowPlacement.Floating,
    size = DpSize(960.dp, 760.dp),
)

/** Whether [window] fills the screen, kept in [settings]. */
internal class FullScreen(val window: WindowState, private val settings: SettingsStore) {
    private val keys = KeyRepeatFilter()

    /** When [toggle] last left the full screen. */
    private var left: TimeMark? = null

    fun toggle() {
        val leave = window.placement == WindowPlacement.Fullscreen
        window.placement = if (leave) WindowPlacement.Floating else WindowPlacement.Fullscreen
        left = if (leave) TimeSource.Monotonic.markNow() else null
    }

    /** Stores every change, also one by the system or the window's own button. */
    suspend fun keep() = snapshotFlow { window.placement }.collect { placement ->
        settings.update { it.copy(fullScreen = placement == WindowPlacement.Fullscreen) }
        // Compose on a Mac may leave the window maximized, as large as the screen was; asked at once, the system ignores it.
        if (placement == WindowPlacement.Maximized && left.let { it != null && it.elapsedNow() < 2.seconds }) {
            delay(400.milliseconds)
            if (window.placement == WindowPlacement.Maximized) window.placement = WindowPlacement.Floating
        }
    }

    /** The full-screen keys, for the screens before the game; the game has its own. */
    fun onKey(e: KeyEvent): Boolean {
        val pressed = e.type == KeyEventType.KeyDown
        val first = keys.firstPress(e.key, pressed)
        val input = HostKeys.map(e.key, 0, pressed, ctrl = e.isCtrlPressed, meta = e.isMetaPressed)
        if (input != HostInput.Shell(ShellAction.FullScreen)) return false
        if (first) toggle()
        return true
    }
}
