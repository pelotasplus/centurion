package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.BATTLES_FOUGHT
import pl.pelotasplus.centurion.strategic.BATTLE_COMMANDER
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY
import pl.pelotasplus.centurion.strategic.LEVELS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BattleSetupTest {
    private fun baseDs(): DsImage = DsImage().apply {
        // UNIT_WIDTH (0x6AE8): CAV=2, ELE=2, INF=2, GEN=1
        w8(UNIT_WIDTH + CAV, 2)
        w8(UNIT_WIDTH + ELE, 2)
        w8(UNIT_WIDTH + INF, 2)
        w8(UNIT_WIDTH + GEN, 1)
        // UNIT_DEPTH (0x6AEC): CAV=2, ELE=3, INF=2, GEN=2
        w8(UNIT_DEPTH + CAV, 2)
        w8(UNIT_DEPTH + ELE, 3)
        w8(UNIT_DEPTH + INF, 2)
        w8(UNIT_DEPTH + GEN, 2)
        // COHORT_MIN (0x7402): difficulties 0..3 -> 500, 400, 300, 200
        w16(COHORT_MIN + 0, 500)
        w16(COHORT_MIN + 2, 400)
        w16(COHORT_MIN + 4, 300)
        w16(COHORT_MIN + 6, 200)
        // INIT_ANIM (0x7244 + side + 2*type): distinctive values for verification
        for (t in 0..3) {
            for (s in 0..1) {
                w8(INIT_ANIM + s + 2 * t, 0x10 + t * 2 + s)
            }
        }
    }

    @Test
    fun initGridStampsExactDiamondWalls() {
        val ds = baseDs()
        // Sentinel bytes immediately before and after the 0x900-byte grid
        ds.w8(HEAP_GRID - 1, 0x5A)
        ds.w8(HEAP_GRID + GRID_SIZE, 0xA5)
        // Pre-fill grid and state with non-zero values to verify clearing
        for (k in 0 until GRID_SIZE) ds.w8(HEAP_GRID + k, 0x33)
        ds.w8(END_COUNTER, 7)
        ds.w8(ENEMY_FORMATION, 2)

        val sim = BattleSim(ds)
        sim.initGrid()

        assertEquals(HEAP_GRID, ds.battleGridBase())
        assertEquals(0, ds.u8(END_COUNTER))
        assertEquals(0xFF, ds.u8(ENEMY_FORMATION))

        val expectedWalls = buildSet {
            for (i in 0 until 19) add((18 - i) to i)
            for (i in 0 until 24) {
                add(i to (23 + i))
                add((43 - i) to (23 - i))
            }
            for (i in 0 until 20) add((24 + i) to (47 - i))
            for (i in 19..21) add(0 to i)
            add(19 to 0)
        }

        for (x in 0 until GRID_STRIDE) {
            for (y in 0 until GRID_STRIDE) {
                val expected = if ((x to y) in expectedWalls) WALL else 0
                assertEquals(expected, ds.gridCell(x, y), "cell ($x,$y)")
            }
        }
        assertEquals(0, ds.gridCell(20, 20))
        assertEquals(WALL, ds.gridCell(0, 19))
        assertEquals(WALL, ds.gridCell(0, 20))
        assertEquals(WALL, ds.gridCell(0, 21))
        assertEquals(WALL, ds.gridCell(19, 0))
        assertEquals(WALL, ds.gridCell(43, 28))

        // Out-of-range coordinates clipped by 0 <= x,y < 48 must not corrupt surrounding DS memory
        sim.wall(-1, 0)
        sim.wall(48, 0)
        sim.wall(0, -1)
        sim.wall(0, 48)
        sim.wall(43, 47) // in range (43 < 48, 47 < 48), verify wall works and doesn't overflow
        assertEquals(WALL, ds.gridCell(43, 47))
        assertEquals(0x5A, ds.u8(HEAP_GRID - 1))
        assertEquals(0xA5, ds.u8(HEAP_GRID + GRID_SIZE))
    }

    @Test
    fun rosterCohortSizingByDifficulty() {
        val expectedCohorts = listOf(500, 400, 350, 350)
        val expectedInfUnits = listOf(9, 11, 12, 12) // ceil(4200 / cohort)

        for (diff in 0..3) {
            val ds = baseDs()
            ds.w8(LEVELS, diff)
            val legion = 2
            val legAddr = GameState.LEGIONS + 20 * legion
            ds.w16(legAddr + 0x06, 4200) // infantry
            ds.w16(legAddr + 0x08, 300) // cavalry -> 2 units (150 each)
            ds.w8(legAddr + 0x0B, 72) // Roman morale

            // Enemy: 25 elephants (2 units: 20, 5), 200 cav (2 units: 150, 50), 600 inf (2 units: 500, 100), 1 gen
            ds.w8(BATTLE_ENEMY + 8, 25)
            ds.w16(BATTLE_ENEMY + 2, 200)
            ds.w16(BATTLE_ENEMY + 4, 600)
            ds.w8(BATTLE_ENEMY + 10, 55) // enemy morale

            val sim = BattleSim(ds)
            sim.buildRoster(legion)

            val rInfUnits = expectedInfUnits[diff]
            val rUnits = 2 + rInfUnits + 1
            val eUnits = 2 + 2 + 2 + 1
            assertEquals(eUnits, ds.u16(ENEMY_UNITS_COUNT), "diff=$diff enemy count")
            assertEquals(rUnits, ds.u16(ROMAN_UNITS_COUNT), "diff=$diff roman count")
            assertEquals(rUnits + eUnits + 1, ds.battleUnitCount(), "diff=$diff total count")
            assertEquals(HEAP_UNITS, ds.battleUnitsBase())
            assertEquals(HEAP_PENDING, ds.battlePendingBase())

            // Verify unit 0 unused (all zeroes)
            for (b in 0 until UNIT_SIZE) assertEquals(0, ds.u8(ds.unitAddr(0) + b))

            // Verify exact order: Roman cav (2), Roman inf (rInfUnits), Roman gen (1)
            var idx = 1
            for (k in 0 until 2) {
                assertEquals(CAV, ds.unitType(idx), "diff=$diff unit $idx")
                assertEquals(0, ds.unitSide(idx))
                assertEquals(3, ds.unitFacing(idx))
                assertEquals(150, ds.unitMen(idx))
                assertEquals(72, ds.unitMorale(idx))
                assertEquals(0xFFFF, ds.unitTurning(idx))
                assertEquals(0x80, ds.unitOrder(idx, 0))
                assertEquals(0x80, ds.unitOrder(idx, 1))
                assertEquals(0x80, ds.unitOrder(idx, 2))
                assertEquals(0x10 + CAV * 2 + 0, ds.unitAnim(idx))
                idx++
            }
            var remInf = 4200
            val cohort = expectedCohorts[diff]
            for (k in 0 until rInfUnits) {
                val expectedMen = minOf(cohort, remInf)
                remInf -= cohort
                assertEquals(INF, ds.unitType(idx), "diff=$diff unit $idx")
                assertEquals(0, ds.unitSide(idx))
                assertEquals(3, ds.unitFacing(idx))
                assertEquals(expectedMen, ds.unitMen(idx), "diff=$diff cohort $k")
                idx++
            }
            assertEquals(idx, ds.u8(ROMAN_GENERAL), "diff=$diff C298 roman general id")
            assertEquals(GEN, ds.unitType(idx))
            assertEquals(0, ds.unitSide(idx))
            assertEquals(3, ds.unitFacing(idx))
            assertEquals(5, ds.unitMen(idx))
            idx++

            // Enemy: ele (20, 5), cav (150, 50), inf (500, 100), gen (5)
            val expectedEnemy = listOf(
                ELE to 20, ELE to 5,
                CAV to 150, CAV to 50,
                INF to 500, INF to 100,
                GEN to 5,
            )
            for ((type, men) in expectedEnemy) {
                assertEquals(type, ds.unitType(idx), "diff=$diff enemy unit $idx")
                assertEquals(1, ds.unitSide(idx))
                assertEquals(1, ds.unitFacing(idx))
                assertEquals(men, ds.unitMen(idx))
                assertEquals(55, ds.unitMorale(idx))
                assertEquals(0x10 + type * 2 + 1, ds.unitAnim(idx))
                idx++
            }
            assertEquals(ds.battleUnitCount(), idx)
        }

        // Upper cohort cap of 500: at diff=3 (COHORT_MIN=200), 7200/12 = 600 -> clamped to 500 (15 cohorts)
        val capDs = baseDs()
        capDs.w8(LEVELS, 3)
        val legAddr = GameState.LEGIONS
        capDs.w16(legAddr + 0x06, 7200)
        capDs.w16(legAddr + 0x08, 0)
        capDs.w8(legAddr + 0x0B, 60)
        val capSim = BattleSim(capDs)
        capSim.buildRoster(0)
        // 15 Roman inf + 1 Roman gen = 16 Roman units; first 14 cohorts have 500 men, 15th has 200
        assertEquals(16, capDs.u16(ROMAN_UNITS_COUNT))
        for (u in 1..14) assertEquals(500, capDs.unitMen(u), "capped cohort $u")
        assertEquals(200, capDs.unitMen(15))

        // addUnits signed 16-bit total: 0x8000 (-32768) creates 0 units
        capDs.w16(NEXT_UNIT_ID, 1)
        capSim.addUnits(0x8000, 500, INF, 3, 0, 70)
        assertEquals(1, capDs.u16(NEXT_UNIT_ID))
    }

    @Test
    fun Q_LAND_03_slot17AndUnplacedUnits() {
        val ds = baseDs()
        val sim = BattleSim(ds)
        sim.initGrid()

        // Synthetic formation 0 at DS:9000 with base0 = (8, 12), base1 = (30, 30)
        // Slots 0..16 placed in non-overlapping 2x2 cells inside the diamond (x in 14..32, y in 16..28)
        // Slot 17 reads rec + 0x24 = base0 = (8, 12) -> base0 + base0 = (16, 24) inside the diamond!
        val rec = 0x9000
        ds.w16(FORMATION_PTRS + 0, rec)
        ds.w8(rec + 0x24, 8) // base0.x
        ds.w8(rec + 0x25, 12) // base0.y
        ds.w8(rec + 0x26, 30)
        ds.w8(rec + 0x27, 30)
        // Place 17 non-overlapping 2x2 slots relative to (8, 12), keeping (16, 24) free for slot 17!
        val relSlots = listOf(
            // row y = 18 (rel y = 6): x = 14,16,18,20,22,24 (rel x = 6,8,10,12,14,16)
            6 to 6, 8 to 6, 10 to 6, 12 to 6, 14 to 6, 16 to 6,
            // row y = 20 (rel y = 8): x = 14,16,18,20,22,24
            6 to 8, 8 to 8, 10 to 8, 12 to 8, 14 to 8, 16 to 8,
            // row y = 22 (rel y = 10): x = 14,16,18,20,22
            6 to 10, 8 to 10, 10 to 10, 12 to 10, 14 to 10,
        )
        assertEquals(17, relSlots.size)
        for ((slot, xy) in relSlots.withIndex()) {
            ds.w8(rec + 2 + 2 * slot, xy.first)
            ds.w8(rec + 3 + 2 * slot, xy.second)
        }

        // Build 19 Roman infantry units directly (total = 19 * 500 = 9500)
        ds.w16(BATTLE_UNITS, HEAP_UNITS)
        ds.w16(BATTLE_PENDING, HEAP_PENDING)
        ds.w16(BATTLE_COUNT, 20) // unit 0 unused + 19 units
        ds.w16(NEXT_UNIT_ID, 1)
        sim.addUnits(19 * 500, 500, INF, 3, 0, 70)

        sim.deploy(formation = 0, side = 0)

        // Units 1..16 occupy slots 0..15, unit 17 occupies slot 16
        for (slot in 0..16) {
            val u = slot + 1
            val (rx, ry) = relSlots[slot]
            assertEquals(8 + rx, ds.unitX(u), "unit $u x")
            assertEquals(12 + ry, ds.unitY(u), "unit $u y")
            assertEquals(slot, ds.unitOrder(u, 0), "unit $u slot")
            assertEquals(u, ds.gridCell(8 + rx, 12 + ry), "unit $u on grid")
        }
        // Unit 18 takes slot 17 -> reads rec + 0x24 = base0 = (8, 12) -> deployed at (16, 24)
        assertEquals(16, ds.unitX(18))
        assertEquals(24, ds.unitY(18))
        assertEquals(17, ds.unitOrder(18, 0))
        assertEquals(18, ds.gridCell(16, 24))

        // Unit 19 stays unplaced at (0, 0), off grid, order1 = 0x80
        assertEquals(0, ds.unitX(19))
        assertEquals(0, ds.unitY(19))
        assertEquals(0x80, ds.unitOrder(19, 0))
        assertEquals(0, ds.gridCell(0, 0))
        for (x in 0 until GRID_STRIDE) {
            for (y in 0 until GRID_STRIDE) {
                assertFalse(ds.gridCell(x, y) == 19, "unit 19 must not be placed on grid")
            }
        }

        // Now run assignOrders with a 1-row (17-byte) TacticsTable where slot 17 and slot 0x80 are OOB
        val tactics = TacticsTable(ByteArray(17) { (0xC1 + it).toByte() })
        val tacRec = TACTIC_RECORDS // formation 0, tactic 0
        ds.w16(tacRec + 2, 0) // order1 offset = 0
        ds.w16(tacRec + 4, 0xFFFF) // order2 = none
        ds.w16(tacRec + 6, 0xFFFF) // order3 = none

        sim.assignOrders(formation = 0, tactic = 0, side = 0, tactics = tactics)

        // Units 1..17 get in-bounds orders from row 0
        for (slot in 0..16) {
            val u = slot + 1
            assertEquals((0xC1 + slot) and 0xFF, ds.unitOrder(u, 0), "unit $u order1")
            assertEquals(0x80, ds.unitOrder(u, 1))
            assertEquals(0x80, ds.unitOrder(u, 2))
            assertEquals(STATE_ORDERS, ds.unitState(u))
        }
        // Unit 18 (slot 17) and unit 19 (slot 0x80) are OOB in TacticsTable -> deterministic 0x80, state = 1
        assertEquals(0x80, ds.unitOrder(18, 0))
        assertEquals(STATE_ORDERS, ds.unitState(18))
        assertEquals(0x80, ds.unitOrder(19, 0))
        assertEquals(STATE_ORDERS, ds.unitState(19))
    }

    @Test
    fun Q_LAND_03_enterEndedArmyReturnsFalse() {
        val ds = baseDs()
        val legion = 1
        val enemy = 3
        ds.w8(GameState.LEGIONS + 20 * legion + 0x10, 5) // commander 5
        ds.w16(BATTLES_FOUGHT, 7)
        val armyRec = GameState.ARMIES + 14 * enemy + 2
        ds.w16(armyRec + 0, 9) // nation
        ds.w16(armyRec + 2, 100) // cav
        ds.w16(armyRec + 4, 500) // inf
        ds.w16(armyRec + 6, 0) // inactive / ended!
        ds.w8(armyRec + 8, 0)
        ds.w8(armyRec + 9, 50)
        ds.w8(armyRec + 10, 60)

        val sim = BattleSim(ds)
        assertFalse(sim.enter(province = 9, legion = legion, enemy = enemy))
        assertEquals(5, ds.u8(BATTLE_COMMANDER))
        assertEquals(8, ds.u16(BATTLES_FOUGHT))
        assertEquals(9, ds.u16(BATTLE_ENEMY + 0))
        assertEquals(0, ds.u16(BATTLE_ENEMY + 6))

        // Active province garrison (enemy = 0xFF) returns true
        val prov = GameState.PROVINCES + 32 * 11
        ds.w16(prov + 0x04, 1500)
        ds.w16(prov + 0x06, 300)
        ds.w8(prov + 0x0E, 65)
        ds.w8(prov + 0x0F, 40)
        ds.w8(prov + 0x10, 10)
        assertTrue(sim.enter(province = 11, legion = legion, enemy = 0xFF))
        assertEquals(9, ds.u16(BATTLES_FOUGHT))
        assertEquals(11, ds.u16(BATTLE_ENEMY + 0))
        assertEquals(300, ds.u16(BATTLE_ENEMY + 2))
        assertEquals(1500, ds.u16(BATTLE_ENEMY + 4))
        assertEquals(0xFFFF, ds.u16(BATTLE_ENEMY + 6))
        assertEquals(10, ds.u8(BATTLE_ENEMY + 8))
        assertEquals(40, ds.u8(BATTLE_ENEMY + 9))
        assertEquals(65, ds.u8(BATTLE_ENEMY + 10))
    }

    @Test
    fun Q_LAND_05_formationBucketOverflow() {
        val ds = baseDs()
        val nation = 2
        val style = 1
        ds.w16(BATTLE_ENEMY, nation)
        ds.w8(GameState.PROVINCES + 32 * nation + 0x1A, style)
        // enemyUnits = 18 -> bucket = (18 - 2) >> 2 = 4 -> row = (style * 4 + 4) * 5 = (4 + 4) * 5 = 40
        // Spills into style 2, bucket 0!
        ds.w16(ENEMY_UNITS_COUNT, 18)
        val spillRow = (style * 4 + 4) * 5
        ds.w8(ENEMY_FORM_ODDS + spillRow + 0, 0)
        ds.w8(ENEMY_FORM_ODDS + spillRow + 1, 0)
        ds.w8(ENEMY_FORM_ODDS + spillRow + 2, 0)
        ds.w8(ENEMY_FORM_ODDS + spillRow + 3, 100)
        ds.w8(ENEMY_FORM_ODDS + spillRow + 4, 0)

        // Pre-seed C2A9 to a stale non-0xFF value to verify pickEnemyFormation resets C2A9 = 0xFF
        ds.w8(ENEMY_FORMATION, 2)
        val rng = Rng(ds).apply { seed(0x1234, 0x5678) }
        val sim = BattleSim(ds)

        val picked = sim.pickEnemyFormation(rng)
        assertEquals(3, picked)
        assertEquals(3, ds.u8(ENEMY_FORMATION))

        // Verify 8-bit bucket truncation: enemyUnits = 1 -> ((1 - 2) & 0xFFFF) >> 2 = 0x3FFF -> & 0xFF = 0xFF
        ds.w16(ENEMY_UNITS_COUNT, 1)
        val truncRow = ((style * 4 + 0xFF) * 5) and 0xFFFF
        ds.w8((ENEMY_FORM_ODDS + truncRow + 0) and 0xFFFF, 0)
        ds.w8((ENEMY_FORM_ODDS + truncRow + 1) and 0xFFFF, 100)
        val pickedTrunc = sim.pickEnemyFormation(rng)
        assertEquals(1, pickedTrunc)
        assertEquals(1, ds.u8(ENEMY_FORMATION))
    }

    @Test
    fun afterSetupSetsInexperiencedAndMarksElephants() {
        val ds = baseDs()
        val legion = 0
        val legAddr = GameState.LEGIONS + 20 * legion
        ds.w8(legAddr + 0x0F, 0) // inexperienced
        ds.w8(BATTLE_ENEMY + 8, 20) // 20 elephants
        ds.w16(BATTLE_INEXP + 2, 0x1234) // C290 sentinel
        ds.w8(IDLE_TICKS + 0, 9)
        ds.w8(IDLE_TICKS + 1, 8)
        ds.w16(SIDE_MOVED + 0, 1)
        ds.w16(SIDE_MOVED + 2, 1)

        val sim = BattleSim(ds)
        sim.afterSetup(legion)

        assertEquals(1, ds.u16(BATTLE_INEXP))
        assertEquals(0, ds.u16(BATTLE_INEXP + 2))
        assertEquals(0xFF, ds.u8(legAddr + 0x0F))
        assertEquals(0, ds.u8(IDLE_TICKS + 0))
        assertEquals(0, ds.u8(IDLE_TICKS + 1))
        assertEquals(0, ds.u16(SIDE_MOVED + 0))
        assertEquals(0, ds.u16(SIDE_MOVED + 2))

        // Second battle: legion +0x0F is now 0xFF -> C28E == 0; with C2A2 == 0, C290 is untouched
        ds.w8(BATTLE_ENEMY + 8, 0)
        ds.w16(BATTLE_INEXP + 2, 0x42)
        sim.afterSetup(legion)
        assertEquals(0, ds.u16(BATTLE_INEXP))
        assertEquals(0x42, ds.u16(BATTLE_INEXP + 2))
        assertEquals(0xFF, ds.u8(legAddr + 0x0F))
    }

    @Test
    fun footprintFrontPlaceAndRemoveHelpers() {
        val ds = baseDs()
        val sim = BattleSim(ds)
        sim.initGrid()
        ds.w16(BATTLE_UNITS, HEAP_UNITS)
        ds.w16(BATTLE_PENDING, HEAP_PENDING)
        ds.w16(BATTLE_COUNT, 4)

        // Unit 1: Roman general (GEN: W=1, D=2) at (20, 20), facing 3 -> ex=1, ey=2
        val p1 = ds.unitAddr(1)
        ds.w8(p1 + U_TYPE, GEN)
        ds.w8(p1 + U_SIDE, 0)
        ds.w8(p1 + U_X, 20)
        ds.w8(p1 + U_Y, 20)
        ds.w8(p1 + U_FACING, 3)
        assertEquals(1 to 2, sim.extents(p1))
        // Facing 0 & 2 swap (W, D) -> (D, W) for GEN (2,1) and ELE (3,2)
        ds.w8(p1 + U_FACING, 0)
        assertEquals(2 to 1, sim.extents(p1))
        ds.w8(p1 + U_FACING, 2)
        assertEquals(2 to 1, sim.extents(p1))
        ds.w8(p1 + U_TYPE, ELE)
        assertEquals(3 to 2, sim.extents(p1))
        ds.w8(p1 + U_FACING, 0)
        assertEquals(3 to 2, sim.extents(p1))
        ds.w8(p1 + U_TYPE, GEN)
        ds.w8(p1 + U_FACING, 3)
        sim.place(1)
        assertEquals(1, ds.gridCell(20, 20))
        assertEquals(1, ds.gridCell(20, 21))
        assertEquals(0, sim.blocked(p1, 1))
        assertEquals(0xFF, sim.blocked(p1, 2))
        assertEquals(0, sim.blockedEnemy(p1))

        // Friendly non-self unit at (21, 20) -> blockedEnemy ignores it, blocked reports 0xFF
        val p4 = ds.unitAddr(3)
        ds.w8(p4 + U_TYPE, GEN)
        ds.w8(p4 + U_SIDE, 0)
        ds.w8(p4 + U_X, 21)
        ds.w8(p4 + U_Y, 20)
        ds.w8(p4 + U_FACING, 3)
        sim.place(3)
        ds.w8(p1 + U_X, 21)
        assertEquals(0, sim.blockedEnemy(p1))
        assertEquals(0xFF, sim.blocked(p1, 1))
        ds.w8(p1 + U_X, 20)
        sim.remove(3)

        // Unit 2: Enemy INF (W=2, D=2) directly in front (y=18..19, x=20..21)
        val p2 = ds.unitAddr(2)
        ds.w8(p2 + U_TYPE, INF)
        ds.w8(p2 + U_SIDE, 1)
        ds.w8(p2 + U_X, 20)
        ds.w8(p2 + U_Y, 18)
        ds.w8(p2 + U_FACING, 1)
        sim.place(2)

        // Front of unit 1 (W=1, facing 3 -> cell (20, 19) = 2); staleFrontCell seam fills cells[1]
        assertEquals(listOf(2, 0), sim.front(3, 1).toList())
        sim.staleFrontCell = 7
        assertEquals(listOf(2, 7), sim.front(3, 1).toList())

        // Front of 2-wide unit 2 in all 4 directions (staleFrontCell = 7 must NOT leak into W=2 units)
        // Unit 2 is at (20..21, 18..19); plant distinct sentinels on all 4 sides
        ds.w8(ds.gridCellAddr(22, 18), 11)
        ds.w8(ds.gridCellAddr(22, 19), 12)
        ds.w8(ds.gridCellAddr(19, 18), 13)
        ds.w8(ds.gridCellAddr(19, 19), 14)
        ds.w8(ds.gridCellAddr(20, 17), 15)
        ds.w8(ds.gridCellAddr(21, 17), 16)
        assertEquals(listOf(11, 12), sim.front(0, 2).toList())
        assertEquals(listOf(1, 0), sim.front(1, 2).toList())
        assertEquals(listOf(13, 14), sim.front(2, 2).toList())
        assertEquals(listOf(15, 16), sim.front(3, 2).toList())
        sim.staleFrontCell = 0
        ds.w8(ds.gridCellAddr(22, 18), 0)
        ds.w8(ds.gridCellAddr(22, 19), 0)
        ds.w8(ds.gridCellAddr(19, 18), 0)
        ds.w8(ds.gridCellAddr(19, 19), 0)
        ds.w8(ds.gridCellAddr(20, 17), 0)
        ds.w8(ds.gridCellAddr(21, 17), 0)

        // Moving unit 1 onto enemy cell -> blockedEnemy == 0xFF
        ds.w8(p1 + U_Y, 19)
        assertEquals(0xFF, sim.blockedEnemy(p1))

        // blocked returns WALL (0xFE) when overlapping a wall cell
        val p3 = ds.unitAddr(3)
        ds.w8(p3 + U_TYPE, INF)
        ds.w8(p3 + U_SIDE, 0)
        ds.w8(p3 + U_X, 18)
        ds.w8(p3 + U_Y, 0) // (18, 0) is a wall!
        ds.w8(p3 + U_FACING, 3)
        assertEquals(WALL, sim.blocked(p3, 3))
        // Place onto a wall cell sets STATE_GONE and removes unit from grid
        sim.place(3)
        assertEquals(STATE_GONE, ds.unitState(3))
        assertEquals(WALL, ds.gridCell(18, 0))
        assertEquals(0, ds.gridCell(18, 1))

        // Remove unit 2 clears its cells
        sim.remove(2)
        assertEquals(0, ds.gridCell(20, 18))
        assertEquals(0, ds.gridCell(21, 19))
    }

    @Test
    fun pickEnemyTacticWeightedAndFallback() {
        val ds = baseDs()
        val nation = 3
        val style = 2
        ds.w16(BATTLE_ENEMY, nation)
        ds.w8(GameState.PROVINCES + 32 * nation + 0x1A, style)
        ds.w8(ENEMY_FORMATION, 1)

        // Weighted table at DS:9200 for style=2, enemyForm=1
        val tab = 0x9200
        ds.w16(ENEMY_TACTIC_ODDS + 2 * (5 * style + 1), tab)
        val playerForm = 2
        ds.w8(tab + 5 * playerForm + 0, 0)
        ds.w8(tab + 5 * playerForm + 1, 0)
        ds.w8(tab + 5 * playerForm + 2, 100)
        // Aggressive flag for (enemyForm=1, enemyTac=2) at TACTIC_RECORDS + (5*1+2)*10 + 8
        ds.w8(TACTIC_RECORDS + (5 * 1 + 2) * 10 + 8, 1)

        val rng = Rng(ds).apply { seed(0x1111, 0x2222) }
        val sim = BattleSim(ds)
        assertEquals(2, sim.pickEnemyTactic(playerForm, rng))
        assertEquals(2, ds.u8(ENEMY_TACTIC))
        assertEquals(1, ds.u8(ENEMY_AGGRESSIVE))

        // Fallback when table pointer is 0 -> rng.next(4)
        ds.w16(ENEMY_TACTIC_ODDS + 2 * (5 * style + 1), 0)
        val rngExpected = Rng(DsImage()).apply { seed(0x1111, 0x2222) }
        val expectedTac = rngExpected.next(4)
        ds.w8(TACTIC_RECORDS + (5 * 1 + expectedTac) * 10 + 8, 0)
        rng.seed(0x1111, 0x2222)
        assertEquals(expectedTac, sim.pickEnemyTactic(playerForm, rng))
        assertEquals(expectedTac, ds.u8(ENEMY_TACTIC))
        assertEquals(0, ds.u8(ENEMY_AGGRESSIVE))
    }
}
