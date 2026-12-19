package pl.pelotasplus.centurion.ui

import androidx.compose.ui.input.key.Key
import java.awt.event.KeyEvent

// Compose Desktop keys are Key(AWT keyCode, location); Key.Break/Key.Clear are never produced.
private val DESKTOP_KEYS = mapOf(
    Key(KeyEvent.VK_PAUSE, KeyEvent.KEY_LOCATION_STANDARD) to Key.Break,
    // Keypad 5 with NumLock off: Windows VK_CLEAR, X11 VK_BEGIN.
    Key(KeyEvent.VK_CLEAR, KeyEvent.KEY_LOCATION_NUMPAD) to Key.NumPad5,
    Key(KeyEvent.VK_CLEAR, KeyEvent.KEY_LOCATION_STANDARD) to Key.NumPad5,
    Key(KeyEvent.VK_BEGIN, KeyEvent.KEY_LOCATION_NUMPAD) to Key.NumPad5,
    // CMP's Key.NumPadDot is VK_PERIOD; AWT sends VK_DECIMAL for keypad '.'.
    Key(KeyEvent.VK_DECIMAL, KeyEvent.KEY_LOCATION_NUMPAD) to Key.NumPadDot,
    // X11 keypad arrows with NumLock off.
    Key(KeyEvent.VK_KP_UP, KeyEvent.KEY_LOCATION_NUMPAD) to Key.NumPadDirectionUp,
    Key(KeyEvent.VK_KP_DOWN, KeyEvent.KEY_LOCATION_NUMPAD) to Key.NumPadDirectionDown,
    Key(KeyEvent.VK_KP_LEFT, KeyEvent.KEY_LOCATION_NUMPAD) to Key.NumPadDirectionLeft,
    Key(KeyEvent.VK_KP_RIGHT, KeyEvent.KEY_LOCATION_NUMPAD) to Key.NumPadDirectionRight,
)

internal actual fun platformKey(key: Key): Key = DESKTOP_KEYS[key] ?: key
