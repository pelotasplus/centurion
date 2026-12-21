package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.timing.GameScheduler
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Sea rules on [SyntheticMap.ds] with listing tables poked: `5968` (ovl0_data) [0, 0, 1, 1, 2, 2, 3, 3, 3],
 * `8EDE` [50, 100, 200], Italia's first neighbour `50EC[0]` = 32 (Mare Tyrrhenum, listing BUILD FLEET).
 * RNG first draws (`076B`): 1B0F/E6F9 → rand(3) = 1; 1E54/32A4 → rand(3) = 0.
 */
class SeaRulesTest {
    private val ds: DsImage = SyntheticMap.ds()
    private val s = GameState(ds)
    private val rng = Rng(ds)

    init {
        listOf(0, 0, 1, 1, 2, 2, 3, 3, 3).forEachIndexed { i, v -> ds.w8(0x5968 + i, v) }
        listOf(50, 100, 200).forEachIndexed { i, v -> ds.w8(0x8EDE + i, v) }
        ds.w8(NEIGHBOURS, ITALIA_SEA)
        ds.w8(NEIGHBOURS + 8 * LAND_LOCKED, 3)
    }

    private fun fleet(f: Int, loc: Int, status: Int = 0, ships: List<Int> = listOf(0, 0, 0)) {
        s.setFleetLoc(f, loc)
        s.setFleetStatus(f, status)
        ships.forEachIndexed { i, v -> s.setShips(f, i, v) }
    }

    private fun army(a: Int, loc: Int, inf: Int, cav: Int, elephants: Int) {
        val at = GameState.ARMIES + 14 * a
        ds.w8(at + 1, loc)
        ds.w16(at + 4, cav)
        ds.w16(at + 6, inf)
        ds.w8(at + 0x0A, elephants)
    }

    private fun shipsOf(f: Int) = List(3) { s.ships(f, it) }

    /** `2D60`: alive → `A6A1`, alive at loc → `A69E[n]`, of them status 0 → `A69C`. */
    @Test
    fun countFleets() {
        fleet(0, 33, 0)
        fleet(1, 33, 1)
        fleet(2, 33, 0xFF)
        assertEquals(2, s.countFleets(33))
        assertEquals(2, ds.u8(FLEETS_ALIVE))
        assertEquals(1, ds.u8(READY_FLEETS))
        assertEquals(listOf(0, 1), List(2) { ds.u8(FLEETS_HERE + it) })
    }

    /** `531F`: men 4·(2·10 + 100) + 1000 = 1480; q = 1480 / 100 = 14, ships 14 + 14/8 = 15; `+0A` 1480 / 15 = 98. */
    @Test
    fun maraudersShips() {
        army(0, 30, 1000, 100, 10)
        rng.seed(0x1B0F, 0xE6F9)
        s.marauders(0, rng)
        assertEquals(listOf(0, 15, 0), shipsOf(GameState.MARAUDERS))
        assertEquals(30, s.fleetLoc(GameState.MARAUDERS))
        assertEquals(0, s.fleetStatus(GameState.MARAUDERS))
        assertEquals(0, s.fleetLegion(GameState.MARAUDERS))
        assertEquals(98, s.menPerShip(GameState.MARAUDERS))
    }

    /** Q-FLEET-03: men below one ship of kind 0 (50) → ships 0, `+0A` 0, no divide error. */
    @Test
    fun Q_FLEET_03_zeroShips() {
        fleet(GameState.MARAUDERS, 0, 0, listOf(7, 7, 7))
        s.setMenPerShip(GameState.MARAUDERS, 9)
        army(2, 31, 40, 0, 0)
        rng.seed(0x1E54, 0x32A4)
        s.marauders(2, rng)
        assertEquals(listOf(0, 0, 0), shipsOf(GameState.MARAUDERS))
        assertEquals(0, s.menPerShip(GameState.MARAUDERS))
        assertEquals(2, s.fleetLegion(GameState.MARAUDERS))

        // men 4·(2·2 + 5) + 10 = 46 < 50; swapped cav/inf weights (61) would give 1 ship.
        army(2, 31, 10, 5, 2)
        s.setMenPerShip(GameState.MARAUDERS, 9)
        rng.seed(0x1E54, 0x32A4)
        s.marauders(2, rng)
        assertEquals(listOf(0, 0, 0), shipsOf(GameState.MARAUDERS))
        assertEquals(0, s.menPerShip(GameState.MARAUDERS))
    }

