package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr

/** `3F97` texts: "Consular Armies may not be upgraded", upgraded suffixes. */
private const val CONSULAR_MAX = 0x1E02
private const val UPGRADED_CAVALRY = 0x1E4C
private const val UPGRADED_CONSULAR = 0x1E26

/** `4733`: " is assigned\nto command ". */
private const val ASSIGNED = 0x1F89

private const val MIN_RECRUITS = 100
private const val MAX_COUNTER = 50
private const val MAX_ROOM = 10000

private fun s16(v: Int) = v.toShort().toInt()

/** `04FA`: s16 `a + b`, if it is signed-greater than [max] then [max]. */
internal fun addCapped(a: Int, b: Int, max: Int): Int {
    val sum = s16(a + b)
    return (if (sum > s16(max)) max else sum) and 0xFFFF
}

/** `050F`: s16 `a − b`, if it is signed-less than [min] then [min]. */
internal fun subFloored(a: Int, b: Int, min: Int): Int {
    val d = s16(a - b)
    return (if (d < s16(min)) min else d) and 0xFFFF
}

private fun GameState.raiseCost(type: Int) = ds.u8(RAISE_COST + type)
private fun GameState.infantryCap(type: Int) = ds.u16(INFANTRY_CAP + 2 * type)
private fun GameState.cavalryCap(type: Int) = ds.u16(CAVALRY_CAP + 2 * type)

/** `4392` head: s16 manpower `< 100` (`43B2`) → `1E98`; `1EC8[type] > treasury` (`43CC`) → `1D6A`; else null. */
fun GameState.raiseRefusal(p: Int, type: Int): Int? = when {
    s16(manpower(p)) < MIN_RECRUITS -> NO_RECRUITS
    raiseCost(type) > treasury -> NO_TALENTS
    else -> null
}

/**
 * `4392` body `43D5..44AB`: fills the first empty slot, bumps the province counter (`> 50` → 1), takes the men and
 * picks a commander (`4733`). Returns the slot (FF if none). Treasury untouched: [chargeRaise] runs after the commander box.
 */
fun GameState.raiseLegion(p: Int, type: Int, rng: Rng): Int {
    val men = s16(manpower(p))
    var inf = infantryCap(type)
    var cav = cavalryCap(type)
    if (s16(inf + cav) > men) {
        if (s16(cav) > men) {
            cav = men
            inf = 0
        } else {
            inf = men - cav
        }
    }
    // `440C`: no empty slot → nothing written (unreachable behind the `1C9C` gate).
    val k = (0 until LEGION_SLOTS).firstOrNull { legionType(it) == NONE } ?: return NONE
    setLegionType(k, type)
    setInfantry(k, inf)
    setCavalry(k, cav)
    setLegionCourage(k, courage(p))
    setLegionLoc(k, p)
    setLegionStatus(k, 2)
    setAfterBattle(k, 0)
    setLegionHome(k, p)
    setLegionFleet(k, NONE)
    setLegionName(k, ds.ptrStr(SHORT_NAMES, p))
    val counter = (legionCounter(p) + 1) and 0xFF
    setLegionCounter(p, if (counter > MAX_COUNTER) 1 else counter)
    setLegionNumber(k, legionCounter(p))
    setManpower(p, manpower(p) - inf - cav)
    assignCommander(k, rng)
    return k
}

/** `44AE..44B7`: treasury −= `1EC8[type]`. */
fun GameState.chargeRaise(type: Int) {
    treasury = (treasury - raiseCost(type)) and 0xFFFF
}

/**
 * `4733` without the `480B` box: null for an empty slot. Free list = state 1 ascending; empty → every state ≠ 0
 * becomes 1 and is listed (Q-LEGION-02). Text (also in `MESSAGE`): name + `1F89` + numeral + legion name.
 */
fun GameState.assignCommander(k: Int, rng: Rng): String? {
    if (legionType(k) == NONE) return null
    var free = (0 until GameState.COMMANDER_COUNT).filter { commanderState(it) == 1 }
    if (free.isEmpty()) {
        free = (0 until GameState.COMMANDER_COUNT).filter { commanderState(it) != 0 }
        free.forEach { setCommanderState(it, 1) }
    }
    val c = free[rng.next(free.size)]
    setCommander(k, c)
    setCommanderState(c, 0)
    val text = commanderName(c) + ds.cstr(ASSIGNED) + romanNumeral(ds, legionNumber(k)) + legionName(k)
    ds.strcpy(MESSAGE, text)
    return text
}

/** `4816`: type and loc FF, commander freed unless fallen (2); fleet `+09` / legion `+11` kept (Q-NAVAL-01). */
fun GameState.disbandLegion(k: Int) {
    setLegionType(k, NONE)
    val c = commander(k)
    if (commanderState(c) != 2) setCommanderState(c, 1)
    setLegionLoc(k, NONE)
}

