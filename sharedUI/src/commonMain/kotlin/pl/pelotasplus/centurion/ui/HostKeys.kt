package pl.pelotasplus.centurion.ui

import androidx.compose.ui.input.key.Key
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.ScanCodes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

enum class ShellAction { Help, Settings, Debug, Pause, FullScreen }

sealed interface HostInput {
    data class Game(val key: GameAction.Key) : HostInput
    data class Shell(val action: ShellAction) : HostInput
}

/** Host key -> original PC key (US set-1 scan, BIOS ASCII, `DS:00A4` flags) or a shell action. */
object HostKeys {
    const val FLAG_SHIFT = 0x02
    const val FLAG_CTRL = 0x04
    const val FLAG_ALT = 0x08
    const val FLAG_NUMLOCK = 0x20
    const val FLAG_CAPSLOCK = 0x40

    /**
     * [codePoint] is the host character (0 if none); lock states are inferred from it
     * (an upper-case letter without Shift = CapsLock, a numpad digit = NumLock).
     * Shell keys map on press only. Ctrl+Cmd+F: on a Mac F11 belongs to the system.
     */
    fun map(
        key: Key,
        codePoint: Int,
        pressed: Boolean,
        shift: Boolean = false,
        ctrl: Boolean = false,
        alt: Boolean = false,
        meta: Boolean = false,
    ): HostInput? {
        val key = platformKey(key)
        SHELL[key]?.let { return if (pressed) HostInput.Shell(it) else null }
        if (pressed && ctrl && meta && key == Key.F) return HostInput.Shell(ShellAction.FullScreen)
        var flags = (if (shift) FLAG_SHIFT else 0) or (if (ctrl) FLAG_CTRL else 0) or (if (alt) FLAG_ALT else 0)
        val cp = codePoint.takeIf { it in 0x20..0x7E }

        PRINTABLE[key]?.let { chars ->
            val scan = ScanCodes.of(chars[0])!!
            val letter = chars[0] in 'a'..'z'
            if (letter && cp != null && cp.toChar().isLetter() && cp.toChar().isUpperCase() != shift) flags = flags or FLAG_CAPSLOCK
            val ascii = when {
                alt -> 0
                ctrl -> if (letter) chars[0] - 'a' + 1 else if (key == Key.Spacebar) 0x20 else 0
                cp != null -> cp
                else -> chars[if (shift) 1 else 0].code
            }
            return game(scan, ascii, pressed, flags)
        }
        // BIOS: Shift+Tab is 0F00; Ctrl/Alt with keypad keys give ASCII 0.
        CONTROL[key]?.let { (scan, ascii) -> return game(scan, if (alt || (shift && key == Key.Tab)) 0 else ascii, pressed, flags) }
        NUMPAD[key]?.let { scan ->
            val digit = cp?.takeIf { it.toChar() in "0123456789." }
            if (digit != null) flags = flags or FLAG_NUMLOCK
            return game(scan, if (ctrl || alt) 0 else digit ?: 0, pressed, flags)
        }
        NUMPAD_SIGN[key]?.let { (scan, ascii) -> return game(scan, if (ctrl || alt) 0 else ascii, pressed, flags) }
        EXTENDED[key]?.let { return game(it, 0, pressed, flags) }
        return null
    }

    private fun game(scan: Int, ascii: Int, pressed: Boolean, flags: Int) =
        HostInput.Game(GameAction.Key(scan, if (pressed) ascii else 0, pressed, flags))

    private val SHELL = mapOf(
        Key.F1 to ShellAction.Help,
        Key.F2 to ShellAction.Settings,
        Key.F11 to ShellAction.FullScreen,
        Key.F12 to ShellAction.Debug,
        Key.Break to ShellAction.Pause,
    )

