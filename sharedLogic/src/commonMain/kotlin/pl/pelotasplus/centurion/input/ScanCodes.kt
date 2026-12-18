package pl.pelotasplus.centurion.input

/** PC set-1 make codes (US layout). */
object ScanCodes {
    const val ESC = 0x01
    const val BACKSPACE = 0x0E
    const val TAB = 0x0F
    const val ENTER = 0x1C
    const val CTRL = 0x1D
    const val A = 0x1E
    const val S = 0x1F
    const val LSHIFT = 0x2A
    const val GRAVE = 0x29
    const val BACKSLASH = 0x2B
    const val RSHIFT = 0x36
    const val ALT = 0x38
    const val SPACE = 0x39
    const val CAPSLOCK = 0x3A
    const val F1 = 0x3B
    const val F10 = 0x44
    const val NUMLOCK = 0x45
    const val SCROLLLOCK = 0x46
    const val KP7_HOME = 0x47
    const val KP8_UP = 0x48
    const val KP9_PGUP = 0x49
    const val KP_MINUS = 0x4A
    const val KP4_LEFT = 0x4B
    const val KP5 = 0x4C
    const val KP6_RIGHT = 0x4D
    const val KP_PLUS = 0x4E
    const val KP1_END = 0x4F
    const val KP2_DOWN = 0x50
    const val KP3_PGDN = 0x51
    const val INSERT = 0x52
    const val DELETE = 0x53

    val MODIFIERS = setOf(CTRL, LSHIFT, RSHIFT, ALT, CAPSLOCK, NUMLOCK, SCROLLLOCK)

    private val rows = listOf(
        0x02 to ("1234567890-=" to "!@#$%^&*()_+"),
        0x10 to ("qwertyuiop[]" to "QWERTYUIOP{}"),
        0x1E to ("asdfghjkl;'`" to "ASDFGHJKL:\"~"),
        0x2B to ("\\zxcvbnm,./" to "|ZXCVBNM<>?"),
    )

    /** Make code for a US-layout character, or null. */
    fun of(ch: Char): Int? {
        when (ch) {
            ' ' -> return SPACE
            '\r', '\n' -> return ENTER
            '\t' -> return TAB
            '\b' -> return BACKSPACE
            '\u001B' -> return ESC
        }
        for ((base, keys) in rows) {
            val i = keys.first.indexOf(ch).takeIf { it >= 0 } ?: keys.second.indexOf(ch)
            if (i >= 0) return base + i
        }
        return null
    }
}
