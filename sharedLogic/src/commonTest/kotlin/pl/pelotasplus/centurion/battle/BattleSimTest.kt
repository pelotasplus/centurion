package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.BATTLES_WON
import pl.pelotasplus.centurion.strategic.BATTLE_COMMANDER
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY
import pl.pelotasplus.centurion.strategic.LEVELS
import pl.pelotasplus.centurion.strategic.NEIGHBOURS
import pl.pelotasplus.centurion.strategic.NONE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BattleSimTest {
    private fun baseDs(unitCount: Int = 6): DsImage = DsImage().apply {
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
        // HIT_DIV (0x6B14): CAV=15, ELE=2, INF=50
        w8(HIT_DIV + CAV, 15)
        w8(HIT_DIV + ELE, 2)
        w8(HIT_DIV + INF, 50)
        // Default DAMAGE_DIV (0x6AF0, 36 entries) = 8 -> maxroll = 8
        for (k in 0 until 36) w8(DAMAGE_DIV + k, 8)
        // Default ANIM_FRAMES (0x6BD0) = 4, ANIM_SEQ_PTR (0x6DA6) pointing to 0xFF sentinel
        val seqSentinel = 0x8F00
        w8(seqSentinel, 0xFF)
        for (a in 0 until 80) {
            w8(ANIM_FRAMES + a, 4)
            w16(ANIM_SEQ_PTR + 2 * a, seqSentinel)
            w16(ANIM_BASE_PIC + 2 * a, a * 2)
        }
        // Default CMD_ANIM (0x6C24, 5*4*4 = 80 bytes): distinct animation id per (cmd, type, facing)
        for (k in 0 until 80) w8(CMD_ANIM + k, k)
        // NEXT_CMD_AFTER (0x724C): IDLE(0)->0, WALK(1)->0, TURN(2)->0, ATTACK(3)->0, DIE(4)->4
        w8(NEXT_CMD_AFTER + IDLE, IDLE)
        w8(NEXT_CMD_AFTER + WALK, IDLE)
        w8(NEXT_CMD_AFTER + TURN, IDLE)
        w8(NEXT_CMD_AFTER + ATTACK, IDLE)
        w8(NEXT_CMD_AFTER + DIE, DIE)

        w16(BATTLE_GRID, HEAP_GRID)
        w16(BATTLE_UNITS, HEAP_UNITS)
        w16(BATTLE_PENDING, HEAP_PENDING)
        w16(BATTLE_COUNT, unitCount)
        w8(BATTLE_COMMANDER, 0)
        // Commander 0: alive (state = 0), charisma = 10
        w8(GameState.COMMANDERS + 2, 10)
        w8(GameState.COMMANDERS + 4, 0)
    }

    private fun setupUnit(
        ds: DsImage,
        id: Int,
        men: Int,
        x: Int,
        y: Int,
        type: Int,
        side: Int,
        facing: Int,
        morale: Int = 60,
        state: Int = STATE_ORDERS,
        turning: Int = 0,
        order1: Int = 0x80,
        order2: Int = 0x80,
        order3: Int = 0x80,
        cmd: Int = IDLE,
        next: Int = IDLE,
        anim: Int = 0,
        frame: Int = 0,
    ) {
        val p = ds.unitAddr(id)
        ds.w16(p + U_MEN, men)
        ds.w8(p + U_X, x)
        ds.w8(p + U_Y, y)
        ds.w16(p + U_TURNING, turning)
        ds.w8(p + U_ORDER1, order1)
        ds.w8(p + U_ORDER2, order2)
        ds.w8(p + U_ORDER3, order3)
        ds.w8(p + U_ANIM, anim)
        ds.w8(p + U_TYPE, type)
        ds.w8(p + U_SIDE, side)
        ds.w8(p + U_MORALE, morale)
        ds.w8(p + U_STATE, state)
        ds.w8(p + U_FACING, facing)
        ds.w8(p + U_FRAME, frame)
        ds.w8(p + U_CMD, cmd)
        ds.w8(p + U_NEXT, next)
        ds.w16(ds.pendingAddr(id), men)
    }

    @Test
    fun Q_LAND_01_elephantBugSkipsPanicTest() {
        val ds = baseDs(unitCount = 4)
        // Inexperienced Roman legion (C28E = 1), enemy side flag C290 = 0
        ds.w16(BATTLE_INEXP, 1)
        ds.w16(BATTLE_INEXP + 2, 0)
        // Commander fallen so eff(2) == morale == 10
        ds.w8(GameState.COMMANDERS + 4, 2)
        ds.w8(LEVELS, 1) // neutral difficulty

        val sim = BattleSim(ds)
        // Side-1 elephant at (10, 10) facing 1 (+y): footprint x=10..11, y=10..12; front cells (10,13) & (11,13)
        setupUnit(ds, id = 1, men = 20, x = 10, y = 10, type = ELE, side = 1, facing = 1, state = STATE_ORDERS)
        // Side-0 infantry at (11, 13) facing 3 (-y): occupies only (11,13) of elephant's two front cells
        setupUnit(ds, id = 2, men = 100, x = 11, y = 13, type = INF, side = 0, facing = 3, morale = 10, state = STATE_ORDERS)
        sim.place(1)
        sim.place(2)

        val rng = Rng(ds).apply { seed(0x1234, 0x5678) }
        // Reference RNG for expected 11 damage rolls (20 / 2 + 1 = 11), 0 shock draws
        val refDs = DsImage()
        val refRng = Rng(refDs).apply { seed(0x1234, 0x5678) }
        var expectedDmg = 0
        repeat(11) { expectedDmg += refRng.next(9) } // DAMAGE_DIV=8 -> maxroll=8 -> next(9)
        if (expectedDmg < 1) expectedDmg = 1

        sim.melee(1, rng)

        // Q-LAND-01: C290 == 0 skips shock test -> 0 shock draws, defender does not panic
        assertEquals(refRng.state(), rng.state(), "must perform 0 shock RNG draws and exactly 11 damage draws")
        assertEquals(STATE_ORDERS, ds.unitState(2))
        assertEquals(ATTACK, ds.unitNext(1))
        assertEquals(100 - expectedDmg, ds.u16(ds.pendingAddr(2)))
    }

    @Test
    fun Q_LAND_01_pokedC290RunsPanicTest() {
        val ds = baseDs(unitCount = 4)
        ds.w16(BATTLE_INEXP, 1)
        ds.w16(BATTLE_INEXP + 2, 1) // poke C290 = 1 so elephant shock branch executes
        ds.w8(GameState.COMMANDERS + 4, 2) // fallen commander -> eff(2) == morale == 10 -> max(10-25, 0) = 0
        ds.w8(LEVELS, 1)

        val sim = BattleSim(ds)
        setupUnit(ds, id = 1, men = 20, x = 10, y = 10, type = ELE, side = 1, facing = 1, state = STATE_ORDERS)
        setupUnit(ds, id = 2, men = 100, x = 11, y = 13, type = INF, side = 0, facing = 3, morale = 10, state = STATE_ORDERS)
        sim.place(1)
        sim.place(2)

        val rng = Rng(ds).apply { seed(0x1234, 0x5678) }
        val refDs = DsImage()
        val refRng = Rng(refDs).apply { seed(0x1234, 0x5678) }
        val shockRoll = refRng.next(100)
        assertTrue(shockRoll > 0, "seed must produce shockRoll > 0")
        repeat(11) { refRng.next(9) }

        sim.melee(1, rng)

        assertEquals(refRng.state(), rng.state(), "must consume 1 shock draw + 11 damage draws")
        assertEquals(STATE_PANICKED, ds.unitState(2))
        // Flee for side 0: dir 1, steps = 0x2C - 13 = 31 -> (1 << 6) | 31
        assertEquals((1 shl 6) or (0x2C - 13), ds.unitOrder(2, 0))
        assertEquals(0xFFFF, ds.unitTurning(2))

        // High morale (125 -> max(125-25, 0) = 100): rand(100) is always <= 100 -> never panics, still draws once
        ds.setUnitState(2, STATE_ORDERS)
        ds.setUnitMorale(2, 125)
        ds.setUnitOrder(2, 0, 0x80)
        ds.setUnitTurning(2, 0)
        rng.seed(0x1234, 0x5678)
        sim.melee(1, rng)
        assertEquals(refRng.state(), rng.state())
        assertEquals(STATE_ORDERS, ds.unitState(2))
    }

    @Test
    fun Q_LAND_02_oneWideSeekStaleFrontCell() {
        val ds = baseDs(unitCount = 5)
        val sim = BattleSim(ds)
        // Unit 1: Roman general (W=1, D=2) at (10, 10)
        setupUnit(ds, id = 1, men = 5, x = 10, y = 10, type = GEN, side = 0, facing = 3)
        // Unit 2: Enemy infantry at (16, 12) -> dx = -6, dy = -2; dy > dx swaps ox/oy -> ox = 0x41 (dir 1, 1 step), oy = 0x03 (dir 0, 3 steps)
        setupUnit(ds, id = 2, men = 100, x = 16, y = 12, type = INF, side = 1, facing = 1)
        // Unit 3: Friendly infantry off to the side at (30, 30)
        setupUnit(ds, id = 3, men = 100, x = 30, y = 30, type = INF, side = 0, facing = 3)
        sim.place(1)
        sim.place(2)
        sim.place(3)

        // Default staleFrontCell = 0 -> front(dir 1, 1) has cells[0]=0, cells[1]=0 -> keeps ox = 0x41
        sim.staleFrontCell = 0
        sim.seek(1)
        assertEquals(0x41, ds.unitOrder(1, 0))
        assertEquals(0xFFFF, ds.unitTurning(1))

        // With seam staleFrontCell = 3 (friendly unit id) -> switches to oy = 0x03
        sim.staleFrontCell = 3
        sim.seek(1)
        assertEquals(0x03, ds.unitOrder(1, 0))
        assertEquals(0xFFFF, ds.unitTurning(1))
    }

    @Test
    fun Q_LAND_02_oneWideStepBlockedFrontCell() {
        val ds = baseDs(unitCount = 5)
        val sim = BattleSim(ds)
        // Unit 1: Released Roman general (W=1, D=2) at (10, 15) facing 3 (-y), order 0xC4 (dir 3, 4 steps)
        setupUnit(ds, id = 1, men = 5, x = 10, y = 15, type = GEN, side = 0, facing = 3, state = STATE_RELEASED, order1 = 0xC4)
        // Unit 2: Friendly infantry directly ahead at (10, 13) (occupying y=13..14 -> blocks (10, 14)!)
        setupUnit(ds, id = 2, men = 100, x = 10, y = 13, type = INF, side = 0, facing = 3, state = STATE_ORDERS)
        // Unit 3: Enemy infantry at (16, 15) -> dx = -6, dy = 0; dy > dx -> ox = 0x40 (0 steps) -> seek picks oy = 0x03
        setupUnit(ds, id = 3, men = 100, x = 16, y = 15, type = INF, side = 1, facing = 1, state = STATE_ORDERS)
        sim.place(1)
        sim.place(2)
        sim.place(3)

        // Default staleFrontCell = 0 -> front(3, 1) = [2, 0] -> no enemy -> re-seeks to 0x03
        sim.staleFrontCell = 0
        val movedDefault = sim.step(1)
        assertEquals(0, movedDefault)
        assertEquals(10, ds.unitX(1))
        assertEquals(15, ds.unitY(1))
        assertEquals(0x03, ds.unitOrder(1, 0))
        assertEquals(IDLE, ds.unitNext(1))

        // Reset unit 1 order & turning; now staleFrontCell = 3 (enemy unit id) -> front(3, 1) = [2, 3] -> sees enemy, holds 0xC4!
        ds.setUnitOrder(1, 0, 0xC4)
        ds.setUnitTurning(1, 0)
        sim.staleFrontCell = 3
        val movedStale = sim.step(1)
        assertEquals(0, movedStale)
        assertEquals(10, ds.unitX(1))
        assertEquals(15, ds.unitY(1))
        assertEquals(0xC4, ds.unitOrder(1, 0))
        assertEquals(IDLE, ds.unitNext(1))
    }

    @Test
    fun Q_LAND_05_generalMenWrap() {
        val ds = baseDs(unitCount = 5)
        val sim = BattleSim(ds)
        // Unit 1: Enemy infantry (W=2, D=2) at (8, 12) facing 0 (+x) -> front cells are (10, 12) and (10, 13)
        setupUnit(ds, id = 1, men = 100, x = 8, y = 12, type = INF, side = 1, facing = 0)
        // Unit 2: Roman general (W=1, D=2) at (10, 12) facing 3 -> occupies BOTH (10, 12) and (10, 13), men = 1!
        setupUnit(ds, id = 2, men = 1, x = 10, y = 12, type = GEN, side = 0, facing = 3, morale = 80)
        // Unit 3: Roman infantry observer to verify generalDies runs once (morale 80 -> 65, not 50)
        setupUnit(ds, id = 3, men = 100, x = 20, y = 20, type = INF, side = 0, facing = 3, morale = 80)
        sim.place(1)
        sim.place(2)
        sim.place(3)

        val rng = Rng(ds).apply { seed(0x1111, 0x2222) }
        sim.melee(1, rng)

        // Hit 1: 1 -> 0 (DIE, generalDies, commander state = 2); Hit 2: 0 -> 0xFFFF (dec u16 wrap)
        assertEquals(0xFFFF, ds.unitMen(2))
        assertEquals(DIE, ds.unitNext(2))
        assertEquals(2, ds.u8(GameState.COMMANDERS + 4))
        assertEquals(65, ds.unitMorale(3), "generalDies should run once on 1->0, not on 0->0xFFFF")
    }

    @Test
    fun damageDifficultyAndMinFloor() {
        val ds = baseDs(unitCount = 4)
        val sim = BattleSim(ds)
        // Attacker INF (type=2, facing=3, HIT_DIV=50, men=50 -> rolls = 50/50 + 1 = 2)
        // Defender INF (type=2, facing=1 -> k = (3 - 1) & 3 = 2)
        val divIdx = (INF * 3 + INF) * 4 + 2
        ds.w8(DAMAGE_DIV + divIdx, 5)
        setupUnit(ds, id = 1, men = 50, x = 10, y = 10, type = INF, side = 0, facing = 3)
        setupUnit(ds, id = 2, men = 100, x = 10, y = 12, type = INF, side = 1, facing = 1)
        val p1 = ds.unitAddr(1)
        val p2 = ds.unitAddr(2)

        fun expectedTwoRolls(seedA: Int, seedB: Int, maxroll: Int, minOne: Boolean = true): Int {
            val r = Rng(DsImage()).apply { seed(seedA, seedB) }
            val sum = (r.next(maxroll + 1) + r.next(maxroll + 1)) and 0xFFFF
            return if (minOne && sum < 1) 1 else sum
        }

        val rng = Rng(ds)
        // Difficulty 0: Roman defender (side=0) -> div = (5*3)/2 = 7 -> maxroll = 64/7 = 9; Enemy defender (side=1) -> div = 5 -> maxroll = 12
        ds.w8(LEVELS, 0)
        ds.setUnitSide(2, 0)
        rng.seed(0x1234, 0x5678)
        assertEquals(expectedTwoRolls(0x1234, 0x5678, 9), sim.damage(p1, p2, rng))
        ds.setUnitSide(2, 1)
        rng.seed(0x1234, 0x5678)
        assertEquals(expectedTwoRolls(0x1234, 0x5678, 12), sim.damage(p1, p2, rng))

        // Difficulty 1: unchanged (div = 5 -> maxroll = 12) for both sides
        ds.w8(LEVELS, 1)
        ds.setUnitSide(2, 0)
        rng.seed(0x1234, 0x5678)
        assertEquals(expectedTwoRolls(0x1234, 0x5678, 12), sim.damage(p1, p2, rng))
        ds.setUnitSide(2, 1)
        rng.seed(0x1234, 0x5678)
        assertEquals(expectedTwoRolls(0x1234, 0x5678, 12), sim.damage(p1, p2, rng))

        // Difficulty 2: Enemy defender (side=1) -> div = (5*5)/4 = 6 -> maxroll = 64/6 = 10; Roman defender unchanged (12)
        ds.w8(LEVELS, 2)
        ds.setUnitSide(2, 0)
        rng.seed(0x1234, 0x5678)
        assertEquals(expectedTwoRolls(0x1234, 0x5678, 12), sim.damage(p1, p2, rng))
        ds.setUnitSide(2, 1)
        rng.seed(0x1234, 0x5678)
        assertEquals(expectedTwoRolls(0x1234, 0x5678, 10), sim.damage(p1, p2, rng))

        // Difficulty 3: Enemy defender (side=1) -> div = (5*3)/2 = 7 -> maxroll = 9; Roman defender unchanged (12)
        ds.w8(LEVELS, 3)
        ds.setUnitSide(2, 0)
        rng.seed(0x1234, 0x5678)
        assertEquals(expectedTwoRolls(0x1234, 0x5678, 12), sim.damage(p1, p2, rng))
        ds.setUnitSide(2, 1)
        rng.seed(0x1234, 0x5678)
        assertEquals(expectedTwoRolls(0x1234, 0x5678, 9), sim.damage(p1, p2, rng))

        // 8-bit truncation of (div * 3) / 2 and (div * 5) / 4:
        // div = 200 -> (200 * 3) / 2 = 300 -> & 0xFF = 44 -> maxroll = 64 / 44 = 1 (not 0)
        ds.w8(DAMAGE_DIV + divIdx, 200)
        ds.w8(LEVELS, 0)
        ds.setUnitSide(2, 0)
        rng.seed(0xAAAA, 0x5555)
        assertEquals(expectedTwoRolls(0xAAAA, 0x5555, 1), sim.damage(p1, p2, rng))
        // div = 220 -> (220 * 5) / 4 = 275 -> & 0xFF = 19 -> maxroll = 64 / 19 = 3 (not 0)
        ds.w8(DAMAGE_DIV + divIdx, 220)
        ds.w8(LEVELS, 2)
        ds.setUnitSide(2, 1)
        rng.seed(0xAAAA, 0x5555)
        assertEquals(expectedTwoRolls(0xAAAA, 0x5555, 3), sim.damage(p1, p2, rng))

        // Min floor: maxroll = 0 (div = 65 -> 64/65 = 0) -> INF/CAV floor to 1, ELE allows 0
        ds.w8(LEVELS, 1)
        ds.w8(DAMAGE_DIV + (INF * 3 + INF) * 4 + 2, 65)
        ds.w8(DAMAGE_DIV + (INF * 3 + CAV) * 4 + 2, 65)
        ds.w8(DAMAGE_DIV + (INF * 3 + ELE) * 4 + 2, 65)
        ds.setUnitType(2, INF)
        assertEquals(1, sim.damage(p1, p2, rng))
        ds.setUnitType(2, CAV)
        assertEquals(1, sim.damage(p1, p2, rng))
        ds.setUnitType(2, ELE)
        assertEquals(0, sim.damage(p1, p2, rng))
    }

    @Test
    fun casualtiesSignedShiftAndElephantOnlyTest() {
        val ds = baseDs(unitCount = 5)
        ds.w8(GameState.COMMANDERS + 4, 2) // fallen commander so eff == morale
        val sim = BattleSim(ds, tick = 37)

        // Unit 1: men = 32, lost = 2 -> (2 << 4) = 32; 32 > 32 is FALSE -> no morale loss
        setupUnit(ds, id = 1, men = 32, x = 10, y = 10, type = INF, side = 0, facing = 3, morale = 40)
        ds.w16(ds.pendingAddr(1), 30)

        // Unit 2: men = 32, lost = 3 -> (3 << 4) = 48; 48 > 32 is TRUE -> morale -= 3/2 (=1) -> 39 (< 50 -> panic roll)
        setupUnit(ds, id = 2, men = 32, x = 14, y = 10, type = INF, side = 0, facing = 3, morale = 40)
        ds.w16(ds.pendingAddr(2), 29)

        // Unit 3: elephant men = 20, lost = 1 -> (1 << 4) = 16 <= 20 -> triggers elephant-only rand(100) > 75 test!
        setupUnit(ds, id = 3, men = 20, x = 18, y = 10, type = ELE, side = 1, facing = 1, morale = 80)
        ds.w16(ds.pendingAddr(3), 19)

        // Unit 4: wiped to 0 -> setNext(DIE)
        setupUnit(ds, id = 4, men = 10, x = 22, y = 10, type = INF, side = 1, facing = 1, morale = 80)
        ds.w16(ds.pendingAddr(4), 0)

        // Pick a seed where draw 1 (unit 2 panic check against 2*39=78) is > 78 AND draw 2 (unit 3 elephant check against 75) is > 75
        var seedA = 0
        var seedB = 0
        for (s in 1..5000) {
            val probe = Rng(DsImage()).apply { seed(s, s * 3) }
            val r1 = probe.next(100)
            val r2 = probe.next(100)
            if (r1 > 78 && r2 > 75) {
                seedA = s
                seedB = s * 3
                break
            }
        }
        assertTrue(seedA != 0)
        val rng = Rng(ds).apply { seed(seedA, seedB) }

        sim.casualties(rng)

        assertEquals(30, ds.unitMen(1))
        assertEquals(40, ds.unitMorale(1), "32 > 32 false -> morale unchanged")
        assertEquals(STATE_ORDERS, ds.unitState(1))

        assertEquals(29, ds.unitMen(2))
        assertEquals(39, ds.unitMorale(2), "48 > 32 true -> morale drops by 3/2 = 1")
        assertEquals(STATE_PANICKED, ds.unitState(2))

        assertEquals(19, ds.unitMen(3))
        assertEquals(STATE_PANICKED, ds.unitState(3), "elephant-only test > 75 panics elephant")
        assertEquals(listOf(Triple(37, 3, true)), sim.elephantOnlyTests)

        assertEquals(0, ds.unitMen(4))
        assertEquals(DIE, ds.unitNext(4))

        // Verify signed 16-bit shift overflow: lost = 2048 -> (2048 << 4) = 0x8000 = -32768 (s16) <= men -> no morale loss!
        val ds2 = baseDs(unitCount = 2)
        val sim2 = BattleSim(ds2)
        setupUnit(ds2, id = 1, men = 3000, x = 10, y = 10, type = INF, side = 0, facing = 3, morale = 60)
        ds2.w16(ds2.pendingAddr(1), 3000 - 2048)
        sim2.casualties(Rng(ds2))
        assertEquals(60, ds2.unitMorale(1), "(2048 << 4) wraps to -32768 signed 16-bit, <= 3000")
        assertEquals(952, ds2.unitMen(1))
    }

    @Test
    fun aiReleaseUnsignedUnderflowNeverReleases() {
        val ds = baseDs(unitCount = 3)
        // Discipline = 10, threshold row 0 col 2 (morale 50 / 25 = 2) = 20 -> (10 - 20) & 0xFFFF = 0xFFF6
        ds.w8(BATTLE_ENEMY + 9, 10)
        ds.w8(RELEASE_THRESH + 2, 20)
        setupUnit(ds, id = 1, men = 100, x = 10, y = 10, type = INF, side = 1, facing = 1, morale = 50, state = STATE_ORDERS)
        setupUnit(ds, id = 2, men = 100, x = 15, y = 15, type = INF, side = 0, facing = 3, morale = 50, state = STATE_ORDERS)

        val sim = BattleSim(ds)
        val rng = Rng(ds).apply { seed(0x0001, 0x0002) }
        // Tick <= 15 returns early without touching RNG
        val before = rng.state()
        sim.aiRelease(tick = 15, i = 1, rng = rng)
        assertEquals(before, rng.state())
        assertEquals(STATE_ORDERS, ds.unitState(1))

        // Tick 16: underflow 0xFFF6 is never < rand(100) (0..99)
        repeat(50) {
            sim.aiRelease(tick = 16, i = 1, rng = rng)
            assertEquals(STATE_ORDERS, ds.unitState(1))
        }

        // Now threshold = 5 -> (10 - 5) = 5; pick a seed with rand(100) > 5 -> releases!
        ds.w8(RELEASE_THRESH + 2, 5)
        var released = false
        for (attempt in 0 until 20) {
            sim.aiRelease(tick = 16, i = 1, rng = rng)
            if (ds.unitState(1) == STATE_RELEASED) {
                released = true
                break
            }
        }
        assertTrue(released, "positive diff < rand(100) must release enemy unit")
    }

    @Test
    fun stepWallAndOffFieldLeaveMenAsSurvivors() {
        val ds = baseDs(unitCount = 4)
        val sim = BattleSim(ds)
        // Unit 1 steps onto wall 0xFE at (12, 10)
        setupUnit(ds, id = 1, men = 250, x = 10, y = 10, type = INF, side = 0, facing = 0, order1 = (0 shl 6) or 3)
        sim.place(1)
        ds.setGridCell(12, 10, WALL)
        val movedWall = sim.step(1)
        assertEquals(0xFFFF, movedWall)
        assertEquals(STATE_GONE, ds.unitState(1))
        assertEquals(250, ds.unitMen(1), "men preserved as survivors")
        assertEquals(0, ds.gridCell(11, 10), "removed from grid")
        assertEquals(WALL, ds.gridCell(12, 10), "wall preserved")

        // Unit 2 steps to y = 1 (north edge off-field)
        setupUnit(ds, id = 2, men = 180, x = 20, y = 2, type = INF, side = 1, facing = 3, order1 = (3 shl 6) or 2)
        sim.place(2)
        sim.step(2)
        assertEquals(STATE_GONE, ds.unitState(2))
        assertEquals(180, ds.unitMen(2))
        assertEquals(0, ds.gridCell(20, 1))

        // Unit 3 steps to y = 0x2C (44, south edge off-field)
        setupUnit(ds, id = 3, men = 95, x = 20, y = 43, type = INF, side = 0, facing = 1, order1 = (1 shl 6) or 2)
        sim.place(3)
        sim.step(3)
        assertEquals(STATE_GONE, ds.unitState(3))
        assertEquals(95, ds.unitMen(3))
        assertEquals(0, ds.gridCell(20, 44))
    }

    @Test
    fun endCounterRuns31PassesWithoutReset() {
        val ds = baseDs(unitCount = 4)
        // Roman standing infantry, enemy general (ignored by isOver) + enemy panicked infantry
        setupUnit(ds, id = 1, men = 100, x = 10, y = 10, type = INF, side = 0, facing = 3, state = STATE_ORDERS)
        setupUnit(ds, id = 2, men = 5, x = 20, y = 20, type = GEN, side = 1, facing = 1, state = STATE_ORDERS)
        setupUnit(ds, id = 3, men = 100, x = 25, y = 25, type = INF, side = 1, facing = 1, state = STATE_PANICKED)

        val sim = BattleSim(ds)
        for (pass in 1..30) {
            assertFalse(sim.isOver(), "pass $pass should not end yet")
            assertEquals(pass, ds.u8(END_COUNTER))
        }
        assertTrue(sim.isOver(), "31st pass must return true")
        assertEquals(31, ds.u8(END_COUNTER))

        // Verify counter does NOT reset if both sides later have standing units
        ds.setUnitState(3, STATE_ORDERS)
        assertFalse(sim.isOver())
        assertEquals(31, ds.u8(END_COUNTER), "counter must not reset when both sides stand")
    }

    @Test
    fun commandTransitionsMatchOv2() {
        val ds = baseDs(unitCount = 6)
        val sim = BattleSim(ds)
        // Unit 1: Roman INF (state 1, order1 = 0xC5)
        setupUnit(ds, id = 1, men = 200, x = 15, y = 20, type = INF, side = 0, facing = 3, state = STATE_ORDERS, order1 = 0xC5)
        // Unit 2: Roman CAV (state 2, order1 = 0x43)
        setupUnit(ds, id = 2, men = 100, x = 20, y = 20, type = CAV, side = 0, facing = 3, state = STATE_RELEASED, order1 = 0x43)
        // Unit 3: Roman GEN (state 1, order1 = 0xC4)
        setupUnit(ds, id = 3, men = 5, x = 18, y = 25, type = GEN, side = 0, facing = 3, state = STATE_ORDERS, order1 = 0xC4)
        // Unit 4: Enemy INF at (15, 10)
        setupUnit(ds, id = 4, men = 200, x = 15, y = 10, type = INF, side = 1, facing = 1, state = STATE_ORDERS)
        // Unit 5: Roman INF gone (state 4)
        setupUnit(ds, id = 5, men = 50, x = 25, y = 25, type = INF, side = 0, facing = 3, state = STATE_GONE, order1 = 0x80)
        for (u in 1..4) sim.place(u)

        // orderForTarget (CBEE): all 4 cardinal directions + 0 steps
        assertEquals(0, sim.orderForTarget(1, 15, 20), "same cell -> 0")
        assertEquals((0 shl 6) or 4, sim.orderForTarget(1, 19, 20), "east (+x)")
        assertEquals((2 shl 6) or 4, sim.orderForTarget(1, 11, 20), "west (-x)")
        assertEquals((1 shl 6) or 5, sim.orderForTarget(1, 15, 25), "south (+y)")
        assertEquals((3 shl 6) or 5, sim.orderForTarget(1, 15, 15), "north (-y)")
        // Tie |dx| == |dy| picks x axis (dir 2 if dx >= 0 else 0)
        assertEquals((2 shl 6) or 3, sim.orderForTarget(1, 12, 17))
        assertEquals((0 shl 6) or 3, sim.orderForTarget(1, 18, 23))

        // orderByte (D491..D4BE)
        assertEquals(0xC1, sim.orderByte(1))
        assertEquals(0x80, sim.orderByte(5))

        // MoveTarget & ClearOrders & CommitOrder
        sim.applyCommand(BattleCommand.MoveTarget(1, 19, 20))
        assertEquals(0x04, ds.unitOrder(1, 0))
        assertEquals(0x80, ds.unitOrder(1, 1))
        assertEquals(0x80, ds.unitOrder(1, 2))

        sim.applyCommand(BattleCommand.CommitOrder(1, moved = false))
        assertEquals(0, ds.unitTurning(1))

        sim.applyCommand(BattleCommand.CommitOrder(1, moved = true))
        assertEquals(0xFFFF, ds.unitTurning(1))
        assertEquals(STATE_ORDERS, ds.unitState(1))

        sim.applyCommand(BattleCommand.ClearOrders(1))
        assertEquals(0x80, ds.unitOrder(1, 0))
        assertEquals(0x80, ds.unitOrder(1, 1))
        assertEquals(0x80, ds.unitOrder(1, 2))

        // ReleaseCohort: general is a no-op
        sim.applyCommand(BattleCommand.ReleaseCohort(3, 0xC1))
        assertEquals(STATE_ORDERS, ds.unitState(3))
        assertEquals(0xC4, ds.unitOrder(3, 0))

        // ReleaseCohort on state 1 with NO steps (0x80) -> seeks, does NOT shift orderByte into order1
        sim.applyCommand(BattleCommand.ReleaseCohort(1, 0x01))
        assertEquals(STATE_RELEASED, ds.unitState(1))
        assertEquals(0xC5, ds.unitOrder(1, 0)) // (15,20) to (15,10): dx=0, dy=10 -> dy>dx -> ox=0xC5
        assertEquals(0x80, ds.unitOrder(1, 1))

        // ReleaseCohort on state 2 WITH steps (0x43) -> clears steps, re-seeks, and shifts seek result to order2 + orderByte to order1!
        val ob2 = sim.orderByte(2) // 0x41
        sim.applyCommand(BattleCommand.ReleaseCohort(2, ob2))
        assertEquals(STATE_RELEASED, ds.unitState(2))
        assertEquals(ob2, ds.unitOrder(2, 0))
        assertEquals(0xC5, ds.unitOrder(2, 1)) // (20,20) to (15,10): dx=5, dy=10 -> dy>dx -> ox=0xC5

        // RunAway on state 2 WITH steps (0xC5) -> state 1, flees, shifts flee order to order2 and orderByte to order1
        sim.applyCommand(BattleCommand.RunAway(1, 0xC1))
        assertEquals(STATE_ORDERS, ds.unitState(1))
        assertEquals(0xC1, ds.unitOrder(1, 0))
        assertEquals((1 shl 6) or (0x2C - 20), ds.unitOrder(1, 1))

        // RunAway on state 1 WITHOUT steps -> flees directly in order1, no shift
        ds.setUnitOrder(1, 0, 0x80)
        ds.setUnitOrder(1, 1, 0x80)
        sim.applyCommand(BattleCommand.RunAway(1, 0xC1))
        assertEquals((1 shl 6) or (0x2C - 20), ds.unitOrder(1, 0))
        assertEquals(0x80, ds.unitOrder(1, 1))

        // Melee (D21E): releases Roman non-generals, clears general steps (& 0xC0), ignores enemy
        ds.setUnitState(1, STATE_ORDERS)
        ds.setUnitOrder(1, 0, 0xC3)
        ds.setUnitState(2, STATE_RELEASED)
        ds.setUnitOrder(2, 0, 0x45)
        ds.setUnitOrder(3, 0, 0xC4)
        sim.applyCommand(BattleCommand.Melee)
        assertEquals(STATE_RELEASED, ds.unitState(1))
        assertEquals(STATE_RELEASED, ds.unitState(2))
        assertEquals(STATE_ORDERS, ds.unitState(3))
        assertEquals(0xC0, ds.unitOrder(3, 0), "general steps masked with 0xC0")
        assertEquals(STATE_ORDERS, ds.unitState(4), "enemy untouched")

        // Retreat (D299): Roman state 2 -> 1 and flees; gone unit 5 untouched; enemy untouched
        sim.applyCommand(BattleCommand.Retreat)
        assertEquals(STATE_ORDERS, ds.unitState(1))
        assertEquals((1 shl 6) or (0x2C - 20), ds.unitOrder(1, 0))
        assertEquals(STATE_ORDERS, ds.unitState(2))
        assertEquals(STATE_ORDERS, ds.unitState(3))
        assertEquals((1 shl 6) or (0x2C - 25), ds.unitOrder(3, 0))
        assertEquals(STATE_GONE, ds.unitState(5))
        assertEquals(0x80, ds.unitOrder(5, 0))
        assertEquals(STATE_ORDERS, ds.unitState(4))
    }

    @Test
    fun effMoraleAndCommanderCharismaWrap() {
        val ds = baseDs(unitCount = 4)
        ds.w8(ROMAN_GENERAL, 1)
        ds.w8(GameState.COMMANDERS + 2, 20) // charisma = 20
        ds.w8(GameState.COMMANDERS + 4, 0) // alive
        setupUnit(ds, id = 1, men = 5, x = 20, y = 20, type = GEN, side = 0, facing = 3, morale = 60)
        setupUnit(ds, id = 2, men = 100, x = 23, y = 24, type = INF, side = 0, facing = 3, morale = 50)
        setupUnit(ds, id = 3, men = 100, x = 20, y = 21, type = INF, side = 1, facing = 1, morale = 50)

        val sim = BattleSim(ds)
        // Distance = |20-23| + |20-24| = 7 -> bonus = 20 - 7 = 13 -> eff = 50 + 13 = 63
        assertEquals(63, sim.eff(2))
        // Enemy gets no Roman charisma bonus
        assertEquals(50, sim.eff(3))
        // 8-bit wrap: morale 250 + bonus 13 = 263 -> 7
        ds.setUnitMorale(2, 250)
        assertEquals(7, sim.eff(2))
        // Far away -> bonus clamped to 0
        ds.setUnitX(2, 40)
        ds.setUnitY(2, 40)
        ds.setUnitMorale(2, 50)
        assertEquals(50, sim.eff(2))
        // Commander fallen -> no bonus even at distance 0
        ds.setUnitX(2, 20)
        ds.setUnitY(2, 20)
        ds.w8(GameState.COMMANDERS + 4, 2)
        assertEquals(50, sim.eff(2))
    }

    @Test
    fun turnInfantryAndEleGenShiftAndBlockedRollback() {
        val ds = baseDs(unitCount = 5)
        // TURN_SHIFT_X (0x740A) / TURN_SHIFT_Y (0x741A) for old=1 -> new=2: dx=+1, dy=-1
        ds.w8(TURN_SHIFT_X + 1 * 4 + 2, 1)
        ds.w8(TURN_SHIFT_Y + 1 * 4 + 2, (-1) and 0xFF)

        val sim = BattleSim(ds)
        // Infantry turns instantly in one call, sets next = IDLE
        setupUnit(ds, id = 1, men = 100, x = 10, y = 10, type = INF, side = 0, facing = 3, turning = 0xFFFF, order1 = (1 shl 6) or 3)
        sim.place(1)
        sim.turn(1)
        assertEquals(1, ds.unitFacing(1))
        assertEquals(0, ds.unitTurning(1))
        assertEquals(IDLE, ds.unitNext(1))

        // Elephant 180-degree turn (old=1 -> target=3): steps halfway to f=2, applies shift (+1,-1), keeps turning=0xFFFF
        setupUnit(ds, id = 2, men = 20, x = 20, y = 20, type = ELE, side = 1, facing = 1, turning = 0xFFFF, order1 = (3 shl 6) or 2)
        sim.place(2)
        sim.turn(2)
        assertEquals(2, ds.unitFacing(2))
        assertEquals(21, ds.unitX(2))
        assertEquals(19, ds.unitY(2))
        assertEquals(0xFFFF, ds.unitTurning(2))
        assertEquals((1 shl 4) or TURN, ds.unitNext(2))

        // Blocked turn rolls back position and facing and sets next = IDLE
        setupUnit(ds, id = 3, men = 20, x = 30, y = 20, type = ELE, side = 1, facing = 1, turning = 0xFFFF, order1 = (2 shl 6) or 2)
        setupUnit(ds, id = 4, men = 100, x = 32, y = 19, type = INF, side = 0, facing = 3)
        sim.place(3)
        sim.place(4)
        sim.turn(3)
        assertEquals(1, ds.unitFacing(3), "blocked turn restores old facing")
        assertEquals(30, ds.unitX(3), "blocked turn restores old x")
        assertEquals(20, ds.unitY(3), "blocked turn restores old y")
        assertEquals(0xFFFF, ds.unitTurning(3))
        assertEquals(IDLE, ds.unitNext(3))
    }

    @Test
    fun recordDrawListGuardAt36AndFrameWrap() {
        val ds = baseDs(unitCount = 4)
        // Animation 5: seqPtr -> [2, 5, 7], basePic = 100, frames = 3
        val seqAddr = 0x8F20
        ds.w8(seqAddr + 0, 2)
        ds.w8(seqAddr + 1, 5)
        ds.w8(seqAddr + 2, 7)
        ds.w16(ANIM_SEQ_PTR + 2 * 5, seqAddr)
        ds.w16(ANIM_BASE_PIC + 2 * 5, 100)
        ds.w8(ANIM_FRAMES + 5, 3)

        val sim = BattleSim(ds)
        // Side-1 unit with negative signed x (-2 = 0xFE) to verify cbw sign extension into cx
        setupUnit(ds, id = 1, men = 100, x = 0xFE, y = 0x10, type = INF, side = 1, facing = 1, anim = 5, frame = 1)
        ds.w16(DRAW_COUNT, 0)
        sim.recordDrawAndAdvanceFrame(1, advance = true)
        assertEquals(1, ds.u16(DRAW_COUNT))
        assertEquals(0xFFFE, ds.u16(DRAW_RECORDS + 0), "cx = (0x10 << 8) | (s8(0xFE) & 0xFFFF) = 0xFFFE")
        assertEquals(100 + 5 + 0xBF, ds.u16(DRAW_RECORDS + 2), "side 1 adds 0xBF")
        assertEquals(1, ds.u8(DRAW_RECORDS + 4))
        assertEquals(5, ds.u8(DRAW_RECORDS + 5))
        assertEquals(2, ds.unitFrame(1))

        // Advance from frame 2 -> wraps to 0 at ANIM_FRAMES[5] == 3
        sim.recordDrawAndAdvanceFrame(1, advance = true)
        assertEquals(0, ds.unitFrame(1))

        // Guard at u16(A928) == 36: must NOT write past DRAW_RECORDS (0xAA02 DRAW_ORDER sentinel stays intact), still advances frame!
        ds.w16(DRAW_COUNT, 36)
        ds.w16(DRAW_ORDER, 0xCAFE)
        sim.recordDrawAndAdvanceFrame(1, advance = true)
        assertEquals(36, ds.u16(DRAW_COUNT))
        assertEquals(0xCAFE, ds.u16(DRAW_ORDER), "guard at 36 prevents overflow into DRAW_ORDER")
        assertEquals(1, ds.unitFrame(1), "frame still advances when draw list is full")

        // advance = false does not increment frame
        sim.recordDrawAndAdvanceFrame(1, advance = false)
        assertEquals(1, ds.unitFrame(1))
    }

    @Test
    fun tickLoopIdleCountersAndAggressiveRelease() {
        val ds = baseDs(unitCount = 3)
        ds.w8(ENEMY_AGGRESSIVE, 1)
        ds.w8(IDLE_TICKS + 1, 9) // next idle tick reaches 10 -> releases state-1 enemy!
        // Both sides alive and stationary (order1 = 0x80, state = 1)
        setupUnit(ds, id = 1, men = 100, x = 10, y = 20, type = INF, side = 0, facing = 3, state = STATE_ORDERS, order1 = 0x80)
        setupUnit(ds, id = 2, men = 100, x = 30, y = 10, type = INF, side = 1, facing = 1, state = STATE_ORDERS, order1 = 0x80)
        val sim = BattleSim(ds, tick = 0)
        sim.place(1)
        sim.place(2)

        val rng = Rng(ds).apply { seed(0x1234, 0x5678) }
        val ended = sim.advanceOneTick(rng)
        assertFalse(ended)
        assertEquals(1, sim.tick)
        assertEquals(1, ds.u8(IDLE_TICKS + 0))
        assertEquals(10, ds.u8(IDLE_TICKS + 1))
        assertEquals(STATE_RELEASED, ds.unitState(2), "aggressive enemy released at idle[1] >= 10")
        assertEquals(STATE_ORDERS, ds.unitState(1))
        assertEquals(2, ds.u16(DRAW_COUNT))
        assertEquals(1, ds.unitFrame(1))
        assertEquals(1, ds.unitFrame(2))
    }

    @Test
    fun rampageDirectionAndTelemetry() {
        val ds = baseDs(unitCount = 3)
        val sim = BattleSim(ds, tick = 76)
        setupUnit(ds, id = 1, men = 20, x = 20, y = 20, type = ELE, side = 1, facing = 1, state = STATE_PANICKED, turning = 0)
        sim.place(1)

        // Find seed where next(3) != 0 (straight) and seed where next(3) == 0 && next(4) != 1 (turn)
        var straightSeed = 0
        var turnSeed = 0
        var turnDir = -1
        for (s in 1..5000) {
            val r = Rng(DsImage()).apply { seed(s, s xor 0x5A5A) }
            val roll3 = r.next(3)
            if (roll3 != 0 && straightSeed == 0) {
                straightSeed = s
            } else if (roll3 == 0 && turnSeed == 0) {
                val d = r.next(4)
                if (d != 1) {
                    turnSeed = s
                    turnDir = d
                }
            }
            if (straightSeed != 0 && turnSeed != 0) break
        }
        assertTrue(straightSeed != 0 && turnSeed != 0)

        val rng = Rng(ds)
        // Straight rampage: keeps turning = 0, order2 = (1 << 6) | 2, rampages records turned = false
        rng.seed(straightSeed, straightSeed xor 0x5A5A)
        sim.rampage(1, rng)
        assertEquals(0, ds.unitTurning(1))
        assertEquals((1 shl 6) or 2, ds.unitOrder(1, 1))
        assertEquals(listOf(Triple(76, 1, false)), sim.rampages)

        // Turning rampage: sets turning = 0xFFFF, order2 = (turnDir << 6) | 2, rampages records turned = true
        rng.seed(turnSeed, turnSeed xor 0x5A5A)
        sim.rampage(1, rng)
        assertEquals(0xFFFF, ds.unitTurning(1))
        assertEquals((turnDir shl 6) or 2, ds.unitOrder(1, 1))
        assertEquals(listOf(Triple(76, 1, false), Triple(76, 1, true)), sim.rampages)

        // Dead elephant (men == 0) is a no-op
        ds.setUnitMen(1, 0)
        val rngState = rng.state()
        sim.rampage(1, rng)
        assertEquals(rngState, rng.state())
        assertEquals(2, sim.rampages.size)
    }

    @Test
    fun advanceCmdTurnFacingAndDieRemoval() {
        val ds = baseDs(unitCount = 4)
        val sim = BattleSim(ds)
        // Unit 1: CAV facing 1 with next = (old=0 << 4) | TURN -> CMD_ANIM[TURN][CAV][0] + 1 (since facing in 1..2)
        setupUnit(ds, id = 1, men = 100, x = 15, y = 15, type = CAV, side = 0, facing = 1, cmd = IDLE, next = (0 shl 4) or TURN)
        // Unit 2: CAV facing 0 with next = (old=3 << 4) | TURN -> CMD_ANIM[TURN][CAV][3] + 0 (since facing not in 1..2)
        setupUnit(ds, id = 2, men = 100, x = 20, y = 15, type = CAV, side = 0, facing = 0, cmd = IDLE, next = (3 shl 4) or TURN)
        // Unit 3: unit finishing DIE animation -> state becomes STATE_GONE and removed from grid
        setupUnit(ds, id = 3, men = 0, x = 25, y = 15, type = INF, side = 1, facing = 1, cmd = DIE, next = DIE)
        sim.place(1)
        sim.place(2)
        sim.place(3)

        // setNext must never overwrite DIE
        sim.setNext(3, WALK)
        assertEquals(DIE, ds.unitNext(3))

        sim.advanceCmd(1)
        val base1 = ds.u8(CMD_ANIM + (TURN * 4 + CAV) * 4 + 0)
        assertEquals((base1 + 1) and 0xFF, ds.unitAnim(1))
        assertEquals((0 shl 4) or TURN, ds.unitCmd(1))
        assertEquals(IDLE, ds.unitNext(1))

        sim.advanceCmd(2)
        val base2 = ds.u8(CMD_ANIM + (TURN * 4 + CAV) * 4 + 3)
        assertEquals(base2, ds.unitAnim(2))
        assertEquals((3 shl 4) or TURN, ds.unitCmd(2))
        assertEquals(IDLE, ds.unitNext(2))

        sim.advanceCmd(3)
        assertEquals(STATE_GONE, ds.unitState(3))
        assertEquals(0, ds.gridCell(25, 15))
    }

    @Test
    fun meleeAutoTurnFriendlyElephantAndGeneralZeroDamage() {
        val ds = baseDs(unitCount = 5)
        ds.w8(LEVELS, 1)
        val sim = BattleSim(ds)
        // Unit 1: Roman INF facing 0 (+x) at (10, 10) strikes idle enemy INF at (12, 10) facing 1 (not 2)
        setupUnit(ds, id = 1, men = 100, x = 10, y = 10, type = INF, side = 0, facing = 0, state = STATE_ORDERS)
        setupUnit(ds, id = 2, men = 100, x = 12, y = 10, type = INF, side = 1, facing = 1, state = STATE_ORDERS, cmd = IDLE, turning = 0)
        // Unit 3: Panicked enemy ELE facing 1 (+y) at (20, 10) strikes friendly enemy INF at (20, 13) -> ELE damages friendlies, no auto-turn because attacker state == 3!
        setupUnit(ds, id = 3, men = 20, x = 20, y = 10, type = ELE, side = 1, facing = 1, state = STATE_PANICKED)
        setupUnit(ds, id = 4, men = 100, x = 20, y = 13, type = INF, side = 1, facing = 0, state = STATE_ORDERS, cmd = IDLE, turning = 0, order1 = 0x80)
        for (u in 1..4) sim.place(u)

        val rng = Rng(ds).apply { seed(0x1234, 0x5678) }
        sim.melee(1, rng)
        // Idle defender turns to face opposite of attacker ((0 + 2) & 3 = 2)
        assertEquals(0xFFFF, ds.unitTurning(2))
        assertEquals((2 shl 6) or 1, ds.unitOrder(2, 0))
        assertTrue(ds.u16(ds.pendingAddr(2)) < 100)

        // Panicked elephant tramples friendly unit 4, does NOT trigger defender auto-turn (attacker state >= 3)
        sim.melee(3, rng)
        assertEquals(0, ds.unitTurning(4))
        assertEquals(0x80, ds.unitOrder(4, 0))
        assertTrue(ds.u16(ds.pendingAddr(4)) < 100)

        // General attacker deals 0 damage to non-general defender
        ds.setUnitType(1, GEN)
        ds.w16(ds.pendingAddr(2), 90)
        val before = rng.state()
        sim.melee(1, rng)
        assertEquals(before, rng.state(), "general attacker calls no damage RNG")
        assertEquals(90, ds.u16(ds.pendingAddr(2)))
    }

    @Test
    fun stepPanickedPassesFriendliesAndBlockedByEnemy() {
        val ds = baseDs(unitCount = 5)
        val sim = BattleSim(ds)
        // Unit 1: Panicked Roman INF at (10, 10) fleeing south (dir 1) into friendly unit 2 at (10, 12)
        setupUnit(ds, id = 1, men = 100, x = 10, y = 10, type = INF, side = 0, facing = 1, state = STATE_PANICKED, order1 = (1 shl 6) or 4)
        setupUnit(ds, id = 2, men = 100, x = 10, y = 12, type = INF, side = 0, facing = 3, state = STATE_ORDERS)
        // Unit 3: Panicked Roman INF at (20, 10) fleeing south (dir 1) into enemy unit 4 at (20, 12)
        setupUnit(ds, id = 3, men = 100, x = 20, y = 10, type = INF, side = 0, facing = 1, state = STATE_PANICKED, order1 = (1 shl 6) or 4)
        setupUnit(ds, id = 4, men = 100, x = 20, y = 12, type = INF, side = 1, facing = 3, state = STATE_ORDERS)
        for (u in 1..4) sim.place(u)

        // Unit 1 steps onto friendly footprint (blockedEnemy == 0) -> moves!
        assertEquals(0xFFFF, sim.step(1))
        assertEquals(11, ds.unitY(1))
        assertEquals((1 shl 6) or 3, ds.unitOrder(1, 0))
        assertEquals(WALK, ds.unitNext(1))

        // Unit 3 blocked by enemy footprint (blockedEnemy == 0xFF) -> stays put, IDLE, steps preserved
        assertEquals(0, sim.step(3))
        assertEquals(10, ds.unitY(3))
        assertEquals((1 shl 6) or 4, ds.unitOrder(3, 0))
        assertEquals(IDLE, ds.unitNext(3))
    }

    @Test
    fun writebackVictoryUpdatesLegionManpowerAweAndCareer() {
        val ds = baseDs(unitCount = 7)
        val state = GameState(ds)
        val province = 11
        val legion = 2

        // Set up legion 2: 800 inf, 200 cav, courage = 95 (> 0x5E -> capped at 99 = 0x63), type = 0, loc = 11, commander = 3
        state.setInfantry(legion, 800)
        state.setCavalry(legion, 200)
        state.setLegionCourage(legion, 95)
        state.setLegionType(legion, 0)
        state.setLegionLoc(legion, province)
        state.setCommander(legion, 3)
        ds.w8(BATTLE_COMMANDER, 3)
        state.setCommanderState(3, 2) // commander died during battle -> needsCommanderReplacement == true

        // Enemy record (C29A == province): 500 inf, 100 cav, 20 elephants, active = 0xFFFF
        ds.w16(BATTLE_ENEMY + 0, province)
        ds.w16(BATTLE_ENEMY + 2, 100) // cav
        ds.w16(BATTLE_ENEMY + 4, 500) // inf
        ds.w16(BATTLE_ENEMY + 6, 0xFFFF) // active
        ds.w8(BATTLE_ENEMY + 8, 20) // elephants

        // Province 11 maxManpower = 150 (smaller than enemySurvivors 200 -> clamped to 150)
        ds.w16(GameState.PROVINCES + 32 * province + 0x0A, 150)
        ds.w16(GameState.PROVINCES + 32 * province + 0x08, 10)

        // Neighbours of province 11: land 0 (awe = -10 -> +15), land 1 (awe = 85 -> 100), sea 27 (skipped), 0xFF (skipped)
        for (k in 0 until 8) ds.w8(NEIGHBOURS + 8 * province + k, 0xFF)
        ds.w8(NEIGHBOURS + 8 * province + 0, 0)
        ds.w8(NEIGHBOURS + 8 * province + 1, 1)
        ds.w8(NEIGHBOURS + 8 * province + 2, 27)
        ds.w8(GameState.PROVINCES + 32 * 0 + 0x11, (-10) and 0xFF)
        ds.w8(GameState.PROVINCES + 32 * 1 + 0x11, 85)
        ds.w8(GameState.PROVINCES + 32 * 2 + 0x11, 10) // non-neighbour untouched

        // Pre-seed career u32 counters near 16-bit carry boundary to test 32-bit adc
        ds.w16(CAREER_ROMAN_LOST, 0xFF00)
        ds.w16(CAREER_ROMAN_LOST + 2, 0x0001)
        ds.w16(CAREER_ENEMY_LOST, 0xFF80)
        ds.w16(CAREER_ENEMY_LOST + 2, 0x0002)
        ds.w16(BATTLES_WON, 4)

        // Units:
        // 1: Roman INF standing (600 men) -> makes win = true
        // 2: Roman CAV panicked (120 men) -> still counts toward Roman survivors!
        // 3: Roman GEN dead (0 men)
        // 4: Enemy INF panicked (160 men)
        // 5: Enemy CAV gone (40 men) -> still counts toward enemy survivors!
        // 6: Enemy ELE panicked (15 elephants) -> Q-LAND-05: omitted from enemySurvivors, included in enemyCasualties & C2A2!
        setupUnit(ds, id = 1, men = 600, x = 10, y = 10, type = INF, side = 0, facing = 3, state = STATE_ORDERS)
        setupUnit(ds, id = 2, men = 120, x = 12, y = 10, type = CAV, side = 0, facing = 3, state = STATE_PANICKED)
        setupUnit(ds, id = 3, men = 0, x = 14, y = 10, type = GEN, side = 0, facing = 3, state = STATE_GONE)
        setupUnit(ds, id = 4, men = 160, x = 20, y = 10, type = INF, side = 1, facing = 1, state = STATE_PANICKED)
        setupUnit(ds, id = 5, men = 40, x = 22, y = 10, type = CAV, side = 1, facing = 1, state = STATE_GONE)
        setupUnit(ds, id = 6, men = 15, x = 24, y = 10, type = ELE, side = 1, facing = 1, state = STATE_PANICKED)

        val sim = BattleSim(ds)
        val res = sim.writeback(province, legion, 0xFF)

        assertEquals(
            BattleResult(
                win = true,
                romanCasualties = 280, // (800 + 200) - (600 + 120)
                enemyCasualties = 405, // (500 + 100 + 20) - (160 + 40 + 15)
                romanSurvivors = 720,
                enemySurvivors = 200, // ei + ec (elephants omitted, Q-LAND-05)
                enemyElephantsLeft = 15,
            ),
            res,
        )
        assertEquals(0, ds.u16(BATTLE_ENEMY + 6), "C2A0 cleared on victory")
        assertEquals(40, ds.u16(BATTLE_ENEMY + 2))
        assertEquals(160, ds.u16(BATTLE_ENEMY + 4))
        assertEquals(15, ds.u8(BATTLE_ENEMY + 8))
        assertEquals(600, state.infantry(legion))
        assertEquals(120, state.cavalry(legion))
        assertEquals(99, state.legionCourage(legion), "courage > 0x5E capped at 0x63 (99)")
        assertEquals(150, state.manpower(province), "province manpower clamped to maxManpower")
        assertEquals(15, state.awe(0), "signed -10 + 25 = 15")
        assertEquals(100, state.awe(1), "85 + 25 capped at 100")
        assertEquals(10, state.awe(2), "non-neighbour awe unchanged")
        assertEquals(5, ds.u16(BATTLES_WON))

        // 32-bit carry check: 0x0001FF00 + 280 (0x118) = 0x00020018; 0x0002FF80 + 405 (0x195) = 0x00030115
        assertEquals(0x0018, ds.u16(CAREER_ROMAN_LOST))
        assertEquals(0x0002, ds.u16(CAREER_ROMAN_LOST + 2))
        assertEquals(0x0115, ds.u16(CAREER_ENEMY_LOST))
        assertEquals(0x0003, ds.u16(CAREER_ENEMY_LOST + 2))
        assertTrue(sim.needsCommanderReplacement(legion))

        // Also check normal courage +5 (not capped) and unclamped manpower (< maxManpower)
        state.setLegionCourage(legion, 94) // 0x5E: <= 0x5E -> +5 = 99
        ds.w16(GameState.PROVINCES + 32 * province + 0x0A, 500)
        ds.w16(BATTLE_ENEMY + 2, 100)
        ds.w16(BATTLE_ENEMY + 4, 500)
        ds.w8(BATTLE_ENEMY + 8, 20)
        sim.writeback(province, legion, 0xFF)
        assertEquals(99, state.legionCourage(legion))
        assertEquals(200, state.manpower(province), "manpower = eLeft (200) when <= maxManpower (500)")

        state.setLegionCourage(legion, 70)
        sim.writeback(province, legion, 0xFF)
        assertEquals(75, state.legionCourage(legion))
    }

    @Test
    fun writebackDefeatDisbandsEmptyLegionOrLowersCourage() {
        // Case A: All Roman cohorts wiped (ri = rc = 0), living Roman general does NOT grant win -> disbands legion
        val ds1 = baseDs(unitCount = 5)
        val st1 = GameState(ds1)
        val prov = 5
        val leg = 1
        st1.setInfantry(leg, 400)
        st1.setCavalry(leg, 100)
        st1.setLegionCourage(leg, 60)
        st1.setLegionType(leg, 0)
        st1.setLegionLoc(leg, prov)
        st1.setCommander(leg, 2)
        ds1.w8(BATTLE_COMMANDER, 2)
        st1.setCommanderState(2, 0) // alive commander should be freed to state 1 by disbandLegion
        ds1.w16(BATTLE_ENEMY + 0, prov)
        ds1.w16(BATTLE_ENEMY + 2, 50)
        ds1.w16(BATTLE_ENEMY + 4, 300)
        ds1.w16(BATTLE_ENEMY + 6, 0xFFFF)
        ds1.w8(BATTLE_ENEMY + 8, 10)
        ds1.w16(BATTLES_WON, 7)

        setupUnit(ds1, id = 1, men = 0, x = 10, y = 10, type = INF, side = 0, facing = 3, state = STATE_GONE)
        setupUnit(ds1, id = 2, men = 5, x = 12, y = 10, type = GEN, side = 0, facing = 3, state = STATE_ORDERS)
        setupUnit(ds1, id = 3, men = 220, x = 20, y = 10, type = INF, side = 1, facing = 1, state = STATE_ORDERS)
        setupUnit(ds1, id = 4, men = 8, x = 24, y = 10, type = ELE, side = 1, facing = 1, state = STATE_ORDERS)

        val sim1 = BattleSim(ds1)
        val r1 = sim1.writeback(prov, leg, 0xFF)
        assertFalse(r1.win, "living general alone cannot win")
        assertEquals(500, r1.romanCasualties)
        assertEquals(0, r1.romanSurvivors)
        assertEquals(132, r1.enemyCasualties) // (300 + 50 + 10) - (220 + 0 + 8)
        assertEquals(220, r1.enemySurvivors)
        assertEquals(8, r1.enemyElephantsLeft)
        assertEquals(NONE, st1.legionType(leg), "empty legion disbanded")
        assertEquals(NONE, st1.legionLoc(leg))
        assertEquals(1, st1.commanderState(2), "surviving commander freed on disband")
        assertFalse(sim1.needsCommanderReplacement(leg))
        assertEquals(7, ds1.u16(BATTLES_WON), "C0FA unchanged on defeat")
        assertEquals(0xFFFF, ds1.u16(BATTLE_ENEMY + 6), "C2A0 unchanged on defeat")
        assertEquals(220, st1.nativeInfantry(prov))
        assertEquals(0, st1.nativeCavalry(prov))
        assertEquals(8, st1.elephants(prov))

        // Case A2: Fallen commander (state 2) stays state 2 on disband, and needsCommanderReplacement is false because legion is disbanded
        val ds1b = baseDs(unitCount = 3)
        val st1b = GameState(ds1b)
        st1b.setInfantry(leg, 100)
        st1b.setLegionType(leg, 0)
        st1b.setLegionLoc(leg, prov)
        st1b.setCommander(leg, 4)
        ds1b.w8(BATTLE_COMMANDER, 4)
        st1b.setCommanderState(4, 2)
        ds1b.w16(BATTLE_ENEMY + 0, prov)
        ds1b.w16(BATTLE_ENEMY + 4, 200)
        setupUnit(ds1b, id = 1, men = 0, x = 10, y = 10, type = INF, side = 0, facing = 3, state = STATE_GONE)
        setupUnit(ds1b, id = 2, men = 150, x = 20, y = 10, type = INF, side = 1, facing = 1, state = STATE_ORDERS)
        val sim1b = BattleSim(ds1b)
        sim1b.writeback(prov, leg, 0xFF)
        assertEquals(NONE, st1b.legionType(leg))
        assertEquals(2, st1b.commanderState(4), "fallen commander keeps state 2 on disband")
        assertFalse(sim1b.needsCommanderReplacement(leg), "disbanded legion does not replace commander")

        // Case B: Roman survivors fled (state 3/4, ri > 0) -> defeat, NOT disbanded, courage -5 floored at 0
        val ds2 = baseDs(unitCount = 5)
        val st2 = GameState(ds2)
        st2.setInfantry(leg, 300)
        st2.setCavalry(leg, 0)
        st2.setLegionCourage(leg, 3) // 3 - 5 floored at 0
        st2.setLegionType(leg, 0)
        st2.setLegionLoc(leg, prov)
        st2.setCommander(leg, 5)
        ds2.w8(BATTLE_COMMANDER, 5)
        st2.setCommanderState(5, 2) // fallen commander with surviving legion -> needsCommanderReplacement == true
        ds2.w16(BATTLE_ENEMY + 0, prov)
        ds2.w16(BATTLE_ENEMY + 2, 60)
        ds2.w16(BATTLE_ENEMY + 4, 400)
        ds2.w8(BATTLE_ENEMY + 8, 5)

        setupUnit(ds2, id = 1, men = 120, x = 10, y = 10, type = INF, side = 0, facing = 3, state = STATE_GONE)
        setupUnit(ds2, id = 2, men = 310, x = 20, y = 10, type = INF, side = 1, facing = 1, state = STATE_ORDERS)
        setupUnit(ds2, id = 3, men = 45, x = 22, y = 10, type = CAV, side = 1, facing = 1, state = STATE_ORDERS)
        setupUnit(ds2, id = 4, men = 4, x = 24, y = 10, type = ELE, side = 1, facing = 1, state = STATE_ORDERS)

        val sim2 = BattleSim(ds2)
        val r2 = sim2.writeback(prov, leg, 0xFF)
        assertFalse(r2.win)
        assertEquals(0, st2.legionType(leg), "surviving legion not disbanded")
        assertEquals(120, st2.infantry(leg))
        assertEquals(0, st2.legionCourage(leg), "courage 3 - 5 floored at 0")
        assertEquals(310, st2.nativeInfantry(prov))
        assertEquals(45, st2.nativeCavalry(prov))
        assertEquals(4, st2.elephants(prov))
        assertTrue(sim2.needsCommanderReplacement(leg))

        // Courage 20 - 5 = 15
        st2.setLegionCourage(leg, 20)
        sim2.writeback(prov, leg, 0xFF)
        assertEquals(15, st2.legionCourage(leg))
    }

    @Test
    fun Q_LAND_05_c29aProvinceWriteback() {
        val province = 9
        val legion = 0
        val enemySlot = 0

        // 1. Foreign army (enemy = 0) whose nation C29A == province:
        //    On DEFEAT writes survivors to province native forces instead of ARMIES[0]!
        val dsDefeat = baseDs(unitCount = 4)
        val stDefeat = GameState(dsDefeat)
        stDefeat.setInfantry(legion, 500)
        stDefeat.setLegionType(legion, 0)
        stDefeat.setLegionCourage(legion, 50)
        stDefeat.setArmyNation(enemySlot, province)
        stDefeat.setArmyInfantry(enemySlot, 999)
        stDefeat.setArmyCavalry(enemySlot, 888)
        stDefeat.setArmyElephants(enemySlot, 77)
        stDefeat.setArmyActive(enemySlot, 0xFFFF)

        dsDefeat.w16(BATTLE_ENEMY + 0, province) // C29A == province
        dsDefeat.w16(BATTLE_ENEMY + 2, 100)
        dsDefeat.w16(BATTLE_ENEMY + 4, 400)
        dsDefeat.w16(BATTLE_ENEMY + 6, 0xFFFF)
        dsDefeat.w8(BATTLE_ENEMY + 8, 12)

        setupUnit(dsDefeat, id = 1, men = 100, x = 10, y = 10, type = INF, side = 0, facing = 3, state = STATE_PANICKED)
        setupUnit(dsDefeat, id = 2, men = 320, x = 20, y = 10, type = INF, side = 1, facing = 1, state = STATE_ORDERS)
        setupUnit(dsDefeat, id = 3, men = 9, x = 22, y = 10, type = ELE, side = 1, facing = 1, state = STATE_ORDERS)

        BattleSim(dsDefeat).writeback(province, legion, enemySlot)
        assertEquals(320, stDefeat.nativeInfantry(province), "Q-LAND-05: writes to province when C29A == province")
        assertEquals(0, stDefeat.nativeCavalry(province))
        assertEquals(9, stDefeat.elephants(province))
        assertEquals(999, stDefeat.armyInfantry(enemySlot), "ARMIES[0] untouched when C29A == province")
        assertEquals(888, stDefeat.armyCavalry(enemySlot))
        assertEquals(77, stDefeat.armyElephants(enemySlot))

        // 2. Foreign army (enemy = 0) whose nation C29A == province on WIN:
        //    Updates province manpower and leaves ARMIES[0] untouched!
        val dsWinSame = baseDs(unitCount = 3)
        val stWinSame = GameState(dsWinSame)
        stWinSame.setInfantry(legion, 500)
        stWinSame.setLegionType(legion, 0)
        stWinSame.setLegionCourage(legion, 50)
        dsWinSame.w16(GameState.PROVINCES + 32 * province + 0x0A, 1000)
        stWinSame.setManpower(province, 10)
        stWinSame.setArmyActive(enemySlot, 0xFFFF)
        dsWinSame.w16(BATTLE_ENEMY + 0, province)
        dsWinSame.w16(BATTLE_ENEMY + 4, 400)
        dsWinSame.w16(BATTLE_ENEMY + 6, 0xFFFF)
        setupUnit(dsWinSame, id = 1, men = 450, x = 10, y = 10, type = INF, side = 0, facing = 3, state = STATE_ORDERS)
        setupUnit(dsWinSame, id = 2, men = 180, x = 20, y = 10, type = INF, side = 1, facing = 1, state = STATE_PANICKED)

        BattleSim(dsWinSame).writeback(province, legion, enemySlot)
        assertEquals(180, stWinSame.manpower(province), "Q-LAND-05: updates province manpower when C29A == province")
        assertTrue(stWinSame.armyActive(enemySlot), "ARMIES[0] untouched when C29A == province")

        // 3. Foreign army (enemy = 0) whose nation C29A != province:
        //    Copies C29A..C2A5 (12 bytes) back to ARMIES[0] and leaves province native/manpower untouched!
        val dsForeign = baseDs(unitCount = 4)
        val stForeign = GameState(dsForeign)
        stForeign.setInfantry(legion, 500)
        stForeign.setLegionType(legion, 0)
        stForeign.setLegionCourage(legion, 50)
        stForeign.setManpower(province, 333)
        stForeign.setNativeInfantry(province, 444)
        stForeign.setArmyActive(enemySlot, 0xFFFF)

        val foreignNation = 1 // Carthago != Asia (9)
        dsForeign.w16(BATTLE_ENEMY + 0, foreignNation)
        dsForeign.w16(BATTLE_ENEMY + 2, 100)
        dsForeign.w16(BATTLE_ENEMY + 4, 400)
        dsForeign.w16(BATTLE_ENEMY + 6, 0xFFFF)
        dsForeign.w8(BATTLE_ENEMY + 8, 15)
        dsForeign.w8(BATTLE_ENEMY + 9, 80) // discipline
        dsForeign.w8(BATTLE_ENEMY + 10, 70) // courage
        dsForeign.w8(BATTLE_ENEMY + 11, 0x42) // trailing byte in 12B record

        setupUnit(dsForeign, id = 1, men = 450, x = 10, y = 10, type = INF, side = 0, facing = 3, state = STATE_ORDERS)
        setupUnit(dsForeign, id = 2, men = 120, x = 20, y = 10, type = INF, side = 1, facing = 1, state = STATE_PANICKED)
        setupUnit(dsForeign, id = 3, men = 7, x = 22, y = 10, type = ELE, side = 1, facing = 1, state = STATE_GONE)

        BattleSim(dsForeign).writeback(province, legion, enemySlot)
        assertEquals(foreignNation, stForeign.armyNation(enemySlot))
        assertEquals(0, stForeign.armyCavalry(enemySlot))
        assertEquals(120, stForeign.armyInfantry(enemySlot))
        assertFalse(stForeign.armyActive(enemySlot), "victory clears C2A0 and copies it to ARMIES[0]")
        assertEquals(7, stForeign.armyElephants(enemySlot))
        assertEquals(80, stForeign.armyDiscipline(enemySlot))
        assertEquals(70, stForeign.armyCourage(enemySlot))
        assertEquals(0x42, dsForeign.u8(GameState.ARMIES + 14 * enemySlot + 2 + 11))
        assertEquals(333, stForeign.manpower(province), "province manpower untouched for foreign nation")
        assertEquals(444, stForeign.nativeInfantry(province), "province native infantry untouched")
    }

    private val heldUp = listOf(STATE_PANICKED, STATE_ORDERS, STATE_ORDERS)
    private val allGone = listOf(STATE_GONE, STATE_GONE, STATE_GONE)

    private fun deadlock() = BattleSim(baseDs()).apply { plantDeadlock() }

    private fun BattleSim.run(ticks: Int, vararg first: BattleCommand) {
        val rng = Rng(ds)
        repeat(ticks) { t ->
            assertFalse(advanceOneTick(rng, if (t == 0) first.toList() else emptyList()), "over at tick $tick")
        }
    }

    @Test
    fun Q_LAND_08_stuckRetreatLeavesTheField() {
        val sim = deadlock()
        val ds = sim.ds
        sim.run(500)
        sim.run(500, BattleCommand.Melee, BattleCommand.ClearOrders(2), BattleCommand.CommitOrder(2, true))
        sim.plantDeadlock()

        sim.run(60, BattleCommand.Retreat)
        assertEquals(heldUp, ds.romanStates())
        sim.run(1)
        assertEquals(allGone, ds.romanStates())
        assertEquals(listOf(STATE_PANICKED, STATE_ORDERS), listOf(4, 5).map { ds.unitState(it) })
        val cells = (0 until GRID_SIZE).map { ds.u8(ds.battleGridBase() + it) }
        assertTrue(cells.none { it in 1..3 }, "no Roman left on the grid")
        assertEquals(8, cells.count { it in 4..5 })

        sim.run(30)
        assertTrue(sim.advanceOneTick(Rng(ds)), "the game's own end test ends it")
    }

    @Test
    fun Q_LAND_08_stuckRetreatIsADefeatWithSurvivors() {
        val sim = deadlock()
        val ds = sim.ds
        val st = GameState(ds)
        val leg = 1
        val prov = 5
        st.setInfantry(leg, 650) // 150 fell before
        st.setLegionCourage(leg, 60)
        st.setLegionType(leg, 0)
        ds.w16(BATTLE_ENEMY, prov)
        ds.w16(BATTLE_ENEMY + 4, 1000)
        ds.w16(BATTLES_WON, 7)
        sim.run(90, BattleCommand.Retreat)
        assertEquals(allGone, ds.romanStates())

        assertEquals(BattleResult(false, 150, 100, 500, 900, 0), sim.writeback(prov, leg, 0xFF))
        assertEquals(500, st.infantry(leg))
        assertEquals(0, st.legionType(leg), "the legion lives on")
        assertEquals(55, st.legionCourage(leg))
        assertEquals(0, st.commanderState(0), "so does its commander")
        assertFalse(sim.needsCommanderReplacement(leg))
        assertEquals(7, ds.u16(BATTLES_WON))
    }

    @Test
    fun Q_LAND_08_anotherOrderCancelsIt() {
        val others = listOf(
            BattleCommand.Melee,
            BattleCommand.MoveTarget(2, 20, 20),
            BattleCommand.ClearOrders(2),
            BattleCommand.CommitOrder(2, true),
            BattleCommand.ReleaseCohort(2, 0x41),
            BattleCommand.RunAway(2, 0x41),
        )
        for (other in others) {
            val sim = deadlock()
            sim.run(50, BattleCommand.Retreat)
            sim.run(100, other)
            assertEquals(STATE_PANICKED, sim.ds.unitState(1), "$other")
        }
        // A look at a unit is no order.
        val sim = deadlock()
        sim.run(50, BattleCommand.Retreat)
        sim.run(11, BattleCommand.CommitOrder(2, false))
        assertEquals(allGone, sim.ds.romanStates())
    }

    @Test
    fun Q_LAND_08_theWaitStartsAnew() {
        val changes = mapOf<String, BattleSim.() -> Unit>(
            "men" to { ds.setUnitMen(1, 299) },
            "enemy men" to { ds.setUnitMen(4, 399) },
            "enemy place" to { moveEnemy() },
            "x" to { remove(3); ds.setUnitX(3, 21); place(3) },
            "y" to { remove(3); ds.setUnitY(3, 5); place(3); ds.setUnitOrder(3, 0, 0x80) },
            "state" to { ds.setUnitState(3, STATE_PANICKED); ds.setUnitOrder(3, 0, 0x80) },
            "Retreat" to { applyCommand(BattleCommand.Retreat) },
        )
        for ((what, change) in changes) {
            val sim = deadlock()
            sim.run(50, BattleCommand.Retreat)
            sim.change()
            sim.run(if (what == "Retreat") 59 else 60) // the tick of a change does not count
            assertTrue(STATE_GONE !in sim.ds.romanStates(), what)
            sim.run(1)
            assertEquals(allGone, sim.ds.romanStates(), what)
        }
    }

    private fun BattleSim.moveEnemy() {
        remove(5)
        ds.setUnitX(5, 61 - ds.unitX(5))
        place(5)
    }

    /** Enemies on their way may still reach the Romans; but some walk about for ever. */
    @Test
    fun Q_LAND_08_aWalkingEnemyMakesTheWaitLonger() {
        val sim = deadlock()
        fun walk(ticks: Int, vararg first: BattleCommand) = repeat(ticks) {
            sim.moveEnemy()
            sim.run(1, *(if (it == 0) first else emptyArray()))
        }
        walk(600, BattleCommand.Retreat)
        assertEquals(heldUp, sim.ds.romanStates())
        // An enemy loss starts the long wait anew.
        sim.ds.setUnitMen(4, 399)
        walk(600)
        assertEquals(heldUp, sim.ds.romanStates())
        // Retreat again: only the short wait starts anew.
        walk(59, BattleCommand.Retreat)
        assertEquals(heldUp, sim.ds.romanStates())
        walk(1)
        assertEquals(allGone, sim.ds.romanStates())

        val single = deadlock()
        single.run(1, BattleCommand.Retreat)
        repeat(599) { single.moveEnemy(); single.run(1) }
        assertEquals(heldUp, single.ds.romanStates())
        single.moveEnemy()
        single.run(1)
        assertEquals(allGone, single.ds.romanStates())
    }

    @Test
    fun Q_LAND_08_theCommanderMayDieAfterTheOrder() {
        val sim = deadlock()
        sim.run(20, BattleCommand.Retreat)
        sim.remove(3)
        sim.ds.setUnitMen(3, 0)
        sim.ds.setUnitState(3, STATE_GONE)
        sim.ds.w8(GameState.COMMANDERS + 4, 2)
        sim.run(61)
        assertEquals(allGone, sim.ds.romanStates())
    }

    @Test
    fun Q_LAND_08_aBattleAlreadyWonStaysWon() {
        for (ticks in listOf(45, 60)) {
            val sim = deadlock()
            sim.run(ticks, BattleCommand.Retreat)
            sim.panic(5) // the last standing enemy
            sim.run(30)
            assertTrue(sim.advanceOneTick(Rng(sim.ds)))
            assertEquals(heldUp, sim.ds.romanStates())
            assertTrue(sim.writeback(5, 1, 0xFF).win)
        }
    }

    /** The numbers are from before the fix. */
    @Test
    fun Q_LAND_08_aRetreatThatGetsAwayIsUnchanged() {
        val sim = deadlock()
        val rng = Rng(sim.ds).apply { seed(0x1234, 0x5678) }
        sim.remove(4)
        sim.ds.setUnitState(4, STATE_GONE)
        var n = 0
        while (!sim.advanceOneTick(rng, if (n == 0) listOf(BattleCommand.Retreat) else emptyList())) n++
        assertEquals(listOf(175, 1858572699), listOf(n, sim.ds.bytes.contentHashCode()))
    }
}
