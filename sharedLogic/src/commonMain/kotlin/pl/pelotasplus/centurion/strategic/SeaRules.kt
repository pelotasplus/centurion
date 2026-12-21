package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng

/** `2458` refusal boxes. */
private const val NO_OCEAN = 0x1274
private const val RANK_NO_FLEET = 0x1218
private const val ENEMY_FLEET = 0x128C
private const val THREE_FLEETS = 0x12B6
private const val RANK_LIMIT = 0x1244

/** `2D60`: Rome's fleets at [loc]; writes `A6A1` (alive), `A69E[]` (here) and `A69C` (here, status 0). */
fun GameState.countFleets(loc: Int): Int {
    var alive = 0
    var ready = 0
    var here = 0
    for (f in 0 until ROME_FLEETS) {
        if (!fleetActive(f)) continue
        alive++
        if (fleetLoc(f) != (loc and 0xFF)) continue
        ds.w8(FLEETS_HERE + here++, f)
        if (fleetStatus(f) == 0) ready++
    }
    ds.w8(FLEETS_ALIVE, alive)
    ds.w8(READY_FLEETS, ready)
    return here
}

/**
 * `531F`: the Marauding Fleet (slot 6) for army [a]. men = (2·elephants + cav)·4 + inf (u16), q = men / `8EDE[rand(3)]`,
 * ships = q + q/8 of that kind. `+07` untouched. Q-FLEET-03: 0 ships → `+0A` 0 (the original divides by zero).
 */
fun GameState.marauders(a: Int, rng: Rng) {
    val kind = rng.next(SHIP_KINDS)
    val men = ((((armyElephants(a) shl 1) + armyCavalry(a)) shl 2) + armyInfantry(a)) and 0xFFFF
    val q = men / ds.u8(SHIP_MEN + kind)
    val ships = (q + (q ushr 3)) and 0xFFFF
    val m = GameState.MARAUDERS
    repeat(SHIP_KINDS) { setShips(m, it, if (it == kind) ships else 0) }
    setFleetLoc(m, armyLoc(a))
    setFleetStatus(m, 0)
    setFleetLegion(m, a)
    setMenPerShip(m, if (ships == 0) 0 else (men / ships) and 0xFF)
}

/** `53F8`: navies 3..5 homed at [p] die. */
fun GameState.recallNavies(p: Int) {
    for (f in NAVIES) if (fleetHome(f) == p) setFleetStatus(f, NONE)
}

/** `2458` head result. */
sealed interface Yard {
    data class Refused(val text: Int) : Yard
    data class Open(val f: Int, val reinforce: Boolean) : Yard
}

/**
 * `2458..255C`: shipyard sea = `50EC[8p]`; reinforce the first Roman fleet alive there, else the first dead slot.
 * Gates in order: no coast `1274`; `5968[rank]` 0 `1218`; foreign fleet alive at sea (`2687`) `128C`; new fleet with
 * three alive `12B6`; new fleet with `5968[rank] ≤ alive` `1244`.
 */
fun GameState.shipyard(p: Int): Yard {
    val sea = ds.u8(NEIGHBOURS + 8 * p)
    val alive = (0 until ROME_FLEETS).count { fleetActive(it) }
    val reinforce = (0 until ROME_FLEETS).firstOrNull { fleetLoc(it) == sea && fleetActive(it) }
    val limit = ds.u8(FLEET_LIMIT + rank)
    return when {
        coast(p) == NONE -> Yard.Refused(NO_OCEAN)
        limit == 0 -> Yard.Refused(RANK_NO_FLEET)
        NAVIES.any { fleetLoc(it) == sea && fleetActive(it) } -> Yard.Refused(ENEMY_FLEET)
        reinforce == null && alive == 3 -> Yard.Refused(THREE_FLEETS)
        reinforce == null && limit <= alive -> Yard.Refused(RANK_LIMIT)
        reinforce != null -> Yard.Open(reinforce, true)
        else -> Yard.Open((0 until ROME_FLEETS).first { !fleetActive(it) }, false)
    }
}

/**
 * `2615..2677` (Continue): Σ = u16 Σ ships of [f]. A new fleet with Σ ≠ 0 comes alive Forming (`+08` 2, `+09` FF,
 * home [p], loc `coast(p)`); a reinforced one is Forming only if Σ grew past Σ [old] (`+0A` kept, Q-FLEET-02).
 */
fun GameState.closeShipyard(p: Int, f: Int, reinforce: Boolean, old: List<Int>) {
    val sum = (0 until SHIP_KINDS).sumOf { ships(f, it) } and 0xFFFF
    if (!reinforce) {
        if (sum == 0) return
        setFleetStatus(f, 2)
        setFleetLegion(f, NONE)
        setFleetHome(f, p)
        setFleetLoc(f, coast(p))
    } else if ((old.sum() and 0xFFFF) < sum) {
        setFleetStatus(f, 2)
    }
}

/**
 * `541F`: each navy 3..5 (k = slot − 3) homed at [p] loses all ships and gets `3D96[k]` of kind `3D90[k]` (u16
 * tables), a fifth of it when it had none (u16 Σ); `+08` 0, so a dead navy comes back.
 */
fun GameState.navyBack(p: Int) {
    for (f in NAVIES) {
        if (fleetHome(f) != p) continue
        val k = f - NAVIES.first
        val total = (0 until SHIP_KINDS).sumOf { ships(f, it) } and 0xFFFF
        repeat(SHIP_KINDS) { setShips(f, it, 0) }
        val n = ds.u16(NAVY_SHIPS + 2 * k)
        setShips(f, ds.u16(NAVY_KINDS + 2 * k), if (total != 0) n else n / 5)
        setFleetStatus(f, 0)
    }
}
