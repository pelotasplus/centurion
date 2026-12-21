package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.GameState

/** Pure End Turn rules (listing THE TURN, `017f:09BA`; `tools/turn.py` `end_turn` / `province` / `revolt`). */

private const val ITALIA = 0
private const val POPULARITY_CAP = 100
private const val UNREST_CAP = 100
private const val COURAGE_CAP = 99
private const val CITIZENS = 4
private const val RANKS = 8

private fun s16(v: Int) = v.toShort().toInt()
private fun s8(v: Int) = v.toByte().toInt()

/** Steps 1–4, `09CE..0A7A`: popularity, a games demand's unrest, legions rest and refill, Rome's fleets reset. */
fun GameState.turnStart() {
    popularity = addCapped(popularity, 5, POPULARITY_CAP)
    when {
        ds.u16(SHOW_DEMAND) != 0 -> setUnrest(ITALIA, addCapped(unrest(ITALIA), 15, UNREST_CAP))
        ds.u16(DEMAND) != 0 -> ds.s8(DEMAND_PROVINCE).let { setUnrest(it, addCapped(unrest(it), 15, UNREST_CAP)) }
    }
    for (k in 0 until LEGION_SLOTS) {
        val t = legionType(k)
        if (t == NONE) continue
        setLegionStatus(k, 0)
        setLegionCourage(k, addCapped(legionCourage(k), 2, COURAGE_CAP))
        if (legionFleet(k) != NONE) continue
        setInfantry(k, addCapped(infantry(k), 100, ds.u16(INFANTRY_CAP + 2 * t)))
        if (t != 0) setCavalry(k, addCapped(cavalry(k), 10, ds.u16(CAVALRY_CAP + 2 * t)))
    }
    for (f in 0 until ROME_FLEETS) if (fleetStatus(f) != NONE) setFleetStatus(f, 0)
}

/**
 * Step 5a–5j, `0A7D..0D0F`: turns in status, natives, manpower, tribute and unrest, loyalty.
 * Q-TURN-02: over-taxing costs 15 popularity, its unrest +30 (`0BE5`) is overwritten at `0BF1`.
 */
fun GameState.provinceEconomy(p: Int) {
    setTurnsInStatus(p, turnsInStatus(p) + 1)
    val status = provinceStatus(p)
    if (status == 0 || p == ITALIA) {
        setNativeInfantry(p, addCapped(nativeInfantry(p), 100, infantryMax(p)))
        setNativeCavalry(p, addCapped(nativeCavalry(p), 25, cavalryMax(p)))
    }
    if (status == 0) return
    val cap = maxManpower(p)
    setManpower(p, addCapped(manpower(p), maxOf(cap / 40, 50), cap))
    val full = wealth(p) * status / 4
    var unrest = unrest(p)
    val rate = tributeRate(p)
    when (rate) {
        0 -> { setLastTax(p, 0); unrest = subFloored(unrest, 10, 0) }
        1 -> { setLastTax(p, full / 4); unrest = subFloored(unrest, 5, 0) }
        2 -> { setLastTax(p, full / 2); unrest = addCapped(unrest, 5, UNREST_CAP) }
        3 -> { setLastTax(p, 3 * full / 4); unrest = addCapped(unrest, 10, UNREST_CAP) }
        4 -> { setLastTax(p, full); unrest = addCapped(unrest, 20, UNREST_CAP) }
    }
    if (tolerated(p) < rate) popularity = if (popularity < 15) 0 else popularity - 15
    setUnrest(p, maxOf(s8(unrest), 1))
    setFullTax(p, full)
    // 5i: `0BF9` zeroes DX before the divide; the tribute term is a signed idiv (toward zero).
    val s = ((50 * manpower(p)) and 0xFFFF) / cap + s16(-50 * lastTax(p)) / (full + 1) + 50 and 0xFFFF
    val v = if (p == ITALIA) {
        s16(popularity * s * s16(prestige) / 25500)
    } else {
        (((popularity * status) and 0xFFFF) * s and 0xFFFF) / 400
    }
    setLoyalty(p, v.coerceIn(1, 99))
}

/** `0D13`: (unrest − awe) as a signed byte above loyalty. */
fun GameState.revoltDue(p: Int): Boolean = s8((unrest(p) - awe(p)) and 0xFF) > loyalty(p)

/** `0D41` / `5183` (Q-TURN-01): pop·(5 − status)·25/100, stored as a byte (status 0 raises it, past 100). */
fun GameState.losePopularity(status: Int) {
    popularity = (s16(s16(popularity * (5 - status)) * 25) / 100) and 0xFF
}

/** Prestige a revolt or army costs (`0D5C`, `51B0`): 5 past index 5, 30 for Aegyptus (2), else 15. */
fun provinceLoss(p: Int): Int = if (p > 5) 5 else if (p == 2) 30 else 15

/**
 * Step 5l, `0C3A..0CBE`: the province's tribute, or 0 when it or Italia is lost. A province rises a status when
 * 25·status < popularity, +1D > 5 and mood ≥ 2; Citizens stay 4 without prestige (`0CA1..0CA9`).
 */
fun GameState.provinceIncome(p: Int): Int {
    val status = provinceStatus(p)
    if (status == 0 || provinceStatus(ITALIA) == 0) return 0
    if ((25 * status and 0xFF) < popularity && turnsInStatus(p) > 5 && mood(p) >= 2) {
        setTurnsInStatus(p, 0)
        if (status + 1 > CITIZENS) {
            setProvinceStatus(p, CITIZENS)
        } else {
            setProvinceStatus(p, status + 1)
            addPrestige(1)
        }
    }
    return lastTax(p)
}

/** `72DE`: rank = the first threshold (`594E`, s16) not below prestige, never lower; 8 needs every province (else 7). */
fun GameState.rankUp() {
    val pr = s16(prestige)
    val r = (0 until RANKS).firstOrNull { ds.s16(RANK_THRESHOLDS + 2 * it) >= pr } ?: RANKS
    if (rank < r) rank = r
    if (rank == RANKS && (0 until GameState.PROVINCE_COUNT).any { provinceStatus(it) == 0 }) rank = RANKS - 1
}

/**
 * Steps 10–11 (`0CE5`, `0CF0`): treasury += income (u16), and Q-TURN-03: the dword `C092` += the byte at
 * province 27's `+15` (`DS:55E1`, the 'l' of "Restless"), the loop counter left at 27.
 */
fun GameState.collect(income: Int) {
    treasury = (treasury + income) and 0xFFFF
    val total = ds.u16(TRIBUTE_TOTAL).toLong() + (ds.u16(TRIBUTE_TOTAL + 2).toLong() shl 16) +
        ds.u8(GameState.PROVINCES + 32 * GameState.PROVINCE_COUNT + 0x15)
    ds.w16(TRIBUTE_TOTAL, (total and 0xFFFF).toInt())
    ds.w16(TRIBUTE_TOTAL + 2, ((total shr 16) and 0xFFFF).toInt())
}
