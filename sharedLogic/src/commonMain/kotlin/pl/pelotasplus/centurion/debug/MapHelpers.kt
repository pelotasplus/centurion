package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.arena.MEN
import pl.pelotasplus.centurion.arena.manStatus
import pl.pelotasplus.centurion.arena.setManStatus
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.strategic.ARMY_SLOTS
import pl.pelotasplus.centurion.strategic.CAVALRY_CAP
import pl.pelotasplus.centurion.strategic.INFANTRY_CAP
import pl.pelotasplus.centurion.strategic.LAST_RACE
import pl.pelotasplus.centurion.strategic.LAST_SHOW
import pl.pelotasplus.centurion.strategic.NEGO_POPULARITY
import pl.pelotasplus.centurion.strategic.NEGO_RANK
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.PROVINCE_STATUS_NAMES
import pl.pelotasplus.centurion.strategic.RANK_NAMES
import pl.pelotasplus.centurion.strategic.RANK_THRESHOLDS
import pl.pelotasplus.centurion.strategic.SHIP_KINDS
import pl.pelotasplus.centurion.strategic.STATUS_NAMES
import pl.pelotasplus.centurion.strategic.occupy
import pl.pelotasplus.centurion.strategic.rankUp
import pl.pelotasplus.centurion.strategic.recallNavies
import kotlin.math.abs

private const val MOST_MONEY = 9999
private const val MOST_POPULARITY = 100

/** From 256 on, [rankUp] gives the highest rank, and with every province Rome's that ends the game. */
private const val MOST_PRESTIGE = 255
private const val MOST_RANK = 7
private const val MOST_TURN = 400
private const val YEAR_OF_TURN_0 = 275
private const val CITIZENS = 4
private const val CALM_UNREST = 1
private const val CALM_LOYALTY = 99
private const val BEST_COURAGE = 99

/** The shipyard allows 999. */
private const val MOST_SHIPS = 99
private const val MORE_SHIPS = 5

/** Legion and fleet status: moved or forming, until the next turn. */
private val HAS_ACTED = 1..2

/** A gladiator's status. On the map a taken one was picked but never fought (Q-ARENA-01). */
private const val FREE = 0
private const val TAKEN = 1

/** [LAST_SHOW] and [LAST_RACE] in a new game. */
private const val NEVER = 0xFFFF

private const val NOT_ROMAN = "Not Rome's."
private const val TOO_MUCH_PRESTIGE = "Prestige is above $MOST_PRESTIGE."

