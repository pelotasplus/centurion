package pl.pelotasplus.centurion.ui

import androidx.compose.ui.input.key.Key
import pl.pelotasplus.centurion.input.GameAction
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals

/** Keys as Compose Desktop builds them from AWT: Key(keyCode, location). */
class HostKeysDesktopTest {
    private val numpad = KeyEvent.KEY_LOCATION_NUMPAD

    @Test
    fun awtPauseTogglesPause() {
        assertEquals(HostInput.Shell(ShellAction.Pause), HostKeys.map(Key(KeyEvent.VK_PAUSE, KeyEvent.KEY_LOCATION_STANDARD), 0, true))
    }

    @Test
    fun keypadFiveWithNumLockOff() {
        val kp5 = HostInput.Game(GameAction.Key(0x4C, 0, true))
        assertEquals(kp5, HostKeys.map(Key(KeyEvent.VK_CLEAR, numpad), 0xFFFF, true))
        assertEquals(kp5, HostKeys.map(Key(KeyEvent.VK_CLEAR, KeyEvent.KEY_LOCATION_STANDARD), 0xFFFF, true))
        assertEquals(kp5, HostKeys.map(Key(KeyEvent.VK_BEGIN, numpad), 0xFFFF, true))
    }

    @Test
    fun x11KeypadArrows() {
        assertEquals(HostInput.Game(GameAction.Key(0x48, 0, true)), HostKeys.map(Key(KeyEvent.VK_KP_UP, numpad), 0xFFFF, true))
        assertEquals(HostInput.Game(GameAction.Key(0x50, 0, true)), HostKeys.map(Key(KeyEvent.VK_KP_DOWN, numpad), 0xFFFF, true))
        assertEquals(HostInput.Game(GameAction.Key(0x4B, 0, true)), HostKeys.map(Key(KeyEvent.VK_KP_LEFT, numpad), 0xFFFF, true))
        assertEquals(HostInput.Game(GameAction.Key(0x4D, 0, true)), HostKeys.map(Key(KeyEvent.VK_KP_RIGHT, numpad), 0xFFFF, true))
    }

    @Test
    fun awtKeypadDecimalIsNumPadDot() {
        // CMP maps Key.NumPadDot to VK_PERIOD; AWT sends VK_DECIMAL for the keypad '.'.
        assertEquals(HostInput.Game(GameAction.Key(0x53, '.'.code, true, HostKeys.FLAG_NUMLOCK)), HostKeys.map(Key(KeyEvent.VK_DECIMAL, numpad), '.'.code, true))
        assertEquals(HostInput.Game(GameAction.Key(0x53, 0, true)), HostKeys.map(Key(KeyEvent.VK_DELETE, numpad), 0xFFFF, true))
    }

    @Test
    fun keypadOnlyCodesMatchAnyLocation() {
        val std = KeyEvent.KEY_LOCATION_STANDARD
        assertEquals(HostInput.Game(GameAction.Key(0x4C, 0, true)), HostKeys.map(Key(KeyEvent.VK_BEGIN, std), 0xFFFF, true))
        assertEquals(HostInput.Game(GameAction.Key(0x48, 0, true)), HostKeys.map(Key(KeyEvent.VK_KP_UP, KeyEvent.KEY_LOCATION_UNKNOWN), 0xFFFF, true))
    }

    /** Ctrl+Cmd+F is the Mac's own; F11 belongs to the system there. */
    @Test
    fun fullScreenKeys() {
        val fullScreen = HostInput.Shell(ShellAction.FullScreen)
        val f11 = Key(KeyEvent.VK_F11, KeyEvent.KEY_LOCATION_STANDARD)
        val f = Key(KeyEvent.VK_F, KeyEvent.KEY_LOCATION_STANDARD)
        assertEquals(fullScreen, HostKeys.map(f11, 0xFFFF, true))
        assertEquals(null, HostKeys.map(f11, 0xFFFF, false))
        assertEquals(fullScreen, HostKeys.map(f, 6, true, ctrl = true, meta = true))
        assertEquals(HostInput.Game(GameAction.Key(0x21, 6, true, HostKeys.FLAG_CTRL)), HostKeys.map(f, 6, true, ctrl = true))
        assertEquals(HostInput.Game(GameAction.Key(0x21, 'f'.code, true)), HostKeys.map(f, 'f'.code, true, meta = true))
        // An F held in the game before Ctrl and Cmd still comes up there.
        assertEquals(HostInput.Game(GameAction.Key(0x21, 0, false, HostKeys.FLAG_CTRL)), HostKeys.map(f, 6, false, ctrl = true, meta = true))
    }
}