    /** `2458` gates in order; the earlier wins. */
    @Test
    fun shipyardRefusals() {
        ds.w8(0x5971, 4)
        assertEquals(Yard.Refused(0x1274), s.shipyard(LAND_LOCKED))

        ds.w8(0x5971, 0)
        fleet(3, ITALIA_SEA, 0)
        assertEquals(Yard.Refused(0x1218), s.shipyard(ITALIA))

        ds.w8(0x5971, 4)
        assertEquals(Yard.Refused(0x128C), s.shipyard(ITALIA))
        fleet(3, ITALIA_SEA, 0xFF)

        ds.w8(0x5971, 8)
        repeat(3) { fleet(it, 33, 0) }
        assertEquals(Yard.Refused(0x12B6), s.shipyard(ITALIA))

        ds.w8(0x5971, 2)
        fleet(1, 33, 0xFF)
        fleet(2, 33, 0xFF)
        assertEquals(Yard.Refused(0x1244), s.shipyard(ITALIA))
        ds.w8(0x5971, 4)
        assertEquals(Yard.Open(1, false), s.shipyard(ITALIA))
    }

    /** `24A0..24D7`: a fleet alive at the shipyard is reinforced and skips gates 4–5 but not gate 2. */
    @Test
    fun shipyardReinforce() {
        fleet(0, ITALIA_SEA, 0)
        ds.w8(0x5971, 2)
        assertEquals(Yard.Open(0, true), s.shipyard(ITALIA))
        ds.w8(0x5971, 0)
        assertEquals(Yard.Refused(0x1218), s.shipyard(ITALIA))
    }

    /** Q-FLEET-01: a dead slot's ships revive the fleet with no purchase. */
    @Test
    fun Q_FLEET_01_deadSlotShips() {
        fleet(0, 33, 0)
        fleet(1, 33, 0xFF, listOf(5, 0, 0))
        ds.w8(0x5971, 4)
        s.treasury = 150
        assertEquals(Yard.Open(1, false), s.shipyard(ITALIA))
        s.closeShipyard(ITALIA, 1, false, listOf(5, 0, 0))
        assertEquals(2, s.fleetStatus(1))
        assertEquals(listOf(5, 0, 0), shipsOf(1))
        assertEquals(ITALIA_SEA, s.fleetLoc(1))
        assertEquals(ITALIA, s.fleetHome(1))
        assertEquals(0xFF, s.fleetLegion(1))
        assertEquals(150, s.treasury)
    }

    /** `2642`: a new slot with no ships stays dead; `2667`: reinforce sets Forming only when it grew. */
    @Test
    fun closeShipyardEdges() {
        fleet(1, 0x44, 0xFF)
        s.setFleetHome(1, 9)
        s.closeShipyard(ITALIA, 1, false, listOf(0, 0, 0))
        assertEquals(0xFF, s.fleetStatus(1))
        assertEquals(0x44, s.fleetLoc(1))
        assertEquals(9, s.fleetHome(1))

        fleet(0, ITALIA_SEA, 0, listOf(4, 3, 4))
        s.closeShipyard(ITALIA, 0, true, listOf(4, 3, 4))
        assertEquals(0, s.fleetStatus(0))
        s.setShips(0, 0, 5)
        s.closeShipyard(ITALIA, 0, true, listOf(4, 3, 4))
        assertEquals(2, s.fleetStatus(0))
    }