/** The helpers at [DebugPoint.Map]. */
internal val MAP_HELPERS: List<Helper> = listOf(
    money("money", 100),
    money("money1000", 1000),
    rome(
        "popularity", "Popularity $MOST_POPULARITY",
        value = { "$popularity" },
        why = { if (popularity >= MOST_POPULARITY) "$MOST_POPULARITY is the most." else null },
    ) { popularity = MOST_POPULARITY },
    rome(
        "rank", "Next rank",
        value = { ds.ptrStr(RANK_NAMES, rank) },
        why = {
            when {
                rank >= MOST_RANK -> "Only victory is higher."
                prestige > MOST_PRESTIGE -> TOO_MUCH_PRESTIGE
                else -> null
            }
        },
    ) { raiseRank(rank + 1) },
    rome(
        "prestige", "Prestige +10",
        value = { "$prestige" },
        why = { if (prestige >= MOST_PRESTIGE) "$MOST_PRESTIGE is the most." else null },
        note = {
            if (foreign().isEmpty()) "You hold every province: the next End Turn can win the game." else null
        },
    ) { prestige = minOf(prestige + 10, MOST_PRESTIGE) },
    rome(
        "games", "Games again",
        value = {
            val show = ds.u16(LAST_SHOW) == turn
            val race = ds.u16(LAST_RACE) == turn
            if (show && race) "both held" else if (show) "show held" else if (race) "race held" else "both free"
        },
        why = { if (ds.u16(LAST_SHOW) != turn && ds.u16(LAST_RACE) != turn) "You can hold both now." else null },
    ) { forgetGames() },
    rome(
        "on", "Ten years on",
        value = { year() },
        why = { if (turn >= MOST_TURN) "No later than this." else null },
        note = { "The year decides who can invade. The years between are not played." },
    ) { turn = minOf(turn + 10, MOST_TURN) },
    rome(
        "back", "Ten years back",
        value = { year() },
        why = { if (turn == 0) "The game starts here." else null },
    ) {
        turn = maxOf(turn - 10, 0)
        // The turn of the last show or race may come again.
        forgetGames()
    },
    province(
        "roman", "Make Roman",
        value = { status(it) },
        why = { p ->
            when {
                provinceStatus(p) != 0 -> "Rome's already."
                (0 until ARMY_SLOTS).any { armyActive(it) && armyLoc(it) == p } -> "A foreign army is there."
                foreign().size == 1 -> "The last one is yours to win."
                else -> null
            }
        },
    ) {
        occupy(it)
        recallNavies(it)
    },
    province(
        "status", "Better status",
        value = { status(it) },
        why = { roman(it) ?: if (provinceStatus(it) >= CITIZENS) "There is no better one." else null },
    ) {
        setProvinceStatus(it, provinceStatus(it) + 1)
        setTurnsInStatus(it, 0)
    },
    province(
        "calm", "Calm",
        value = { "unrest ${unrest(it)}, loyal ${loyalty(it)}" },
        why = {
            roman(it) ?: if (unrest(it) <= CALM_UNREST && loyalty(it) >= CALM_LOYALTY && revolt(it) == 0) "It is calm." else null
        },
    ) {
        setUnrest(it, minOf(unrest(it), CALM_UNREST))
        setLoyalty(it, maxOf(loyalty(it), CALM_LOYALTY))
        setRevolt(it, 0)
    },
    province(
        "manpower", "Full manpower",
        value = { "${manpower(it)} of ${maxManpower(it)}" },
        why = { roman(it) ?: if (manpower(it) >= maxManpower(it)) "It is full." else null },
    ) { setManpower(it, maxManpower(it)) },
    province(
        "talk", "Ready for a talk",
        value = {
            if (revolt(it) != 0) "it will fight" else "rank $rank/${rankGate(it)}, popularity $popularity/${popularityGate(it)}"
        },
        why = {
            when {
                provinceStatus(it) != 0 -> "Rome's already."
                rank < rankGate(it) -> if (prestige > MOST_PRESTIGE) TOO_MUCH_PRESTIGE else null
                popularity >= popularityGate(it) && revolt(it) == 0 -> "It will start friendly."
                else -> null
            }
        },
    ) {
        if (rank < rankGate(it)) raiseRank(rankGate(it))
        popularity = maxOf(popularity, popularityGate(it))
        setRevolt(it, 0)
    },
    legion(
        "strength", "Full strength",
        value = { "${infantry(it)} + ${cavalry(it)}" },
        why = {
            when {
                // Its fleet keeps the men per ship.
                legionFleet(it) != NONE -> "It is aboard a fleet."
                infantry(it) >= infantryCap(it) && cavalry(it) >= cavalryCap(it) -> "It is full."
                else -> null
            }
        },
    ) {
        setInfantry(it, maxOf(infantry(it), infantryCap(it)))
        setCavalry(it, maxOf(cavalry(it), cavalryCap(it)))
    },
    legion(
        "courage", "Best courage",
        value = { "${legionCourage(it)}" },
        why = { if (legionCourage(it) >= BEST_COURAGE) "$BEST_COURAGE is the most." else null },
    ) { setLegionCourage(it, BEST_COURAGE) },
    legion(
        "legion", "Legion acts again",
        value = { ds.ptrStr(STATUS_NAMES, legionStatus(it)) },
        why = { if (legionStatus(it) !in HAS_ACTED) "It can act now." else null },
    ) { setLegionStatus(it, 0) },
    fleet(
        "ships", "$MORE_SHIPS ships of each",
        value = { f -> (0 until SHIP_KINDS).joinToString { "${ships(f, it)}" } },
        why = { f ->
            when {
                fleetLegion(f) != NONE -> if (carries(f, fleetLegion(f))) "A legion is aboard." else "It still counts a lost legion as aboard."
                (0 until SHIP_KINDS).all { ships(f, it) >= MOST_SHIPS } -> "$MOST_SHIPS of each is the most."
                else -> null
            }
        },
    ) { f ->
        for (kind in 0 until SHIP_KINDS) {
            val now = ships(f, kind)
            if (now < MOST_SHIPS) setShips(f, kind, minOf(now + MORE_SHIPS, MOST_SHIPS))
        }
    },
    fleet(
        "fleet", "Fleet acts again",
        value = { ds.ptrStr(STATUS_NAMES, fleetStatus(it)) },
        why = { if (fleetStatus(it) !in HAS_ACTED) "It can act now." else null },
    ) { setFleetStatus(it, 0) },
    helper(
        "free", "Free all", "Gladiators", Pick.None,
        value = { "${takenMen().size} taken" },
        why = { if (takenMen().isEmpty()) "All are free." else null },
    ) { for (man in takenMen()) ds.setManStatus(man, FREE) },
)

