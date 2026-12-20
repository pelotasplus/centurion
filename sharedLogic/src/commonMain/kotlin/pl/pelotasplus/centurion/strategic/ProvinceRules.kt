package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr

/** First neighbours, 8 bytes per province. */
private const val NEIGHBOURS = 0x50EC

/** `3F44` outputs: active legions, those at loc with status 0, slots at loc. */
private const val ACTIVE_LEGIONS = 0xA6AE
private const val READY_AT_LOC = 0xA6AF
private const val SLOTS_AT_LOC = 0xA6A2

private const val LEGION_SLOTS = 12

/** `6738` digit string tables, "OOPS" and the output buffer. */
private const val ROMAN_UNITS = 0x4F5A
private const val ROMAN_TENS = 0x4F6E
private const val ROMAN_HUNDREDS = 0x4F82
private const val ROMAN_OOPS = 0x4F54
private const val ROMAN_BUF = 0xC072

/** `6C26`: clamp((loyalty - unrest + awe) idiv 25, 0, 3). */
fun GameState.mood(p: Int): Int = ((loyalty(p) - unrest(p) + awe(p)) / 25).coerceIn(0, 3)

/** `2A07`: the first neighbour if it is a sea (0x1B..0xFE), else 0xFF. */
fun GameState.coast(p: Int): Int {
    val n = ds.u8(NEIGHBOURS + 8 * p)
    return if (n >= 0x1B && n != 0xFF) n else 0xFF
}

/** `3F44`: legions at [loc]; also writes `A6AE`, `A6AF` and `A6A2[]`. */
fun GameState.countLegions(loc: Int): Int {
    var active = 0
    var ready = 0
    var here = 0
    for (k in 0 until LEGION_SLOTS) {
        if (!legionActive(k)) continue
        active++
        if (legionLoc(k) != (loc and 0xFF)) continue
        ds.w8(SLOTS_AT_LOC + here++, k)
        if (legionStatus(k) == 0) ready++
    }
    ds.w8(ACTIVE_LEGIONS, active)
    ds.w8(READY_AT_LOC, ready)
    return here
}

/** `6738`: Roman numeral of unsigned word [n] into `C072`; above 999 "OOPS". */
fun romanNumeral(ds: DsImage, n: Int): String {
    val u = n and 0xFFFF
    val s = if (u > 999) ds.cstr(ROMAN_OOPS)
    else ds.ptrStr(ROMAN_HUNDREDS, u / 100) + ds.ptrStr(ROMAN_TENS, u / 10 % 10) + ds.ptrStr(ROMAN_UNITS, u % 10)
    ds.strcpy(ROMAN_BUF, s)
    return s
}