/**
 * `453B`: reinforce legion [k] from province [p]; false when already at both caps (box `1E74`). Arithmetic
 * `4540..46F2`: u32 money limit, cavalry first (≤ manpower/4), courage blend and cost in u32 (Q-LEGION-01).
 * 0 men before and after would divide by 0 (`46C3`); Q-LEGION-03 `deterministic-default` skips the division
 * and keeps `legionCourage(k)` unchanged.
 */
fun GameState.strengthenLegion(p: Int, k: Int): Boolean {
    val t = legionType(k)
    val capInf = infantryCap(t)
    val capCav = cavalryCap(t)
    val inf = infantry(k)
    val cav = cavalry(k)
    if (inf == capInf && cav == capCav) return false
    val full = (capInf + capCav) and 0xFFFF
    val cur = (inf + cav) and 0xFFFF
    val cost = raiseCost(t)
    val men = manpower(p)
    val avail = if (cost > treasury) ((treasury.toLong() * full) / cost).toInt() and 0xFFFF else men
    var si = minOf(men, avail)
    val cavAdd = if (cav >= capCav) 0 else minOf(capCav - cav, minOf(men shr 2, si))
    si -= cavAdd
    val infAdd = if (inf < capInf) minOf(capInf - inf, si) else 0
    val added = (infAdd + cavAdd) and 0xFFFF
    setCavalry(k, cav + cavAdd)
    setInfantry(k, inf + infAdd)
    setManpower(p, men - added)
    val denom = (cur + added) and 0xFFFF
    if (denom != 0) {
        val blend = (courage(p).toLong() * added + legionCourage(k).toLong() * cur) / denom
        setLegionCourage(k, blend.toInt())
    }
    treasury = (treasury - ((added.toLong() * cost) / full).toInt()) and 0xFFFF
    if (added != 0) setLegionStatus(k, 2)
    return true
}

/** `3F97`: upgrade by type; returns the box text (no numeral). */
fun GameState.upgradeLegion(k: Int): String = when (legionType(k)) {
    0 -> upgrade(k, 2, raiseCost(1) - raiseCost(0), 1, CAVALRY_RANK, UPGRADED_CAVALRY)
    1 -> upgrade(k, 6, raiseCost(2) - raiseCost(1), 2, CONSULAR_RANK, UPGRADED_CONSULAR)
    else -> ds.cstr(CONSULAR_MAX)
}

private fun GameState.upgrade(k: Int, minRank: Int, cost: Int, type: Int, lowRank: Int, done: Int): String = when {
    rank < minRank -> ds.cstr(lowRank)
    (cost and 0xFFFF) > treasury -> ds.cstr(NO_TALENTS)
    else -> {
        treasury = (treasury - cost) and 0xFFFF
        setLegionType(k, type)
        legionName(k) + ds.cstr(done)
    }
}

/** `7330`: `d ≥ 0` → `04FA(p, d, 256)`, else `050F(p, |d|, 0)` (signed 16-bit). */
fun GameState.addPrestige(d: Int) {
    val v = s16(d)
    prestige = if (v >= 0) addCapped(prestige, v, MAX_PRESTIGE) else subFloored(prestige, s16(-v), 0)
}

/** `3A32` result: men that fit and men left behind. */
data class Fit(val infantry: Int, val cavalry: Int, val cut: Int)

/** `3A32`: room = min(Σ ships·`8EDE`, 10000); cavalry takes 4 places each, then infantry. No writes. */
fun GameState.fitLegion(k: Int, f: Int): Fit {
    var room = (0 until SHIP_KINDS).sumOf { ships(f, it).toLong() * ds.u8(SHIP_MEN + it) }
    if (room >= MAX_ROOM) room = MAX_ROOM.toLong()
    val r = room.toInt()
    var inf = infantry(k)
    var cav = cavalry(k)
    var cut = 0
    val left: Int
    if (((cav shl 2) and 0xFFFF) >= r) {
        cut = cav - r / 4
        cav = r / 4
        left = 0
    } else {
        left = r - ((cav shl 2) and 0xFFFF)
    }
    if (inf >= left) {
        cut += inf - left
        inf = left
    }
    return Fit(inf, cav, cut and 0xFFFF)
}

/**
 * `3B39..3BA0` (after the `3B32` prompt): legion takes [fit], fleet `+0A` = (4·cav + inf) / Σships (u16 div, byte),
 * province [loc] manpower = `04FA(manpower, cut, max)`. Σships 0 would divide by 0 (`3B77`); Q-NAVAL-03
 * `deterministic-default` stores `0`.
 */
fun GameState.boardFleet(k: Int, f: Int, loc: Int, fit: Fit) {
    setCavalry(k, fit.cavalry)
    setInfantry(k, fit.infantry)
    val total = (0 until SHIP_KINDS).sumOf { ships(f, it) } and 0xFFFF
    // When total == 0, store 0 instead of dividing by zero (Q-NAVAL-03).
    val menPerShip = if (total == 0) 0 else ((((fit.cavalry shl 2) + fit.infantry) and 0xFFFF) / total) and 0xFF
    setMenPerShip(f, menPerShip)
    setManpower(loc, addCapped(manpower(loc), fit.cut, maxManpower(loc)))
}