    /** Q-NAVAL-01: `4816` leaves fleet `+09` and legion `+11`. */
    @Test
    fun Q_NAVAL_01_staleLegion() {
        fleet(0, 33, 0)
        s.setFleetLegion(0, 1)
        s.setLegionType(1, 0)
        s.setLegionFleet(1, 0)
        s.setCommander(1, 0)
        s.disbandLegion(1)
        assertEquals(1, s.fleetLegion(0))
        assertEquals(0, s.legionFleet(1))
        assertEquals(0xFF, s.legionType(1))
    }

    /**
     * Q-NAVAL-01: `2C3D..2C49` writes `+0C` of the legion in `+09` without checking it is alive. Fleet 0 `+09` = 1,
     * legion 1 disbanded; 33 → 32 past navy 3 (duel outcome 2, `and 2` set) → legion 1 `+0C` = 32, type still FF.
     */
    @Test
    fun Q_NAVAL_01_deadLegionRidesAlong() {
        fleet(0, 33, 0)
        s.setFleetLegion(0, 1)
        s.setLegionType(1, 0)
        s.setLegionLoc(1, 33)
        s.setLegionFleet(1, 0)
        s.disbandLegion(1)
        SyntheticMap.fleet(ds, 3, 32)
        val duels = mutableListOf<String>()
        val hooks = object : StrategicHooks {
            override suspend fun GameScheduler.seaDuel(m: GameMachine, player: Int, ai: Int): Int {
                duels += "seaDuel($player,$ai)"
                return 2
            }
        }
        var moved: Boolean? = null
        GameScheduler().start { moved = fleetMoveTo(SyntheticMap.machine(ds = ds), 0, 32, hooks) }
        assertEquals(true, moved)
        assertEquals(listOf("seaDuel(0,3)"), duels)
        assertEquals(32, s.fleetLoc(0))
        assertEquals(32, s.legionLoc(1))
        assertEquals(0xFF, s.legionType(1))
    }

    /** `53F8`: navies 3..5 homed at p → `+08` FF. */
    @Test
    fun recallNavies() {
        for (f in 3..5) fleet(f, 33, 0)
        s.setFleetHome(3, 4)
        s.setFleetHome(4, 9)
        s.setFleetHome(5, 4)
        s.recallNavies(4)
        assertEquals(listOf(0xFF, 0, 0xFF), (3..5).map { s.fleetStatus(it) })
    }

    /**
     * `541F` with the listing tables `3D90` (u16: 1, 2, 1) and `3D96` (u16: 50, 100, 30): fleet 4 (k 1) had ships →
     * kind 2 gets 100; dead fleet 5 (k 2) had none → kind 1 gets 30/5 = 6 and comes alive; fleet 3 homed elsewhere stays.
     */
    @Test
    fun navyBack() {
        listOf(1, 2, 1).forEachIndexed { i, v -> ds.w16(NAVY_KINDS + 2 * i, v) }
        listOf(50, 100, 30).forEachIndexed { i, v -> ds.w16(NAVY_SHIPS + 2 * i, v) }
        fleet(3, 33, 1, listOf(4, 5, 6))
        s.setFleetHome(3, 9)
        fleet(4, 33, 1, listOf(7, 0, 3))
        s.setFleetHome(4, 20)
        fleet(5, 34, 0xFF, listOf(0, 0, 0))
        s.setFleetHome(5, 20)
        s.navyBack(20)
        assertEquals(listOf(4, 5, 6), shipsOf(3))
        assertEquals(1, s.fleetStatus(3))
        assertEquals(listOf(0, 0, 100), shipsOf(4))
        assertEquals(0, s.fleetStatus(4))
        assertEquals(listOf(0, 6, 0), shipsOf(5))
        assertEquals(0, s.fleetStatus(5))
    }

    private companion object {
        const val ITALIA = 0
        const val ITALIA_SEA = 32
        const val LAND_LOCKED = 4
    }
}
