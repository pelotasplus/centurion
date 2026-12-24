package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.arena.ARENA_CROWD
import pl.pelotasplus.centurion.arena.ARENA_O
import pl.pelotasplus.centurion.arena.ARENA_P
import pl.pelotasplus.centurion.arena.fighterHp
import pl.pelotasplus.centurion.arena.fighterLevel
import pl.pelotasplus.centurion.arena.setFighterHp
import pl.pelotasplus.centurion.battle.BattleSim
import pl.pelotasplus.centurion.battle.CAV
import pl.pelotasplus.centurion.battle.GEN
import pl.pelotasplus.centurion.battle.INF
import pl.pelotasplus.centurion.battle.STATE_ORDERS
import pl.pelotasplus.centurion.battle.STATE_PANICKED
import pl.pelotasplus.centurion.battle.battleUnitCount
import pl.pelotasplus.centurion.battle.gridCell
import pl.pelotasplus.centurion.battle.setUnitMen
import pl.pelotasplus.centurion.battle.setUnitMorale
import pl.pelotasplus.centurion.battle.setUnitOrder
import pl.pelotasplus.centurion.battle.setUnitState
import pl.pelotasplus.centurion.battle.unitAddr
import pl.pelotasplus.centurion.battle.unitMen
import pl.pelotasplus.centurion.battle.unitMorale
import pl.pelotasplus.centurion.battle.unitOrder
import pl.pelotasplus.centurion.battle.unitSide
import pl.pelotasplus.centurion.battle.unitState
import pl.pelotasplus.centurion.battle.unitType
import pl.pelotasplus.centurion.battle.unitX
import pl.pelotasplus.centurion.battle.unitY
import pl.pelotasplus.centurion.naval.NAVAL_BASE_HULL
import pl.pelotasplus.centurion.naval.navalBurning
import pl.pelotasplus.centurion.naval.navalCrew
import pl.pelotasplus.centurion.naval.navalHull
import pl.pelotasplus.centurion.naval.navalHullSigned
import pl.pelotasplus.centurion.naval.navalKind
import pl.pelotasplus.centurion.naval.setNavalBurning
import pl.pelotasplus.centurion.naval.setNavalCrew
import pl.pelotasplus.centurion.naval.setNavalHull
import pl.pelotasplus.centurion.race.CRASH
import pl.pelotasplus.centurion.race.DOWN
import pl.pelotasplus.centurion.race.F_CDMG
import pl.pelotasplus.centurion.race.F_HORSE
import pl.pelotasplus.centurion.race.PLAYER
import pl.pelotasplus.centurion.race.RACE_OVER
import pl.pelotasplus.centurion.race.T_C
import pl.pelotasplus.centurion.race.T_HORSE
import pl.pelotasplus.centurion.race.raceAct
import pl.pelotasplus.centurion.race.raceCdmg
import pl.pelotasplus.centurion.race.raceHorse
import pl.pelotasplus.centurion.race.raceOrder
import pl.pelotasplus.centurion.race.raceState
import pl.pelotasplus.centurion.race.raceTop
import pl.pelotasplus.centurion.race.raceType
import pl.pelotasplus.centurion.race.setRaceCdmg
import pl.pelotasplus.centurion.race.setRaceHorse
import pl.pelotasplus.centurion.race.setRaceTop
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.SHIP_MEN

private const val BEST_MORALE = 99
private const val LESS_MORALE = 20
private const val CAVALRY_UNIT = 150
private const val MORE_HULL = 10
private const val DAMAGE = 5
private const val MORE_CONDITION = 10
private const val LESS_SPEED = 5

/** The player's own is 100 at the start, the others' 110. */
private const val LEAST_SPEED = 95
private const val HEALTH = 5
private const val APPLAUSE = 5
private const val MOST_APPLAUSE = 30

/** Sides of the land battle. */
private const val ROMANS = 0
private const val FOES = 1

/** Sides of the sea duel: the other way round. */
private const val FOE = 0
private const val ROME = 1

