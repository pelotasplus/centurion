package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.GameState

/** First neighbours, 8 bytes per province. */
private const val NEIGHBOURS = 0x50EC

/** `3F44` outputs: active legions, those at loc with status 0, slots at loc. */
private const val ACTIVE_LEGIONS = 0xA6AE
private const val READY_AT_LOC = 0xA6AF
private const val SLOTS_AT_LOC = 0xA6A2

private const val LEGION_SLOTS = 12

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
