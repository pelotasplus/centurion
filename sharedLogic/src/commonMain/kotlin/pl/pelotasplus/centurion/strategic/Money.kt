package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr

/** "You plunder the province for ", "\ntalents.  The natives are upset.", "There's nothing\nto plunder". */
private const val PLUNDERED = 0x57F4
private const val UPSET = 0x5812
private const val NOTHING = 0x5834

/** Status Occupied: popularity / 2 and unrest capped at 0x32 x 2, else / 4 and 0x19 x 4. */
private const val OCCUPIED = 1

/**
 * `017f:6DE5..6E8A`, Plunder after "yes": popularity and unrest go first (Q-PANEL-04), then treasury (u16) and
 * `C09A` (u32) += t; t != 0 -> wealth / 2, treasure 0. Returns the `59D4` text (built in `AC60` by the original).
 */
fun GameState.plunderEffect(p: Int): String {
    val cap = if (provinceStatus(p) == OCCUPIED) 0x32 else 0x19
    val shift = if (provinceStatus(p) == OCCUPIED) 1 else 2
    popularity = popularity shr shift
    setUnrest(p, minOf(unrest(p), cap) shl shift)
    val t = plunder(p)
    treasury = (treasury + t) and 0xFFFF
    val total = ds.u16(GameState.PLUNDER_TOTAL).toLong() + (ds.u16(GameState.PLUNDER_TOTAL + 2).toLong() shl 16) + t
    ds.w16(GameState.PLUNDER_TOTAL, total.toInt() and 0xFFFF)
    ds.w16(GameState.PLUNDER_TOTAL + 2, (total shr 16).toInt() and 0xFFFF)
    if (t == 0) return ds.cstr(NOTHING)
    setWealth(p, wealth(p) shr 1)
    setPlunder(p, 0)
    return ds.cstr(PLUNDERED) + t + ds.cstr(UPSET)
}
