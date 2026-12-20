package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage

/** `359B` / `5901` key byte. */
internal const val KEY = 0xC07F

/** Keypad bits held (`PcKeyboard`), last pressed bit, press counter. */
internal const val HELD = 0xA2
internal const val LAST = 0xA3
internal const val COUNTER = 0xA5

/** Map panel rects (x1, y1, x2, y2 words). */
internal const val END_TURN_RECT = 0x3C42
internal const val DATE_RECT = 0x3C4A

/** C strcpy of [s] into `DS:at`. */
internal fun DsImage.strcpy(at: Int, s: CharSequence) {
    s.forEachIndexed { i, c -> w8(at + i, c.code) }
    w8(at + s.length, 0)
}

/** C `toupper` (`9DDC`; ctype `DS:A435` bit 2 is set for 'a'..'z' only). */
internal fun toUpper(c: Int) = if (c in 0x61..0x7A) c - 0x20 else c
