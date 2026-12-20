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

/** Games sponsored (u16), % chance a governor demands games (s8), the asking province (u8), the demand flag (u16). */
private const val GAMES_HELD = 0xC100
private const val DEMAND_CHANCE = 0x0ED5
private const val DEMAND_PROVINCE = 0x0ED6
private const val DEMAND = 0x0EDA

/**
 * `017f:33F2..3421`, after the Games box: unrest (read at `3373`) by [kind] 0..3 -> u - 10, 3u idiv 4, u idiv 2,
 * u idiv 4; at least 1 (signed), stored as a byte. `C100` += 1 (word), `0ED5` = min(s8, 10); `0ED6` == p -> `0EDA` =
 * `0ED6` = 0.
 */
fun GameState.spectacle(p: Int, kind: Int) {
    val u = unrest(p)
    val v = when (kind) {
        0 -> u - 10
        1 -> 3 * u / 4
        2 -> u / 2
        else -> u / 4
    }
    setUnrest(p, maxOf(v, 1))
    ds.w16(GAMES_HELD, (ds.u16(GAMES_HELD) + 1) and 0xFFFF)
    if (ds.s8(DEMAND_CHANCE) > 10) ds.w8(DEMAND_CHANCE, 10)
    if (ds.u8(DEMAND_PROVINCE) == p) {
        ds.w16(DEMAND, 0)
        ds.w8(DEMAND_PROVINCE, 0)
    }
}

/** The amphitheatre (u16, 0 = none) and `DS:15D2` (u16), both set to FFFF when it is bought. */
internal const val AMPHITHEATRE = 0x154A
private const val AMPHITHEATRE_15D2 = 0x15D2

/** Amphitheatre price: `34AD` cmp `[634A]`, 32h (`jnb`) and `34CB` sub. */
internal const val AMPHITHEATRE_COST = 0x32

/** `017f:34CB..34D6`, "Spend 50 Talents?" yes: word treasury -= 0x32, `15D2` = `154A` = FFFF. */
fun GameState.buyAmphitheatre() {
    treasury = (treasury - AMPHITHEATRE_COST) and 0xFFFF
    ds.w16(AMPHITHEATRE_15D2, 0xFFFF)
    ds.w16(AMPHITHEATRE, 0xFFFF)
}