private fun rome(
    id: String, label: String, value: GameState.() -> String, why: GameState.() -> String?,
    note: GameState.() -> String? = { null }, apply: GameState.() -> Unit,
) = Helper(
    id, label, "Rome", Pick.None,
    value = { ds, _, _ -> GameState(ds).value() },
    why = { ds, _, _ -> GameState(ds).why() },
    apply = { ds, _, _ -> GameState(ds).apply() },
    note = { GameState(it).note() },
)

private fun helper(
    id: String, label: String, group: String, pick: Pick,
    value: GameState.(Int) -> String, why: GameState.(Int) -> String?, apply: GameState.(Int) -> Unit,
) = Helper(
    id, label, group, pick,
    value = { ds, _, i -> GameState(ds).value(i) },
    why = { ds, _, i -> GameState(ds).why(i) },
    apply = { ds, _, i -> GameState(ds).apply(i) },
)

private fun province(
    id: String, label: String, value: GameState.(Int) -> String, why: GameState.(Int) -> String?, apply: GameState.(Int) -> Unit,
) = helper(id, label, "Province", Pick.Province, value, why, apply)

private fun legion(
    id: String, label: String, value: GameState.(Int) -> String, why: GameState.(Int) -> String?, apply: GameState.(Int) -> Unit,
) = helper(id, label, "Legion", Pick.Legion, value, { if (legionActive(it)) why(it) else "No such legion." }, apply)

private fun fleet(
    id: String, label: String, value: GameState.(Int) -> String, why: GameState.(Int) -> String?, apply: GameState.(Int) -> Unit,
) = helper(id, label, "Fleet", Pick.Fleet, value, { if (fleetActive(it)) why(it) else "No such fleet." }, apply)

private fun money(id: String, more: Int) = rome(
    id, "Money +$more",
    value = { "$treasury" },
    why = { if (treasury >= MOST_MONEY) "$MOST_MONEY is the most." else null },
) { treasury = minOf(treasury + more, MOST_MONEY) }

/** To [new], or higher if prestige is already due more. */
private fun GameState.raiseRank(new: Int) {
    prestige = maxOf(prestige, ds.u16(RANK_THRESHOLDS + 2 * (new - 1)) + 1)
    rankUp()
}

private fun GameState.forgetGames() {
    ds.w16(LAST_SHOW, NEVER)
    ds.w16(LAST_RACE, NEVER)
}

/** As the map's date shows it. */
private fun GameState.year() = (YEAR_OF_TURN_0 - turn).let { "${abs(it)} ${if (it > 0) "BC" else "AD"}" }

private fun GameState.foreign() = (0 until GameState.PROVINCE_COUNT).filter { provinceStatus(it) == 0 }

private fun GameState.roman(p: Int) = if (provinceStatus(p) == 0) NOT_ROMAN else null

private fun GameState.status(p: Int) = if (provinceStatus(p) == 0) "not Rome's" else ds.ptrStr(PROVINCE_STATUS_NAMES, provinceStatus(p))

private fun GameState.rankGate(p: Int) = ds.u8(NEGO_RANK + p)

private fun GameState.popularityGate(p: Int) = ds.u8(NEGO_POPULARITY + p)

private fun GameState.infantryCap(k: Int) = ds.u16(INFANTRY_CAP + 2 * legionType(k))

private fun GameState.cavalryCap(k: Int) = ds.u16(CAVALRY_CAP + 2 * legionType(k))

/** False for a lost legion, whose number the fleet keeps (Q-NAVAL-01). */
private fun GameState.carries(f: Int, k: Int) = legionActive(k) && legionFleet(k) == f

private fun GameState.takenMen() = (0 until MEN).filter { ds.manStatus(it) == TAKEN }