/** The helpers at [DebugPoint.Battle]. */
internal val BATTLE_HELPERS: List<Helper> = listOf(
    battle(
        "steady", "Steady the legion",
        value = { morale(standing(ROMANS)) },
        why = {
            val units = standing(ROMANS)
            when {
                units.isEmpty() -> "Nobody stands."
                units.all { ds.unitMorale(it) >= BEST_MORALE } -> "$BEST_MORALE is the most."
                else -> null
            }
        },
    ) { for (i in standing(ROMANS)) ds.setUnitMorale(i, maxOf(ds.unitMorale(i), BEST_MORALE)) },
    battle(
        "back", "Bring back the runaways",
        value = { "${runaways().size} running" },
        why = {
            when {
                runaways().isEmpty() -> "Nobody is running."
                // Else one press could turn a defeat into a victory: the winner is found only at the end.
                !undecided() -> "The battle is decided."
                runaways().none(::onItsCells) -> "They are among other units. Try again soon."
                else -> null
            }
        },
        // After Retreat they still count as retreating, see Q-LAND-08.
        note = "Runaways you bring back need an order.",
    ) {
        for (i in runaways().filter(::onItsCells)) {
            ds.setUnitState(i, STATE_ORDERS)
            ds.setUnitOrder(i, 0, ds.unitOrder(i, 0) and 0xC0)
        }
    },
    battle(
        "reinforce", "Reinforce",
        value = { k ->
            val men = units(ROMANS).filter { ds.unitType(it) != GEN }.sumOf(ds::unitMen)
            "$men of ${GameState(ds).run { infantry(k) + cavalry(k) }} men"
        },
        why = { if (reinforcements(it).isEmpty()) "No unit can take more men." else null },
    ) { for ((i, men) in reinforcements(it)) ds.setUnitMen(i, men) },
    battle(
        "shake", "Shake the enemy",
        value = { morale(foes()) },
        why = {
            when {
                foes().isEmpty() -> "Nobody stands."
                foes().all { ds.unitMorale(it) <= 1 } -> "It cannot be lower."
                else -> null
            }
        },
    ) {
        for (i in foes()) {
            val now = ds.unitMorale(i)
            if (now > 1) ds.setUnitMorale(i, maxOf(now - LESS_MORALE, 1))
        }
    },
)

/** The helpers at [DebugPoint.Sea]. */
internal val SEA_HELPERS: List<Helper> = listOf(
    sea(
        "repair", "Repair",
        value = { "hull ${navalHull(ROME)} of ${baseHull()}" },
        why = { if (navalHull(ROME) >= baseHull()) "The hull is whole." else null },
    ) { setNavalHull(ROME, minOf(navalHull(ROME) + MORE_HULL, baseHull())) },
    sea(
        "fire", "Put out the fire",
        value = { if (navalBurning(ROME) != 0) "burning" else "no fire" },
        why = { if (navalBurning(ROME) == 0) "Your ship is not on fire." else null },
    ) { setNavalBurning(ROME, 0) },
    sea(
        "crew", "Full crew",
        value = { "${navalCrew(ROME)} of ${fullCrew(it)}" },
        why = { if (navalCrew(ROME) >= fullCrew(it)) "It is full." else null },
    ) { setNavalCrew(ROME, fullCrew(it)) },
    sea(
        "damage", "Damage the enemy",
        value = { "hull ${navalHull(FOE)}" },
        why = { if (navalHull(FOE) <= 1) "Sinking it is up to you." else null },
    ) { setNavalHull(FOE, maxOf(navalHull(FOE) - DAMAGE, 1)) },
)

