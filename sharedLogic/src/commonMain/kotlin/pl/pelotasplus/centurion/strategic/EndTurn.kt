package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.timing.GameScheduler

/**
 * Revolt box pointer tables (`0D13`): "A Rebellion in ", place, "!!\n", numeral (`C072`), name, " meets the rebel
 * army…" at `1B4..1BF`; "Rebellious citizens in ", place, "\nthrow off…" at `1C0..1C5`; "The Revolt in\n", place,
 * " Fails!" at `1C6..1CB`. The place / name words are written before each box.
 */
private const val REBELLION = 0x1B4
private const val REBELLION_END = 0x1C0
private const val PROVINCE_LOST = 0x1C0
private const val PROVINCE_LOST_END = 0x1C6
private const val REVOLT_FAILS = 0x1C6
private const val REVOLT_FAILS_END = 0x1CC
private const val POPULAR = 75

/** "The Marauding Army of " and "\nMeets the Roman Garrison" (`508D`, `50B0`). */
private const val GARRISON_HEAD = 0x3D9D
private const val GARRISON_TAIL = 0x3DB4

/** "Your fleet has\nnowhere to retreat\nand is destroyed!" (`52F4`). */
private const val NOWHERE_TO_RETREAT = 0x3DCE

/** `4C27`: the turn the foreign armies start (`cmp [634Ch],5; jnb`). */
private const val ARMIES_FROM = 5

/** `1EC0`: an event in 20 of 100; `1ED3`: 19 events; the storms, Nero's fiddle, the disease; "." (`1F7B`). */
private const val EVENT_ODDS = 20
private const val EVENT_COUNT = 19
private const val STORM_AT_SEA = 0
private const val STORM_AT_ANCHOR = 1
private const val NERO = 2
private const val DISEASE = 3
private const val FULL_STOP = 0x0ED1

/** `1F34..1F40`: event 0 pct = 10 + rand(10), event 1 rand(10). */
private const val STORM_BASE = 10
private const val STORM_SPREAD = 10

/** `4F27`'s DX after a takeover (Q-TURN-07). */
private const val TAKEOVER_DX = 0xFFFF

/**
 * One End Turn (`017f:09BA`), with the stack words the original leaks between calls and a [trace] in
 * `tools/turn.py`'s message format.
 */
class EndTurn(val m: GameMachine, val hooks: StrategicHooks) {
    /** `turn.py` messages, in order. */
    val trace: MutableList<String> = mutableListOf()

    /** Q-TURN-06: a first-move ghost's dest (the word an interrupt leaves at `4F27`'s `[bp-0Ah]`). */
    var ghostDest: Int = 0x0FE2

    /** Q-TURN-07 seam: `4E2D`'s `[bp-6]` when an interrupt replaced it. */
    var staleWord: Int? = null

    /** Q-TURN-07 seam: the DX a refused duel leaves (Task 7). */
    var refusedDx: Int? = null

    /** The DX the last call left (Q-TURN-07). */
    internal var dx: Int = 0

    /** `4F27`'s `[bp-0Ah]`: the last move's dest. */
    internal var lastDest: Int? = null

    private val s = GameState(m.ds)

    /** `09BA..0D12`, steps 1–12. */
    suspend fun GameScheduler.play() {
        m.cursor.push(null)
        s.turnStart()
        var income = 0
        for (p in 0 until GameState.PROVINCE_COUNT) {
            s.provinceEconomy(p)
            if (s.revoltDue(p)) revolt(p)
            income = (income + s.provinceIncome(p)) and 0xFFFF
        }
        foreignArmies()
        if (s.popularity > POPULAR) s.addPrestige(1)
        s.rankUp()
        s.turn += 1
        m.cursor.pop()
        redrawMap(m, NONE)
        s.collect(income)
        if (s.turn > 4) randomEvent(income)
    }

