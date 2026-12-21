package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState

/** `6058..6092`: popularity / 34 (8-bit `div`), one less when unrest (signed) > 75 and the band is not 0 (Q-NEGO-02). */
fun negoBand(popularity: Int, unrest: Int): Int {
    val b = (popularity and 0xFF) / 34
    return if (s8(unrest) > 75 && b > 0) b - 1 else b
}

/** `6095..60B6`: legion [k]'s men below province [p]'s natives, both 16-bit sums, unsigned (Q-NEGO-04). */
fun GameState.weaker(k: Int, p: Int): Boolean =
    ((infantry(k) + cavalry(k)) and 0xFFFF) < ((nativeInfantry(p) + nativeCavalry(p)) and 0xFFFF)

/** `60B9..60D5`: the opening state, 1 when rank and popularity reach [p]'s gates (unsigned), else 0. */
fun GameState.opening(p: Int): Int =
    if (rank >= ds.u8(NEGO_RANK + p) && popularity >= ds.u8(NEGO_POPULARITY + p)) 1 else 0

/** The three option codes of a state (`[bp-12h]`) and the item count. */
class NegoMenu(val codes: IntArray, val count: Int)

/** `610C..6157`: codes `[u16(NEGO_OPTIONS + 2p) + 3·state + i]`; two items if any is [TWO_ITEMS]. */
fun GameState.negoMenu(p: Int, state: Int): NegoMenu {
    val base = ds.u16(NEGO_OPTIONS + 2 * p) + 3 * state
    val codes = IntArray(3) { ds.u8(base + it) }
    return NegoMenu(codes, if (TWO_ITEMS in codes) 2 else 3)
}

/** `40E6[code]`: the action of an option code. */
fun DsImage.negoAction(code: Int): Int = u8(NEGO_ACTIONS + code)

/** `60FE`, `612B..614A`, `6126`: each item's label and hotkey by action (no bound), then the count byte. */
fun GameState.writeNegoMenu(menu: NegoMenu) {
    for (i in 0 until 3) {
        val a = ds.negoAction(menu.codes[i])
        val item = NEGO_ITEMS + 12 * i
        ds.w16(item, ds.u16(NEGO_LABELS + 2 * a))
        ds.w8(item + 2, ds.u8(NEGO_HOTKEYS + a))
    }
    ds.w8(NEGO_MENU + 0x0E, menu.count)
}

/**
 * `61FB..6230`, for an action ≥ 2: a tribute (≥ [LOW]) is accepted (2) when `40CA[p]` > the level, unsigned, else
 * refused (3); otherwise the matrix byte at `2·row·band` (16-bit) + the column (+ row when [weaker], 8-bit add).
 */
fun GameState.nextState(p: Int, code: Int, band: Int, weaker: Boolean): Int {
    val a = ds.negoAction(code)
    if (a >= LOW) return if (ds.u8(NEGO_ACCEPT + p) > ((a - LOW) and 0xFF)) 2 else 3
    val row = ds.u8(NEGO_ROW + p)
    val column = (ds.u8(NEGO_COLUMNS + code) + if (weaker) row else 0) and 0xFF
    return ds.u8(ds.u16(NEGO_MATRIX + 2 * p) + ((2 * ((row * band) and 0xFFFF)) and 0xFFFF) + column)
}

/**
 * `623C..627B`: tribute and tolerated = [item] + 1, allied (2), [ALLIANCES] + 1, `+1D` 0; manpower += natives
 * (16-bit), capped at `+0A` unsigned (Q-NEGO-04).
 */
fun GameState.ally(p: Int, item: Int) {
    setTributeRate(p, item + 1)
    setTolerated(p, item + 1)
    setProvinceStatus(p, 2)
    ds.w16(ALLIANCES, (ds.u16(ALLIANCES) + 1) and 0xFFFF)
    setTurnsInStatus(p, 0)
    setManpower(p, minOf((manpower(p) + nativeCavalry(p) + nativeInfantry(p)) and 0xFFFF, maxManpower(p)))
}

/** `600F..601F` / `64C5..64D5`: Rome's (1), `+1D` 0, tribute = the policy `[5FC0]`. */
fun GameState.occupy(p: Int) {
    setProvinceStatus(p, 1)
    setTurnsInStatus(p, 0)
    setTributeRate(p, ds.u8(GameState.TRIBUTE_POLICY))
}
