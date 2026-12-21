package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.GameState

private const val ERAS = 4
private const val INVADERS = 7
private val REBEL_SLOTS = 7..10
private const val INVASION_STEP = 10
private const val INVASION_CAP = 50
private const val INVASION_RESET = 10
private const val NAVY_ARMY = 11
private const val NAVY_MEN_CAP = 8000

private val EndTurn.state get() = GameState(m.ds)

/** `4EC1`: a start Rome holds → false; else army [slot] from [start]'s maxima, courage, discipline, elephants. */
fun GameState.fillArmy(slot: Int, start: Int, nation: Int): Boolean {
    if (provinceStatus(start) != 0) return false
    setArmyLoc(slot, start)
    setArmyNation(slot, nation)
    setArmyInfantry(slot, infantryMax(start))
    setArmyCavalry(slot, cavalryMax(start))
    setArmyElephants(slot, elephants(start))
    setArmyDiscipline(slot, discipline(start))
    setArmyCourage(slot, courage(start))
    setArmyActive(slot, 0xFFFF)
    return true
}

/** `4DB5`: era = min((turn − 5) >> 3, 4) (u16); the first invader whose running weight passes rand(100); busy → `4E2D`. */
fun EndTurn.invasion() {
    val s = state
    val era = minOf(((s.turn - 5) and 0xFFFF) ushr 3, ERAS)
    val r = m.rng.next(100)
    var acc = 0
    var n = 0
    while (n < INVADERS) {
        acc += m.ds.u8(INVASION_WEIGHTS + INVADERS * era + n)
        if (acc > r) break
        n++
    }
    if (s.armyActive(n)) {
        trace += "invasion: army $n busy"
        rebels()
        return
    }
    s.setArmyWanders(n, 0)
    if (s.fillArmy(n, m.ds.u8(INVADER_STARTS + n), m.ds.u8(INVADER_NATIONS + n))) trace += "invasion: army $n"
}

/**
 * `4E2D`: the first free slot of 7..10; none → Q-TURN-07, the stale `[bp-6]` ([EndTurn.staleWord], else the DX the
 * last call left), ≥ 11 unsigned places nothing. p = rand(26) + 1 until not Rome's; rand(10) ≤ 4 → it wanders.
 */
fun EndTurn.rebels() {
    val s = state
    var slot = REBEL_SLOTS.firstOrNull { !s.armyActive(it) }
    if (slot == null) {
        staleWord?.let {
            dx = it
            trace += "stale word $dx read live"
        }
        if (dx >= ARMY_SLOTS) return
        slot = dx
        trace += "the stale slot $dx"
    }
    if ((1 until GameState.PROVINCE_COUNT).all { s.provinceStatus(it) != 0 }) return
    var p: Int
    do p = m.rng.next(26) + 1 while (s.provinceStatus(p) != 0)
    s.setArmyWanders(slot, if (m.rng.next(10) <= 4) 1 else 0)
    s.fillArmy(slot, p, p)
    trace += "rebels: army $slot in $p"
}

/** `4C24` lines 2–3: `3D9C` += 10 (cap 50); invasion below it, else rebels below `3D52[held / 5]` (always drawn). */
fun EndTurn.raiseArmies() {
    val ds = m.ds
    val s = state
    ds.w8(INVASION_ODDS, addCapped(ds.u8(INVASION_ODDS), INVASION_STEP, INVASION_CAP))
    if (m.rng.next(100) < ds.u8(INVASION_ODDS)) {
        invasion()
        ds.w8(INVASION_ODDS, INVASION_RESET)
        return
    }
    val held = (0 until GameState.PROVINCE_COUNT).count { s.provinceStatus(it) != 0 }
    if (m.rng.next(100) < ds.u8(REBEL_ODDS + held / 5)) rebels()
}

/** `4CAE..4CF0`: armies 0..10 active grow toward their nation's maxima; the adds are 16-bit, the min unsigned. */
fun GameState.armiesGrow() {
    for (a in 0 until ARMY_SLOTS) {
        if (!armyActive(a)) continue
        val n = armyNation(a)
        setArmyInfantry(a, minOf(infantryMax(n), (armyInfantry(a) + 100) and 0xFFFF))
        setArmyCavalry(a, minOf(cavalryMax(n), (armyCavalry(a) + 20) and 0xFFFF))
    }
}

/**
 * `4CF2..4DAC`: navies 3..5 alive gain a ship of kind `3D90[k]` under `3D96[k]`; army 11 + k infantry =
 * min(ships·`8EDE[kind]`, infantry + 100, 8000), all 16-bit; fleet `+0A` = infantry / ships (byte).
 */
fun GameState.naviesGrow() {
    for ((k, f) in NAVIES.withIndex()) {
        if (fleetStatus(f) == NONE) continue
        val kind = ds.u16(NAVY_KINDS + 2 * k)
        if (ships(f, kind) < ds.u16(NAVY_SHIPS + 2 * k)) setShips(f, kind, ships(f, kind) + 1)
        val a = NAVY_ARMY + k
        val ships = ships(f, kind)
        val cap = minOf((armyInfantry(a) + 100) and 0xFFFF, NAVY_MEN_CAP)
        setArmyInfantry(a, minOf((ships * ds.u8(SHIP_MEN + kind)) and 0xFFFF, cap))
        setMenPerShip(f, (armyInfantry(a) / ships) and 0xFF)
    }
}
