package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr

/** "The people of Rome are bored.\nThe citizens demand a gladiator show." (`2212`). */
private const val SHOW_TEXT = 0x0F6E

/** "The governor of " and "\nrequests that games be held to…comply." (`228A`, `22AC`). */
private const val GOVERNOR_HEAD = 0x0FB2
private const val GOVERNOR_TAIL = 0x0FC3

/** Pointers to "A mysterious disease decimates your legion\nin " and ".  You lose every tenth man." (`202C`, `2057`). */
private const val DISEASE_HEAD = 0x0F44
private const val DISEASE_TAIL = 0x0F46

/** Pointers to "Storms rage across Mare Nostrum!!  The\nnavy ", " ships are lost.", "is caught at sea!  ", "rides at anchor but " (`2110..2151`). */
private const val STORM_HEAD = 0x0F3C
private const val STORM_TAIL = 0x0F3E
private const val STORM_AT_SEA_TEXT = 0x0F40
private const val STORM_AT_ANCHOR_TEXT = 0x0F42

/** `2064`: fleets at locations from 0x22 on ride out the storm. */
private const val STORM_SEAS_END = 0x22

private const val PERCENT = 100

private const val DEMAND_ODDS_STEP = 5
private const val DEMAND_ODDS_MAX = 100
private const val HALF_INCOME = 0x80
private const val ALL_INCOME = 0x7F

/**
 * `21A4`, the games demands. a: no governor's demand → `rand(100) < s8(ED4)` (byte `jge`) sets Rome's show;
 * b: no show → `rand(100) < s8(ED5)` sets the governor's; ED4, ED5 = min(s8 + 5, 100). A show: its box only when
 * Italia's status is 4. A governor's: ED6 0 → rand(held) among provinces 1..26 Rome holds (none → EDA 0, no box);
 * the box names ED6 without checking its status (Q-TURN-09), built in `AC60`.
 */
fun GameState.demands(rng: Rng): String? {
    if (ds.u16(DEMAND) == 0 && rng.next(100) < ds.s8(SHOW_ODDS)) ds.w16(SHOW_DEMAND, 0xFFFF)
    if (ds.u16(SHOW_DEMAND) == 0 && rng.next(100) < ds.s8(DEMAND_CHANCE)) ds.w16(DEMAND, 0xFFFF)
    for (at in listOf(SHOW_ODDS, DEMAND_CHANCE)) ds.w8(at, minOf(ds.s8(at) + DEMAND_ODDS_STEP, DEMAND_ODDS_MAX))
    if (ds.u16(SHOW_DEMAND) != 0) return if (provinceStatus(0) == 4) ds.cstr(SHOW_TEXT) else null
    if (ds.u16(DEMAND) == 0) return null
    if (ds.u8(DEMAND_PROVINCE) == 0) {
        val held = (1 until GameState.PROVINCE_COUNT).filter { provinceStatus(it) != 0 }
        if (held.isNotEmpty()) ds.w8(DEMAND_PROVINCE, held[rng.next(held.size)])
    }
    val p = ds.u8(DEMAND_PROVINCE)
    if (p == 0) {
        ds.w16(DEMAND, 0)
        return null
    }
    val text = ds.cstr(GOVERNOR_HEAD) + ds.cstr(ds.u16(PLACE_NAMES + 2 * p)) + ds.cstr(GOVERNOR_TAIL)
    ds.strcpy(MESSAGE, text)
    return text
}

/**
 * `1FB0..2191`: prestige `s8(0F03[3n])` (`7330`), then money `0F04[3n]`: 0x80 → −income/2 (`shr`), 0x7F → −income,
 * negative → treasury − |m| when |m| < treasury (unsigned), else 0; positive → + m. Treasury u16.
 */
fun GameState.applyEvent(n: Int, income: Int) {
    addPrestige(ds.s8(EVENT_TABLE + 3 * n + 1))
    val m = ds.u8(EVENT_TABLE + 3 * n + 2)
    treasury = when {
        m == HALF_INCOME -> treasury - ((income and 0xFFFF) ushr 1)
        m == ALL_INCOME -> treasury - income
        s8(m) < 0 -> if (-s8(m) < treasury) treasury + s8(m) else 0
        else -> treasury + m
    } and 0xFFFF
}

/**
 * Event 3, `1F88..205B` (Q-TURN-08): no legion 0..11 alive (`+0D` ≠ FF) → null, no draw. Else `rand(0)` (always 0,
 * still a draw) picks slot 0: every record 0..11 at slot 0's `+0C`, dead ones too, loses inf/10 (unsigned `div`);
 * the text names `5222[slot 0 +0C]`, built in `AC60`.
 */
fun GameState.disease(rng: Rng): String? {
    if ((0 until LEGION_SLOTS).none { legionActive(it) }) return null
    val where = legionLoc(rng.next(0))
    for (k in 0 until LEGION_SLOTS) if (legionLoc(k) == where) setInfantry(k, infantry(k) - infantry(k) / 10)
    val text = ds.cstr(ds.u16(DISEASE_HEAD)) + ds.cstr(ds.u16(PLACE_NAMES + 2 * where)) + ds.cstr(ds.u16(DISEASE_TAIL))
    ds.strcpy(MESSAGE, text)
    return text
}

/**
 * `205E..2107`, THE STORM: fleets 0..2 alive (`+08` ≠ FF) at a location below 0x22; each kind with ships loses
 * [stormLoss]; `+09` ≠ FF → the legion is fitted (`3A32`) to what is left, `+0A` = (4·cav + inf, u16) / left
 * (u16 `div`, byte store; left 0 would divide by zero at `20F2`, Q-NAVAL-03 `deterministic-default` stores `0`).
 * Returns the ships lost (u16).
 */
fun GameState.storm(pct: Int): Int {
    var lost = 0
    for (f in 0 until ROME_FLEETS) {
        if (!fleetActive(f) || fleetLoc(f) >= STORM_SEAS_END) continue
        var left = 0
        for (t in 0 until SHIP_KINDS) {
            val n = ships(f, t)
            if (n == 0) continue
            val x = stormLoss(n, pct)
            lost = (lost + x) and 0xFFFF
            setShips(f, t, n - x)
            left = (left + n - x) and 0xFFFF
        }
        val k = fleetLegion(f)
        if (k == NONE) continue
        val fit = fitLegion(k, f)
        setCavalry(k, fit.cavalry)
        setInfantry(k, fit.infantry)
        // When left == 0, store 0 instead of dividing by zero (Q-NAVAL-03).
        val menPerShip = if (left == 0) 0 else ((((fit.cavalry shl 2) + fit.infantry) and 0xFFFF) / left) and 0xFF
        setMenPerShip(f, menPerShip)
    }
    return lost
}

/** `2089..209E`: x = (n·pct, low word of `mul`) / 100; a loss of 1 becomes 2. */
internal fun stormLoss(n: Int, pct: Int): Int {
    val x = ((n * pct) and 0xFFFF) / PERCENT
    return if (x == 1) 2 else x
}

/** `2110..2155`: `[0F3C]` + (`[0F40]` event 0, `[0F42]` event 1) + itoa(lost) + `[0F3E]`, into `AC60`. */
internal fun stormText(ds: DsImage, n: Int, lost: Int): String {
    val text = ds.cstr(ds.u16(STORM_HEAD)) + ds.cstr(ds.u16(if (n == 0) STORM_AT_SEA_TEXT else STORM_AT_ANCHOR_TEXT)) +
        lost.toShort().toString() + ds.cstr(ds.u16(STORM_TAIL))
    ds.strcpy(MESSAGE, text)
    return text
}