    /**
     * `0D13..0EE4` (the revolt test is the caller's, [revoltDue]): popularity (`0D41`) and prestige lost, status 0,
     * `+1B` FF, natives = 20·s8(unrest) + manpower (`0D84` signed byte `imul`, 16-bit). Legions 0..11 standing in [p]
     * (`+0C` only) fight in order: lost → disbanded and `494A(p)`; won → status 1, `+1B` 0, prestige back, stop.
     */
    internal suspend fun GameScheduler.revolt(p: Int) {
        val ds = m.ds
        s.losePopularity(s.provinceStatus(p))
        s.addPrestige(-provinceLoss(p))
        s.setProvinceStatus(p, 0)
        s.setRevolt(p, NONE)
        s.setNativeInfantry(p, (20 * s.unrest(p) + s.manpower(p)) and 0xFFFF)
        s.setNativeCavalry(p, 0)
        for (k in 0 until LEGION_SLOTS) {
            if (s.legionLoc(k) != p) continue
            ds.w16(REBELLION + 2, ds.u16(PLACE_NAMES + 2 * p))
            romanNumeral(ds, s.legionNumber(k))
            ds.w16(REBELLION + 8, GameState.LEGIONS + 20 * k)
            messageBox(m, concat(REBELLION, REBELLION_END))
            m.cursor.hide()
            if (!battle(p, k, NONE, "revolt in province $p, legion $k")) {
                s.disbandLegion(k)
                redrawMap(m, p)
                continue
            }
            s.setProvinceStatus(p, 1)
            s.setRevolt(p, 0)
            s.addPrestige(provinceLoss(p))
            break
        }
        if (s.revolt(p) != 0) {
            s.navyBack(p)
            ds.w16(PROVINCE_LOST + 2, ds.u16(PLACE_NAMES + 2 * p))
            messageBox(m, concat(PROVINCE_LOST, PROVINCE_LOST_END))
            trace += "revolt: province $p lost"
        } else {
            ds.w16(REVOLT_FAILS + 2, ds.u16(PLACE_NAMES + 2 * p))
            messageBox(m, concat(REVOLT_FAILS, REVOLT_FAILS_END))
            trace += "revolt: province $p holds"
        }
    }

    /**
     * `B06E(p, k, enemy)` through [StrategicHooks.landBattle]; DX 0 after it (Q-TURN-07). An ended army (`+08` 0,
     * Q-TURN-06, the ghost) never reaches the hook: `ov2:DF24..DFAA` stops the song (`df31` 5D20), writes the
     * legion's commander to `C28C`, counts a battle (`C0F8` u16 + 1), copies the army's `+02..+0D` to `C29A..C2A5`,
     * finds `C2A0` (its `+08`) 0 and returns a Roman win; DX 0 (the Q-TURN-07 default). EndTurn.battle owns only
     * the ended-army early return. Plan 4's landBattle still performs DF24..DFAA's setup (song stop, C28C, C0F8+1,
     * enemy record) for live armies and rebels.
     */
    internal suspend fun GameScheduler.battle(p: Int, k: Int, enemy: Int, what: String): Boolean {
        if (enemy != NONE && !s.armyActive(enemy)) {
            val ds = m.ds
            m.music.stop()
            ds.w16(BATTLES_FOUGHT, (ds.u16(BATTLES_FOUGHT) + 1) and 0xFFFF)
            ds.w8(BATTLE_COMMANDER, s.commander(k))
            ds.bytes.copyInto(ds.bytes, BATTLE_ENEMY, GameState.ARMIES + 14 * enemy + 2, GameState.ARMIES + 14 * enemy + 14)
            dx = 0
            trace += "$what: won, the army has ended (DFAA)"
            return true
        }
        val won = with(hooks) { landBattle(m, p, k, enemy) }
        dx = 0
        trace += "$what: ${if (won) "won" else "lost"}"
        return won
    }

