package pl.pelotasplus.centurion.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.nativeKeyCode
import java.awt.event.KeyEvent

// Compose Desktop keys are Key(AWT keyCode, location); Key.Break/Key.Clear are never produced.
private val DESKTOP_KEYS = mapOf(
    Key(KeyEvent.VK_PAUSE, KeyEvent.KEY_LOCATION_STANDARD) to Key.Break,
    // Keypad 5 with NumLock off: Windows VK_CLEAR, X11 VK_BEGIN.
    Key(KeyEvent.VK_CLEAR, KeyEvent.KEY_LOCATION_NUMPAD) to Key.NumPad5,
    Key(KeyEvent.VK_CLEAR, KeyEvent.KEY_LOCATION_STANDARD) to Key.NumPad5,
    // CMP's Key.NumPadDot is VK_PERIOD; AWT sends VK_DECIMAL for keypad '.'.
    Key(KeyEvent.VK_DECIMAL, KeyEvent.KEY_LOCATION_NUMPAD) to Key.NumPadDot,
)

// Keypad-only codes (X11 VK_BEGIN = keypad 5, keypad arrows with NumLock off), whatever location AWT reports.
private val KEYPAD_CODES = mapOf(
    KeyEvent.VK_BEGIN to Key.NumPad5,
    KeyEvent.VK_KP_UP to Key.NumPadDirectionUp,
    KeyEvent.VK_KP_DOWN to Key.NumPadDirectionDown,
    KeyEvent.VK_KP_LEFT to Key.NumPadDirectionLeft,
    KeyEvent.VK_KP_RIGHT to Key.NumPadDirectionRight,
)

internal actual fun platformKey(key: Key): Key = DESKTOP_KEYS[key] ?: KEYPAD_CODES[key.nativeKeyCode] ?: key