    /** Unshifted + shifted character; scan from [ScanCodes.of]. */
    private val PRINTABLE: Map<Key, String> = buildMap {
        val letters = listOf(
            Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
            Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
        )
        letters.forEachIndexed { i, k -> put(k, "${'a' + i}${'A' + i}") }
        val digits = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine, Key.Zero)
        digits.forEachIndexed { i, k -> put(k, "${"1234567890"[i]}${"!@#$%^&*()"[i]}") }
        put(Key.Minus, "-_"); put(Key.Equals, "=+")
        put(Key.LeftBracket, "[{"); put(Key.RightBracket, "]}")
        put(Key.Semicolon, ";:"); put(Key.Apostrophe, "'\""); put(Key.Grave, "`~"); put(Key.Backslash, "\\|")
        put(Key.Comma, ",<"); put(Key.Period, ".>"); put(Key.Slash, "/?")
        put(Key.Spacebar, "  ")
    }

    private val CONTROL = mapOf(
        Key.Escape to (ScanCodes.ESC to 0x1B),
        Key.Backspace to (ScanCodes.BACKSPACE to 0x08),
        Key.Tab to (ScanCodes.TAB to 0x09),
        Key.Enter to (ScanCodes.ENTER to 0x0D),
        Key.NumPadEnter to (ScanCodes.ENTER to 0x0D),
    )

    private val NUMPAD = mapOf(
        Key.NumPad7 to ScanCodes.KP7_HOME, Key.NumPad8 to ScanCodes.KP8_UP, Key.NumPad9 to ScanCodes.KP9_PGUP,
        Key.NumPad4 to ScanCodes.KP4_LEFT, Key.NumPad5 to ScanCodes.KP5, Key.NumPad6 to ScanCodes.KP6_RIGHT,
        Key.NumPad1 to ScanCodes.KP1_END, Key.NumPad2 to ScanCodes.KP2_DOWN, Key.NumPad3 to ScanCodes.KP3_PGDN,
        Key.NumPad0 to ScanCodes.INSERT, Key.NumPadDot to ScanCodes.DELETE,
        // NumLock off (desktop).
        Key.NumPadMoveHome to ScanCodes.KP7_HOME, Key.NumPadDirectionUp to ScanCodes.KP8_UP, Key.NumPadPageUp to ScanCodes.KP9_PGUP,
        Key.NumPadDirectionLeft to ScanCodes.KP4_LEFT, Key.NumPadDirectionRight to ScanCodes.KP6_RIGHT,
        Key.NumPadMoveEnd to ScanCodes.KP1_END, Key.NumPadDirectionDown to ScanCodes.KP2_DOWN, Key.NumPadPageDown to ScanCodes.KP3_PGDN,
        Key.NumPadInsert to ScanCodes.INSERT, Key.NumPadDelete to ScanCodes.DELETE,
    )

    private val NUMPAD_SIGN = mapOf(
        Key.NumPadAdd to (ScanCodes.KP_PLUS to '+'.code),
        Key.NumPadSubtract to (ScanCodes.KP_MINUS to '-'.code),
    )

    /** ASCII 0 keys. */
    private val EXTENDED = mapOf(
        Key.DirectionUp to ScanCodes.KP8_UP, Key.DirectionDown to ScanCodes.KP2_DOWN,
        Key.DirectionLeft to ScanCodes.KP4_LEFT, Key.DirectionRight to ScanCodes.KP6_RIGHT,
        Key.MoveHome to ScanCodes.KP7_HOME, Key.PageUp to ScanCodes.KP9_PGUP,
        Key.MoveEnd to ScanCodes.KP1_END, Key.PageDown to ScanCodes.KP3_PGDN,
        Key.Clear to ScanCodes.KP5, Key.Insert to ScanCodes.INSERT, Key.Delete to ScanCodes.DELETE,
        Key.F3 to 0x3D, Key.F4 to 0x3E, Key.F5 to 0x3F, Key.F6 to 0x40,
        Key.F7 to 0x41, Key.F8 to 0x42, Key.F9 to 0x43, Key.F10 to ScanCodes.F10,
        Key.ShiftLeft to ScanCodes.LSHIFT, Key.ShiftRight to ScanCodes.RSHIFT,
        Key.CtrlLeft to ScanCodes.CTRL, Key.CtrlRight to ScanCodes.CTRL,
        Key.AltLeft to ScanCodes.ALT, Key.AltRight to ScanCodes.ALT,
        Key.CapsLock to ScanCodes.CAPSLOCK, Key.NumLock to ScanCodes.NUMLOCK, Key.ScrollLock to ScanCodes.SCROLLLOCK,
    )
}

/** Platform-only key codes -> the common [Key] [HostKeys] maps (e.g. desktop AWT Pause -> [Key.Break]). */
internal expect fun platformKey(key: Key): Key

/** Passes the first press of a held key; drops OS auto-repeat. */
class KeyRepeatFilter(private val clock: TimeSource = TimeSource.Monotonic) {
    private val down = HashSet<Key>()

    /** With the time of the last press or repeat. */
    private val taken = HashMap<Key, TimeMark>()

    fun firstPress(key: Key, pressed: Boolean): Boolean {
        // A new chord: the window's change may have swallowed the release of the last one.
        if (pressed && (key == Key.MetaLeft || key == Key.MetaRight)) clear()
        if (pressed) {
            taken[key]?.let {
                if (it.elapsedNow() < LOST_AFTER) {
                    taken[key] = clock.markNow()
                } else { // no repeat for so long: the release was lost, and this is a new press
                    taken.remove(key)
                    down.remove(key)
                }
            }
            return down.add(key)
        }
        down.remove(key)
        taken.remove(key)
        return false
    }

    /** [key] was pressed in a chord of the shell's: its repeats are no key of the game's, also when the rest is let go first. */
    fun take(key: Key) { taken[key] = clock.markNow() }

    fun isTaken(key: Key): Boolean = key in taken

    /** Releases may be missed while unfocused. */
    fun clear() {
        down.clear()
        taken.clear()
    }

    private companion object {
        /** Longer than the usual slowest wait before the first repeat, about 2 s. */
        val LOST_AFTER = 3.seconds
    }
}