    /** `4C24`, step 6: from turn 5, armies 0..10 alive march in slot order, then [raiseArmies], growth. */
    internal suspend fun GameScheduler.foreignArmies() {
        if (s.turn < ARMIES_FROM) return
        lastDest = null
        dx = 0
        for (a in 0 until ARMY_SLOTS) if (s.armyActive(a)) march(a)
        raiseArmies()
        s.armiesGrow()
        s.naviesGrow()
    }

    /**
     * `4F27(a)`, THE MARCH. Dest: a wanderer (`+00` 1) draws among its non-FF neighbours (DX 0, the `mul` at
     * `4F32`); a marcher in Italia is the ghost (Q-TURN-06): `+08` 0, dest = the last move's ([lastDest], else
     * [ghostDest]), DX 0; any other marcher draws among the neighbours of lower weight (province `+1E`, sea
     * `3D55[x]`), DX = its location (`4F7E`). With no candidate the original draws `rand(0)` and reads the stack
     * byte `[bp-14h]` (`4F6F..4F75`); unreachable with the shipped tables (only Italia, the ghost path, has no
     * lower neighbour), so the port checks it.
     *
     * Sea (dest ≥ 27, unsigned): [atSea]. Land: dest 0 sets up the garrison slot 12 (`4FFD`); each legion 0..11 in
     * dest fights (`501E`, won → `+08` 0, stop); the garrison fights for Italia (`506C`); an army still alive
     * disbands the legions there and stands in dest, taking it from Rome (`5118..51C3`, Q-TURN-01).
     */
    internal suspend fun GameScheduler.march(a: Int) {
        val ds = m.ds
        val loc = s.armyLoc(a)
        val dest: Int
        if (s.armyWanders(a) == 1) {
            val candidates = neighbours(ds, loc).filter { it != NONE }
            dest = candidates[m.rng.next(candidates.size)]
            dx = 0
        } else if (loc == 0) {
            s.clearArmy(a)
            dest = lastDest ?: ghostDest
            dx = 0
            trace += "army $a: the ghost, to $dest"
        } else {
            val candidates = neighbours(ds, loc).filter { it != NONE && marchWeight(it) < marchWeight(loc) }
            check(candidates.isNotEmpty()) { "army $a: no neighbour of $loc nearer Italia" }
            dest = candidates[m.rng.next(candidates.size)]
            dx = loc
        }
        lastDest = dest
        if (dest >= GameState.PROVINCE_COUNT) {
            atSea(a, dest)
            return
        }
        if (dest == 0) garrisonHeader()
        for (k in 0 until LEGION_SLOTS) {
            if (!s.legionActive(k) || s.legionLoc(k) != dest) continue
            messageBox(m, armyBox(m, a, dest, s.legionNumber(k), GameState.LEGIONS + 20 * k))
            if (battle(dest, k, a, "army $a meets legion $k in $dest")) {
                s.clearArmy(a)
                break
            }
        }
        if (dest == 0 && s.armyActive(a) && s.provinceStatus(0) != 0) garrison(a)
        if (!s.armyActive(a)) return
        for (k in 0 until LEGION_SLOTS) {
            if (s.legionLoc(k) != dest) continue
            s.disbandLegion(k)
            dx = 0
        }
        s.setArmyLoc(a, dest)
        if (s.provinceStatus(dest) == 0) return
        s.setRevolt(dest, NONE)
        s.setProvinceStatus(dest, 0)
        s.navyBack(dest)
        s.losePopularity(0)
        s.addPrestige(-provinceLoss(dest))
        dx = TAKEOVER_DX
        trace += "army $a takes province $dest"
    }