/** The helpers at [DebugPoint.Race]. */
internal val RACE_HELPERS: List<Helper> = listOf(
    race(
        "mend", "Mend the chariot",
        value = { "${raceCdmg(PLAYER)} of ${wholeChariot()}" },
        why = { outOfTheRace() ?: if (raceCdmg(PLAYER) >= wholeChariot()) "It is whole." else null },
    ) {
        setRaceCdmg(PLAYER, minOf(raceCdmg(PLAYER) + MORE_CONDITION, wholeChariot()))
        w16(F_CDMG, 0xFFFF)
    },
    race(
        "rest", "Rest the horses",
        value = { "${raceHorse(PLAYER)} of ${freshHorses()}" },
        why = { outOfTheRace() ?: if (raceHorse(PLAYER) >= freshHorses()) "They are fresh." else null },
    ) {
        setRaceHorse(PLAYER, minOf(raceHorse(PLAYER) + MORE_CONDITION, freshHorses()))
        w16(F_HORSE, 0xFFFF)
    },
    race(
        "slow", "Slow the others",
        value = { "top speed ${(0 until PLAYER).joinToString { "${raceTop(it)}" }}" },
        why = { if ((0 until PLAYER).all { raceTop(it) <= LEAST_SPEED }) "$LEAST_SPEED is the least." else null },
    ) {
        for (i in 0 until PLAYER) if (raceTop(i) > LEAST_SPEED) setRaceTop(i, maxOf(raceTop(i) - LESS_SPEED, LEAST_SPEED))
    },
)

/** The helpers at [DebugPoint.Bout]. */
internal val BOUT_HELPERS: List<Helper> = listOf(
    bout(
        "heal", "Heal",
        value = { "health ${fighterHp(ARENA_P)} of ${fullHealth()}" },
        why = { decidedBout() ?: if (fighterHp(ARENA_P) >= fullHealth()) "He is well." else null },
    ) { setFighterHp(ARENA_P, minOf(fighterHp(ARENA_P) + HEALTH, fullHealth())) },
    bout(
        "weaken", "Weaken the opponent",
        value = { "health ${fighterHp(ARENA_O)}" },
        why = { decidedBout() ?: if (fighterHp(ARENA_O) <= 1) "Beating him is up to you." else null },
    ) { setFighterHp(ARENA_O, maxOf(fighterHp(ARENA_O) - HEALTH, 1)) },
    bout(
        "crowd", "Please the crowd",
        value = { "${s16(ARENA_CROWD)} of $MOST_APPLAUSE" },
        why = { if (s16(ARENA_CROWD) >= MOST_APPLAUSE) "They love it." else null },
    ) { w16(ARENA_CROWD, minOf(s16(ARENA_CROWD) + APPLAUSE, MOST_APPLAUSE)) },
)

/** The Int is the legion. */
private fun battle(
    id: String, label: String,
    value: BattleSim.(Int) -> String, why: BattleSim.(Int) -> String?, note: String? = null, apply: BattleSim.(Int) -> Unit,
) = Helper(
    id, label, "Land battle", Pick.None,
    value = { ds, point, _ -> BattleSim(ds).value((point as DebugPoint.Battle).legion) },
    why = { ds, point, _ -> BattleSim(ds).why((point as DebugPoint.Battle).legion) },
    apply = { ds, point, _ -> BattleSim(ds).apply((point as DebugPoint.Battle).legion) },
    note = { note },
)

/** The Int is Rome's fleet. A hull can be below 0 until it is drawn next: the duel is decided then. */
private fun sea(
    id: String, label: String,
    value: DsImage.(Int) -> String, why: DsImage.(Int) -> String?, apply: DsImage.(Int) -> Unit,
) = Helper(
    id, label, "Sea duel", Pick.None,
    value = { ds, point, _ -> ds.value((point as DebugPoint.Sea).player) },
    why = { ds, point, _ ->
        if (ds.navalHullSigned(ROME) <= 0 || ds.navalHullSigned(FOE) <= 0) "The duel is decided."
        else ds.why((point as DebugPoint.Sea).player)
    },
    apply = { ds, point, _ -> ds.apply((point as DebugPoint.Sea).player) },
)