    /**
     * `51C5..523A`, an army onto a sea: `+01` = [sea]'s low byte. Fleets 0..2 in order, each starting with DX 0
     * (`51E6` imul): alive and `+06` (zero-extended, `51F4`) = [sea] → the `4BAC` box (`ptr 1100[f]`), `531F`,
     * `B0C2(6, f)` ([StrategicHooks.seaDuel]): value 2 (`and 2`) sinks the army, stop, DX 0 (Q-TURN-07 default);
     * 0 (refused) leaves B0C2's DX ([refusedDx], else 1 with a mouse, 0 without: slices 45, 49, the Q-TURN-07
     * default); 1 and 4 leave 0; value 4 (`and 4`) → [retreat].
     */
    internal suspend fun GameScheduler.atSea(a: Int, sea: Int) {
        val ds = m.ds
        s.setArmyLoc(a, sea and 0xFF)
        lastDest = sea
        for (f in 0 until ROME_FLEETS) {
            dx = 0
            if (!s.fleetActive(f) || s.fleetLoc(f) != sea) continue
            messageBox(m, armyBox(m, a, sea, 0, ds.u16(FLEET_NAMES + 2 * f)))
            s.marauders(a, m.rng)
            val r = with(hooks) { seaDuel(m, f, GameState.MARAUDERS) }
            trace += "army $a meets fleet $f at sea $sea: outcome $r"
            if (r and 2 != 0) return
            dx = if (r == 0) refusedDx ?: (if (ds.u16(MouseDriver.PRESENT) != 0) 1 else 0) else 0
            if (r and 4 != 0) retreat(f)
        }
    }

    /**
     * `5244(f)`, the forced retreat: w = `3D55[+06]`; the first `50EC` neighbour that is not FF, is a sea (≥ 27,
     * `5288`), weighs ≤ w (`ja`) and holds no navy 3..5 alive → `+06`, and the legion at `+09` (≠ FF, no type check)
     * gets `+0C`. None: `59D4(3DCE)`, `+08` FF (ships kept), the legion aboard disbanded (`4816`); DX 0.
     */
    internal suspend fun GameScheduler.retreat(f: Int) {
        val ds = m.ds
        val w = ds.u8(SEA_WEIGHTS + s.fleetLoc(f))
        val x = neighbours(ds, s.fleetLoc(f)).firstOrNull { n ->
            n != NONE && n >= GameState.PROVINCE_COUNT && ds.u8(SEA_WEIGHTS + n) <= w &&
                NAVIES.none { s.fleetLoc(it) == n && s.fleetActive(it) }
        }
        val g = s.fleetLegion(f)
        if (x != null) {
            s.setFleetLoc(f, x)
            if (g != NONE) s.setLegionLoc(g, x)
            trace += "fleet $f retreats to $x"
            return
        }
        messageBox(m, ds.cstr(NOWHERE_TO_RETREAT))
        s.setFleetStatus(f, NONE)
        if (g != NONE) s.disbandLegion(g)
        dx = 0
        trace += "fleet $f has nowhere to retreat"
    }

    /** Province `+1E` or sea `3D55[x]` (`4F8F`, `4F97`). */
    private fun marchWeight(loc: Int): Int =
        if (loc < GameState.PROVINCE_COUNT) s.weight(loc) else m.ds.u8(SEA_WEIGHTS + loc)

    /** `4FFD`: slot 12 becomes Rome's garrison: `+0B` = Italia's courage, type 2, not aboard, `+0A +0C +0E +0F +12` 0. */
    private fun garrisonHeader() {
        val g = GameState.GARRISON
        s.setLegionCourage(g, s.courage(0))
        s.setLegionType(g, 2)
        s.setLegionFleet(g, NONE)
        s.setLegionNumber(g, 0)
        s.setLegionLoc(g, 0)
        s.setLegionStatus(g, 0)
        s.setAfterBattle(g, 0)
        s.setLegionHome(g, 0)
    }

    /**
     * `506C..5112`: the box built in `[bp-64h]` (never `AC60`); a new commander (`4733`, its box) when slot 12 has
     * none or one not commanding; Italia's natives man it; won → the survivors go back, the army ends.
     */
    private suspend fun GameScheduler.garrison(a: Int) {
        val ds = m.ds
        val g = GameState.GARRISON
        val nation = ds.cstr(ds.u16(PLACE_NAMES + 2 * s.armyNation(a)))
        messageBox(m, ds.cstr(GARRISON_HEAD) + nation + ds.cstr(GARRISON_TAIL))
        val c = s.commander(g)
        if (c == NONE || s.commanderState(c) != 0) {
            messageBox(m, s.assignCommander(g, m.rng))
            trace += "commander ${s.commander(g)} to legion $g"
        }
        s.setInfantry(g, s.nativeInfantry(0))
        s.setCavalry(g, s.nativeCavalry(0))
        if (battle(0, g, a, "army $a meets the Roman Garrison")) {
            s.setNativeInfantry(0, s.infantry(g))
            s.setNativeCavalry(0, s.cavalry(g))
            s.clearArmy(a)
        }
    }

    /**
     * `1E98`, step 12: [demands] and its box; a demand standing (`ED8`/`EDA`) or `rand(100) ≥ 20` → no event. Else
     * n = rand(19) until repeatable (`0F02[3n]` 1) or not yet happened (`EDC[n]` 0); `EDC[n]` = FFFF. Its text in
     * `AC60`: 0/1 [storm] (nothing lost → silent, nothing paid) and [stormText]; 2 Nero's fiddle + `5974[2·rank]`, the next rank's name
     * (Q-TURN-04: rank 8 reads past the table) + "."; 3 [disease] (null → silent, nothing paid); else `ptr 0F48[n]`.
     * Then [applyEvent] and the box.
     */
    internal suspend fun GameScheduler.randomEvent(income: Int) {
        val ds = m.ds
        s.demands(m.rng)?.let {
            messageBox(m, it)
            trace += if (ds.u16(SHOW_DEMAND) != 0) "show" else "governor"
        }
        if (ds.u16(SHOW_DEMAND) != 0 || ds.u16(DEMAND) != 0) return
        event(income)
    }

    /** `1EB9..`, [randomEvent] once nothing is demanded: the `rand(100)` draw on. */
    internal suspend fun GameScheduler.event(income: Int) {
        val ds = m.ds
        if (m.rng.next(100) >= EVENT_ODDS) return
        var n: Int
        do {
            n = m.rng.next(EVENT_COUNT)
            val rep = ds.u8(EVENT_TABLE + 3 * n)
        } while (rep != 1 && (rep != 0 || ds.u16(EVENTS_DONE + 2 * n) != 0))
        ds.w16(EVENTS_DONE + 2 * n, 0xFFFF)
        val text = when (n) {
            STORM_AT_SEA, STORM_AT_ANCHOR -> {
                val pct = (if (n == STORM_AT_SEA) STORM_BASE else 0) + m.rng.next(STORM_SPREAD)
                val lost = s.storm(pct)
                if (lost == 0) return
                stormText(ds, n, lost)
            }
            NERO -> (ds.cstr(ds.u16(EVENT_TEXTS + 2 * n)) + ds.ptrStr(RANK_NAMES, s.rank + 1) + ds.cstr(FULL_STOP))
                .also { ds.strcpy(MESSAGE, it) }
            DISEASE -> s.disease(m.rng) ?: return
            else -> ds.cstr(ds.u16(EVENT_TEXTS + 2 * n)).also { ds.strcpy(MESSAGE, it) }
        }
        s.applyEvent(n, income)
        messageBox(m, text)
        trace += "event $n"
    }

    /** strcpy / strcat of the strings the words `[from, end)` point at, into `AC60` (`9E32`, `9DF2`). */
    private fun concat(from: Int, end: Int): String {
        val ds = m.ds
        val text = (from until end step 2).joinToString("") { ds.cstr(ds.u16(it)) }
        ds.strcpy(MESSAGE, text)
        return text
    }
}