private fun race(id: String, label: String, value: DsImage.() -> String, why: DsImage.() -> String?, apply: DsImage.() -> Unit) = Helper(
    id, label, "Chariot race", Pick.None,
    value = { ds, _, _ -> ds.value() },
    why = { ds, _, _ -> if (ds.u16(RACE_OVER) != 0) "The race is over." else ds.why() },
    apply = { ds, _, _ -> ds.apply() },
)

private fun bout(id: String, label: String, value: DsImage.() -> String, why: DsImage.() -> String?, apply: DsImage.() -> Unit) = Helper(
    id, label, "Gladiators", Pick.None,
    value = { ds, _, _ -> ds.value() },
    why = { ds, _, _ -> ds.why() },
    apply = { ds, _, _ -> ds.apply() },
)

/** Those of [side] with men, also if they run or have left. */
private fun BattleSim.units(side: Int) =
    (1 until ds.battleUnitCount()).filter { ds.unitSide(it) == side && ds.unitMen(it) > 0 }

private fun BattleSim.standing(side: Int) = units(side).filter { ds.unitState(it) < STATE_PANICKED }

private fun BattleSim.foes() = standing(FOES).filter { ds.unitType(it) != GEN }

private fun BattleSim.runaways() = units(ROMANS).filter { ds.unitState(it) == STATE_PANICKED }

/** As [BattleSim.isOver] sees it. */
private fun BattleSim.undecided() = listOf(ROMANS, FOES).all { side -> standing(side).any { ds.unitType(it) != GEN } }

/** Runaways cross other units. One that stops there may be left without its cells: nobody could hit or click it. */
private fun BattleSim.onItsCells(i: Int): Boolean {
    val (w, h) = extents(ds.unitAddr(i))
    return (0 until w).all { x -> (0 until h).all { y -> ds.gridCell(ds.unitX(i) + x, ds.unitY(i) + y) == i } }
}

private fun BattleSim.morale(units: List<Int>): String {
    val low = units.minOfOrNull(ds::unitMorale) ?: return "nobody stands"
    val high = units.maxOf(ds::unitMorale)
    return if (low == high) "morale $low" else "morale $low to $high"
}

/** The units of [legion] that can take more men, with their new number. No arm gets more men than it came with. */
private fun BattleSim.reinforcements(legion: Int): List<Pair<Int, Int>> {
    val s = GameState(ds)
    return listOf(Triple(CAV, CAVALRY_UNIT, s.cavalry(legion)), Triple(INF, cohortSize(legion), s.infantry(legion)))
        .flatMap { (type, most, all) ->
            var room = all - units(ROMANS).filter { ds.unitType(it) == type }.sumOf(ds::unitMen)
            standing(ROMANS).filter { ds.unitType(it) == type }.mapNotNull { i ->
                val more = minOf(most - ds.unitMen(i), room)
                if (more <= 0) return@mapNotNull null
                room -= more
                i to ds.unitMen(i) + more
            }
        }
}

private fun DsImage.baseHull() = u8(NAVAL_BASE_HULL + navalKind(ROME))

/** As the duel starts: half without a legion (`ov5:B20E`). */
private fun DsImage.fullCrew(fleet: Int): Int {
    val men = u8(SHIP_MEN + navalKind(ROME))
    return if (GameState(this).fleetLegion(fleet) == NONE) men / 2 else men
}

private fun DsImage.wholeChariot() = u8(T_C + raceType(PLAYER))

private fun DsImage.freshHorses() = u8(T_HORSE + raceType(PLAYER))

/** From the order to crash on nothing may save him; and while he is down, his bars are not drawn. */
private fun DsImage.outOfTheRace(): String? {
    val falls = listOf(raceState(PLAYER), raceOrder(PLAYER)).any { it == CRASH || it == DOWN }
    return if (falls || raceAct(PLAYER) == 0) "You are out of the race." else null
}

/** The most a man of his level can start with (`ov3:B834`). */
private fun DsImage.fullHealth() = 10 + 9 * fighterLevel(ARENA_P)

private fun DsImage.decidedBout() =
    if (fighterHp(ARENA_P) <= 0 || fighterHp(ARENA_O) <= 0) "The bout is decided." else null
