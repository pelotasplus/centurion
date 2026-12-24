package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.BATTLES_FOUGHT
import pl.pelotasplus.centurion.strategic.BATTLES_WON
import pl.pelotasplus.centurion.strategic.BATTLE_COMMANDER
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY
import pl.pelotasplus.centurion.strategic.LEVELS
import pl.pelotasplus.centurion.strategic.NEIGHBOURS
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.addCapped
import pl.pelotasplus.centurion.strategic.disbandLegion
import pl.pelotasplus.centurion.strategic.subFloored
import kotlin.math.abs

/**
 * Post-battle summary computed by `BattleSim.writeback` (`ov2:E21A`) and displayed on the
 * battle report screen (`ov2:E4B0..E574`).
 *
 * Per `Q-LAND-05`, [enemySurvivors] is `ei + ec` (omitting elephants) while [enemyCasualties]
 * includes elephants (`e0 - ei - ec - ee`).
 */
data class BattleResult(
    val win: Boolean,
    val romanCasualties: Int,
    val enemyCasualties: Int,
    val romanSurvivors: Int,
    val enemySurvivors: Int,
    val enemyElephantsLeft: Int,
)

/**
 * Pure command-bar mutations (`ov2:D21E`, `D299`, `D69A`/`D5A3`, `D5EE`, `D6E4`, `D7E8`, `D77C`),
 * shared between the live interactive command bar and `log.jsonl` replay tests.
 */
sealed interface BattleCommand {
    /** `ov2:D21E`: release all Roman non-general units; mask Roman general steps (`& 0xC0`). */
    data object Melee : BattleCommand

    /** `ov2:D299`: order all non-gone Roman units to flee. */
    data object Retreat : BattleCommand

    /** `ov2:D69A` (mouse drag) / `ov2:D5A3` (keypad): set order1 toward `(x, y)` and clear order2/3 to `0x80`. */
    data class MoveTarget(val unit: Int, val x: Int, val y: Int) : BattleCommand

    /** `ov2:D5EE`: clear all three order bytes of [unit] to `0x80`. */
    data class ClearOrders(val unit: Int) : BattleCommand

    /** `ov2:D6E4`: when [moved] is true, set `turning = 0xFFFF` and `state = 1` on [unit]. */
    data class CommitOrder(val unit: Int, val moved: Boolean) : BattleCommand

    /** `ov2:D7E8`: release a single non-general cohort, shifting [orderByte] if the unit had steps. */
    data class ReleaseCohort(val unit: Int, val orderByte: Int) : BattleCommand

    /** `ov2:D77C`: order a single non-gone unit to flee, shifting [orderByte] if the unit had steps. */
    data class RunAway(val unit: Int, val orderByte: Int) : BattleCommand
}

/** `Q-LAND-08`: a retreat is stuck when nothing on the field has changed for so many battle ticks (about 10 s). */
private const val STUCK_TICKS = 60

/** The same while enemies still walk about: they may be on their way to the Romans, or never arrive. */
private const val STUCK_TICKS_ENEMY_WALKS = 600

/**
 * Overlay 2 land battle simulation engine (`ov2:B0E0..E62F`).
 *
 * Operates directly on the 64 KiB [ds] image through `DS:C292` (units), `DS:C296` (pending),
 * and `DS:C2AE` (48×48 grid), so the exact same implementation drives both live games and
 * captured DOS DS dumps.
 */
class BattleSim(val ds: DsImage, var tick: Int = 0) {
    /**
     * `Q-LAND-02` test seam (`ov2:C948` / `B758` / `CF07`): default `0`; when a 1-wide unit
     * (`GEN`, `W == 1`) reads its 2-byte front-cell buffer, slot 1 is populated from this byte.
     */
    var staleFrontCell: Int = 0

    /** Telemetry counters for verification/testing (`slice29/e1` elephant panic & rampage paths). */
    val elephantOnlyTests = mutableListOf<Triple<Int, Int, Boolean>>()
    val rampages = mutableListOf<Triple<Int, Int, Boolean>>()

    // Q-LAND-08, not in DOS: is Retreat the last order; since when has nothing changed on the field, and since when
    // has no Roman unit changed and no enemy fallen?
    private var retreating = false
    private var quietField = 0
    private var quietRomans = 0
    private var lastField = emptyList<List<Int>>()

    // ------------------------------------------------------------------ footprint & grid

    /** `(xExtent, yExtent)` of unit record at [p]: `(D, W)` when facing `0`/`2`, `(W, D)` when `1`/`3`. */
    fun extents(p: Int): Pair<Int, Int> {
        val t = ds.u8(p + U_TYPE)
        val w = ds.unitWidth(t)
        val d = ds.unitDepth(t)
        val f = ds.u8(p + U_FACING)
        return if (f == 0 || f == 2) d to w else w to d
    }

    /** `ov2:C7E7`: returns `0` if clear, `0xFE` if wall, `0xFF` if another unit occupies the footprint. */
    fun blocked(p: Int, ident: Int): Int {
        val (ex, ey) = extents(p)
        val x = ds.u8(p + U_X)
        val y = ds.u8(p + U_Y)
        val id = ident and 0xFFFF
        var r = 0
        for (a in 0 until ex) {
            for (b in 0 until ey) {
                val v = ds.gridCell(x + a, y + b)
                if (v == WALL) {
                    r = WALL
                } else if (v != 0 && v != id) {
                    r = 0xFF
                }
            }
        }
        return r
    }

    /** `ov2:C890`: returns `0` if clear of walls/enemies, `0xFE` if wall, `0xFF` if an enemy occupies the footprint. */
    fun blockedEnemy(p: Int): Int {
        val (ex, ey) = extents(p)
        val x = ds.u8(p + U_X)
        val y = ds.u8(p + U_Y)
        val side = ds.u8(p + U_SIDE)
        var r = 0
        for (a in 0 until ex) {
            for (b in 0 until ey) {
                val v = ds.gridCell(x + a, y + b)
                if (v == WALL) {
                    r = WALL
                } else if (v != 0 && ds.u8(ds.unitAddr(v) + U_SIDE) != side) {
                    r = 0xFF
                }
            }
        }
        return r
    }

    /**
     * `ov2:C948`: returns the 2-cell front buffer of unit [i] in direction [d].
     * For 1-wide units (`W == 1`), cell 1 is uninitialised stack memory in DOS (`Q-LAND-02`),
     * defaulted to `0` and overridable via [staleFrontCell].
     */
    fun front(d: Int, i: Int): IntArray {
        val p = ds.unitAddr(i)
        val t = ds.u8(p + U_TYPE)
        val w = ds.unitWidth(t)
        val dd = ds.unitDepth(t)
        val x = ds.u8(p + U_X)
        val y = ds.u8(p + U_Y)
        val g = ds.battleGridBase()
        val out = intArrayOf(0, if (w == 1) staleFrontCell and 0xFF else 0)
        if (d !in 0..3) return out
        for (k in 0 until w) {
            val addr = when (d) {
                0 -> g + (((x + dd) * GRID_STRIDE) and 0xFFFF) + y + k
                1 -> g + x * GRID_STRIDE + y + dd + GRID_STRIDE * k
                2 -> g + x * GRID_STRIDE + y + k - GRID_STRIDE
                else -> g + x * GRID_STRIDE + y - 1 + GRID_STRIDE * k
            }
            if (k < 2) out[k] = ds.u8(addr)
        }
        return out
    }

    /** `ov2:CA55`: stamps unit [i] onto empty footprint cells; touching a wall marks it gone and removes it. */
    fun place(i: Int) {
        val p = ds.unitAddr(i)
        if (ds.u8(p + U_STATE) == STATE_GONE) return
        val (ex, ey) = extents(p)
        val x = ds.u8(p + U_X)
        val y = ds.u8(p + U_Y)
        for (a in 0 until ex) {
            for (b in 0 until ey) {
                val c = ds.gridCellAddr(x + a, y + b)
                if (ds.u8(c) == 0) ds.w8(c, i)
                if (ds.u8(c) == WALL) {
                    ds.w8(p + U_STATE, STATE_GONE)
                    remove(i)
                    return
                }
            }
        }
    }

    /** `ov2:CB3C`: erases unit [i]'s id from its footprint cells. */
    fun remove(i: Int) {
        val p = ds.unitAddr(i)
        val (ex, ey) = extents(p)
        val x = ds.u8(p + U_X)
        val y = ds.u8(p + U_Y)
        val idByte = i and 0xFF
        for (a in 0 until ex) {
            for (b in 0 until ey) {
                val c = ds.gridCellAddr(x + a, y + b)
                if (ds.u8(c) == idByte) ds.w8(c, 0)
            }
        }
    }

    // ------------------------------------------------------------------ setup

    /**
     * `ov2:DF24..DFAA`: sets `DS:C28C`, increments `DS:C0F8`, populates `DS:C29A..C2A5`
     * from province [province] (when `enemy == 0xFF`) or `ARMIES[enemy]`, and returns
     * `DS:C2A0 != 0` (`false` means ended army → early win, `Q-LAND-03`).
     */
    fun enter(province: Int, legion: Int, enemy: Int): Boolean {
        val leg = GameState.LEGIONS + 20 * legion
        ds.w8(BATTLE_COMMANDER, ds.u8(leg + 0x10))
        ds.w16(BATTLES_FOUGHT, ds.u16(BATTLES_FOUGHT) + 1)
        if ((enemy and 0xFFFF) == 0xFF) {
            val prov = GameState.PROVINCES + 32 * province
            ds.w16(BATTLE_ENEMY + 4, ds.u16(prov + 0x04)) // C29E native infantry
            ds.w16(BATTLE_ENEMY + 2, ds.u16(prov + 0x06)) // C29C native cavalry
            ds.w8(BATTLE_ENEMY + 8, ds.u8(prov + 0x10)) // C2A2 elephants
            ds.w8(BATTLE_ENEMY + 9, ds.u8(prov + 0x0F)) // C2A3 discipline
            ds.w8(BATTLE_ENEMY + 10, ds.u8(prov + 0x0E)) // C2A4 courage
            ds.w16(BATTLE_ENEMY + 0, province) // C29A nation
            ds.w16(BATTLE_ENEMY + 6, 0xFFFF) // C2A0 active
        } else {
            val army = GameState.ARMIES + 14 * enemy + 2
            for (k in 0 until 12) ds.w8(BATTLE_ENEMY + k, ds.u8(army + k))
        }
        return ds.u16(BATTLE_ENEMY + 6) != 0
    }

    /** `ov2:C11E`: marks grid cell `(x, y)` as `0xFE` when both coordinates are in `0..47`. */
    fun wall(x: Int, y: Int) {
        if (x in 0 until GRID_STRIDE && y in 0 until GRID_STRIDE) {
            ds.w8((ds.battleGridBase() + GRID_STRIDE * x + y) and 0xFFFF, WALL)
        }
    }

    /**
     * `ov2:DFD9..DFEC` + `ov2:BE44..BEAD`: zeroes the 48×48 grid at [gridAddr], writes
     * `DS:C2AE`, clears `DS:AA4C`, sets `DS:C2A9 = 0xFF`, and stamps the diamond walls `0xFE`.
     */
    fun initGrid(gridAddr: Int = HEAP_GRID) {
        ds.w16(BATTLE_GRID, gridAddr)
        for (k in 0 until GRID_SIZE) ds.w8(gridAddr + k, 0)
        ds.w8(END_COUNTER, 0)
        ds.w8(ENEMY_FORMATION, 0xFF)
        for (i in 0 until 19) wall(18 - i, i)
        for (i in 0 until 24) {
            wall(i, 23 + i)
            wall(43 - i, 23 - i)
        }
        for (i in 0 until 20) wall(24 + i, 47 - i)
        for (i in 19..21) wall(0, i)
        wall(19, 0)
    }

    /** `ov2:C5EC`: splits [total] men into units of at most [per], appending at `DS:AA4A`. */
    fun addUnits(total: Int, per: Int, type: Int, facing: Int, side: Int, morale: Int) {
        var rem = total.toShort().toInt()
        val perS = per.toShort().toInt()
        while (rem > 0) {
            val idx = ds.u16(NEXT_UNIT_ID)
            val p = ds.unitAddr(idx)
            ds.w8(p + U_SIDE, side)
            ds.w8(p + U_TYPE, type)
            ds.w8(p + U_FACING, facing)
            ds.w16(p + U_TURNING, 0xFFFF)
            ds.w16(p + U_MEN, if (perS <= rem) perS else rem)
            rem = (rem - perS).toShort().toInt()
            ds.w8(p + U_MORALE, morale)
            ds.w8(p + U_STATE, STATE_PLACED)
            ds.w8(p + U_FRAME, 0)
            ds.w8(p + U_ANIM, ds.u8(INIT_ANIM + (side and 0xFF) + 2 * (type and 0xFF)))
            ds.w8(p + U_CMD, 0)
            ds.w8(p + U_NEXT, 0)
            for (k in 0 until 3) ds.w8(p + U_ORDER1 + k, 0x80)
            ds.w16(NEXT_UNIT_ID, idx + 1)
        }
    }

    /** `ov2:C16A..C193`: the most men in one infantry unit of [legion], by its infantry and the difficulty. */
    internal fun cohortSize(legion: Int): Int {
        val q = ((ds.u16(GameState.LEGIONS + 20 * legion + 0x06) + 11) and 0xFFFF) / 12
        val cmin = ds.u16(COHORT_MIN + 2 * ds.u8(LEVELS))
        return minOf(maxOf(q, cmin), 500)
    }

    /** `ov2:C153`: sizes cohorts by difficulty, zeroes unit/pending buffers, and builds all units. */
    fun buildRoster(legion: Int, unitsAddr: Int = HEAP_UNITS, pendingAddr: Int = HEAP_PENDING) {
        val leg = GameState.LEGIONS + 20 * legion
        val legInf = ds.u16(leg + 0x06)
        val legCav = ds.u16(leg + 0x08)
        val cohort = cohortSize(legion)

        val ele = ds.u8(BATTLE_ENEMY + 8)
        val cav = ds.u16(BATTLE_ENEMY + 2)
        val inf = ds.u16(BATTLE_ENEMY + 4)

        val enemyCount = (((ele + 19) / 20) + 1 +
            (((cav + 149) and 0xFFFF) / 150) +
            (((inf + 499) and 0xFFFF) / 500)) and 0xFFFF
        val romanCount = ((((legCav + 149) and 0xFFFF) / 150) + 1 +
            (((legInf + cohort - 1) and 0xFFFF) / cohort)) and 0xFFFF

        ds.w16(ENEMY_UNITS_COUNT, enemyCount)
        ds.w16(ROMAN_UNITS_COUNT, romanCount)
        val n = (romanCount + enemyCount + 1) and 0xFFFF
        ds.w16(BATTLE_COUNT, n)
        ds.w16(BATTLE_UNITS, unitsAddr)
        ds.w16(BATTLE_PENDING, pendingAddr)
        for (k in 0 until n * UNIT_SIZE) ds.w8(unitsAddr + k, 0)
        for (k in 0 until n * 2) ds.w8(pendingAddr + k, 0)

        ds.w16(NEXT_UNIT_ID, 1)
        val romanMorale = ds.u8(leg + 0x0B)
        addUnits(legCav, 150, CAV, 3, 0, romanMorale)
        addUnits(legInf, cohort, INF, 3, 0, romanMorale)
        ds.w8(ROMAN_GENERAL, ds.u8(NEXT_UNIT_ID))
        addUnits(5, 5, GEN, 3, 0, romanMorale)

        val enemyMorale = ds.u8(BATTLE_ENEMY + 10)
        addUnits(ele, 20, ELE, 1, 1, enemyMorale)
        addUnits(cav, 150, CAV, 1, 1, enemyMorale)
        addUnits(inf, 500, INF, 1, 1, enemyMorale)
        addUnits(5, 5, GEN, 1, 1, enemyMorale)
    }

    /**
     * `ov2:BF40..BF96` (`Q-LAND-05`): resets `DS:C2A9 = 0xFF`, computes byte-truncated
     * `bucket = (((u16(73FE) - 2) & 0xFFFF) >> 2) & 0xFF`, and rolls weighted enemy formation from `DS:77F0`.
     */
    fun pickEnemyFormation(rng: Rng): Int {
        ds.w8(ENEMY_FORMATION, 0xFF)
        val style = ds.u8((GameState.PROVINCES + 32 * ds.u16(BATTLE_ENEMY) + 0x1A) and 0xFFFF)
        val bucket = (((ds.u16(ENEMY_UNITS_COUNT) - 2) and 0xFFFF) ushr 2) and 0xFF
        val r = rng.next(100)
        val row = ((style * 4 + bucket) * 5) and 0xFFFF
        var acc = 0
        while (true) {
            val f = (ds.u8(ENEMY_FORMATION) + 1) and 0xFF
            ds.w8(ENEMY_FORMATION, f)
            acc = (acc + ds.u8((ENEMY_FORM_ODDS + row + f) and 0xFFFF)) and 0xFFFF
            if (acc > r) break
        }
        return ds.u8(ENEMY_FORMATION)
    }

    /** `ov2:C715`: writes unit [i]'s `(x, y)` as `base0 + slot` for Rome (`side == 0`) or `base1 - slot` for enemy. */
    private fun slotPos(rec: Int, slot: Int, side: Int, i: Int) {
        val bx = ds.u8(rec + 0x24 + 2 * side)
        val by = ds.u8(rec + 0x25 + 2 * side)
        val sx = ds.u8(rec + 2 + 2 * slot)
        val sy = ds.u8(rec + 3 + 2 * slot)
        val p = ds.unitAddr(i)
        if (side == 0) {
            ds.w8(p + U_X, bx + sx)
            ds.w8(p + U_Y, by + sy)
        } else {
            ds.w8(p + U_X, bx - sx)
            ds.w8(p + U_Y, by - sy)
        }
    }

    /**
     * `ov2:C2F2` (`Q-LAND-03`): deploys elephants (`side == 1`), up to 4 cavalry into flank slots,
     * and remaining units into slots `0..17` (slot 17 reads `rec + 0x24`; units past slot 17 stay unplaced at `(0,0)`).
     */
    fun deploy(formation: Int, side: Int) {
        val f = formation and 0xFF
        val rec = ds.u16(FORMATION_PTRS + 2 * f)
        val count = ds.battleUnitCount()

        if (side == 1) {
            var k = 0
            for (i in 1 until count) {
                val p = ds.unitAddr(i)
                if (ds.u8(p + U_TYPE) == ELE) {
                    ds.w8(p + U_X, ds.u8(ELEPHANT_X + 6 * f + k))
                    ds.w8(p + U_Y, ds.u8(ELEPHANT_Y + f))
                    place(i)
                    ds.w8(p + U_ORDER1, 0xFE)
                    k++
                }
            }
        }

        var cavIdx = 1
        for (j in 0 until 4) {
            while (cavIdx < count) {
                val p = ds.unitAddr(cavIdx)
                if (ds.u8(p + U_SIDE) == side && ds.u8(p + U_TYPE) == CAV &&
                    ds.u8(p + U_X) == 0 && ds.u8(p + U_Y) == 0
                ) {
                    break
                }
                cavIdx++
            }
            if (cavIdx >= count) continue
            val slot = ds.u8(rec + 0x28 + j)
            slotPos(rec, slot, side, cavIdx)
            val p = ds.unitAddr(cavIdx)
            if (side == 1) {
                ds.w8(p + U_X, ds.u8(p + U_X) - 1)
                ds.w8(p + U_Y, ds.u8(p + U_Y) - 1)
            }
            ds.w8(p + U_ORDER1, slot)
            place(cavIdx)
            cavIdx++
        }

        var counter = 0
        for (i in 1 until count) {
            val p = ds.unitAddr(i)
            if (ds.u8(p + U_SIDE) != side || ds.u8(p + U_ORDER1) != 0x80) continue
            var ok = false
            var slot = 0
            val t = ds.u8(p + U_TYPE)
            while (!ok) {
                if (counter > 0x11) break
                val force: Boolean
                if (t == GEN) {
                    slot = 16
                    force = true
                } else {
                    slot = counter and 0xFF
                    force = false
                    counter++
                }
                slotPos(rec, slot, side, i)
                if (side == 1) {
                    ds.w8(p + U_X, ds.u8(p + U_X) + 1 - ds.unitWidth(t))
                    if (t != INF) ds.w8(p + U_Y, ds.u8(p + U_Y) - 1)
                }
                ok = blocked(p, i) == 0 || force
            }
            if (ok) {
                ds.w8(p + U_ORDER1, slot)
                place(i)
            }
        }
    }

    /** `ov2:C02F..C0A1`: picks enemy tactic into `DS:C2AB` and sets aggressive flag `DS:C2AD`. */
    fun pickEnemyTactic(playerFormation: Int, rng: Rng): Int {
        val style = ds.u8((GameState.PROVINCES + 32 * ds.u16(BATTLE_ENEMY) + 0x1A) and 0xFFFF)
        val enemyForm = ds.u8(ENEMY_FORMATION)
        val tab = ds.u16((ENEMY_TACTIC_ODDS + 2 * (5 * style + enemyForm)) and 0xFFFF)
        if (tab != 0) {
            val r = rng.next(100)
            var acc = 0
            ds.w8(ENEMY_TACTIC, 0xFF)
            val rowBase = 5 * (playerFormation and 0xFF)
            while (true) {
                val t = (ds.u8(ENEMY_TACTIC) + 1) and 0xFF
                ds.w8(ENEMY_TACTIC, t)
                acc = (acc + ds.u8((tab + rowBase + t) and 0xFFFF)) and 0xFFFF
                if (acc > r) break
            }
        } else {
            ds.w8(ENEMY_TACTIC, rng.next(4))
        }
        val enemyTac = ds.u8(ENEMY_TACTIC)
        val tacRec = (TACTIC_RECORDS + (5 * enemyForm + enemyTac) * 10) and 0xFFFF
        ds.w8(ENEMY_AGGRESSIVE, ds.u8(tacRec + 8))
        return enemyTac
    }

    /**
     * `ov2:C525` (`Q-LAND-03`): translates each unit's deployed slot byte in `order1` into its
     * 3 tactic orders from [tactics] (flipping direction `(d + 2) & 3` for `side == 1`), and sets `state = 1`.
     */
    fun assignOrders(formation: Int, tactic: Int, side: Int, tactics: TacticsTable) {
        val tacRec = (TACTIC_RECORDS + (5 * (formation and 0xFF) + (tactic and 0xFF)) * 10) and 0xFFFF
        val count = ds.battleUnitCount()
        for (i in 1 until count) {
            val p = ds.unitAddr(i)
            if (ds.u8(p + U_SIDE) != side) continue
            val tmp = ds.u8(p + U_ORDER1)
            ds.w8(p + U_ORDER1, 0x80)
            if (tmp == 0xFE) {
                ds.w8(p + U_ORDER1, 0x4B)
            } else {
                for (k in 0 until 3) {
                    val off = ds.u16(tacRec + 2 + 2 * k)
                    if (off == 0xFFFF) {
                        ds.w8(p + U_ORDER1 + k, 0x80)
                        continue
                    }
                    val b = tactics.order(off, tmp)
                    var d = (b ushr 6) and 3
                    val n = b and 0x3F
                    if (side == 1) d = (d + 2) and 3
                    ds.w8(p + U_ORDER1 + k, (d shl 6) or n)
                }
            }
            ds.w8(p + U_STATE, STATE_ORDERS)
        }
    }

    /**
     * `ov2:E003..E043`: initializes `DS:C28E` (inexperienced Roman legion flag), marks `legion +0x0F = 0xFF`
     * and `DS:C290 = 0` when elephants are present (`DS:C2A2 != 0`), and zeroes `DS:AA4E..AA4F` and `DS:C2B0..C2B3`.
     */
    fun afterSetup(legion: Int) {
        val leg = GameState.LEGIONS + 20 * legion
        ds.w16(BATTLE_INEXP, if (ds.u8(leg + 0x0F) == 0) 1 else 0)
        if (ds.u8(BATTLE_ENEMY + 8) != 0) {
            ds.w8(leg + 0x0F, 0xFF)
            ds.w16(BATTLE_INEXP + 2, 0)
        }
        for (s in 0 until 2) {
            ds.w8(IDLE_TICKS + s, 0)
            ds.w16(SIDE_MOVED + 2 * s, 0)
        }
    }

    // ------------------------------------------------------------------ animation & draw list

    /** `ov2:B925`: queues [cmd] in `U_NEXT` unless `DIE` is already queued. */
    fun setNext(i: Int, cmd: Int) {
        val p = ds.unitAddr(i)
        if (ds.u8(p + U_NEXT) != DIE) {
            ds.w8(p + U_NEXT, cmd)
        }
    }

    /** `ov2:B848`: transitions a unit's animation/command state at frame 0 (or removes it after `DIE`). */
    fun advanceCmd(i: Int) {
        val p = ds.unitAddr(i)
        if (ds.u8(p + U_CMD) == DIE) {
            ds.w8(p + U_STATE, STATE_GONE)
            remove(i)
            return
        }
        val nxt = ds.u8(p + U_NEXT)
        val cmd = nxt and 0x0F
        val t = ds.u8(p + U_TYPE)
        val facing = ds.u8(p + U_FACING)
        val anim = if (cmd == TURN) {
            var a = ds.u8(CMD_ANIM + (cmd * 4 + t) * 4 + ((nxt and 0x30) ushr 4))
            if (facing == 1 || facing == 2) a = (a + 1) and 0xFF
            a
        } else {
            ds.u8(CMD_ANIM + (cmd * 4 + t) * 4 + facing)
        }
        ds.w8(p + U_ANIM, anim)
        ds.w8(p + U_CMD, nxt)
        ds.w8(p + U_NEXT, ds.u8(NEXT_CMD_AFTER + cmd))
    }

    /**
     * `ov2:B94D`: appends a 6-byte record to `DS:A92A` while `u16(A928) < 36` (preventing overflow
     * into `DRAW_ORDER` at `DS:AA02`), and when [advance] is true increments `U_FRAME` modulo `DS:6BD0[anim]`.
     */
    fun recordDrawAndAdvanceFrame(i: Int, advance: Boolean) {
        val p = ds.unitAddr(i)
        if (ds.u8(p + U_STATE) == STATE_GONE) return
        val anim = ds.u8(p + U_ANIM)
        val seqPtr = ds.u16(ANIM_SEQ_PTR + 2 * anim)
        val frame = ds.u8(p + U_FRAME)
        val seqOff = if (ds.u8(seqPtr) == 0xFF) frame else ds.u8((seqPtr + frame) and 0xFFFF)
        var pic = (ds.u16(ANIM_BASE_PIC + 2 * anim) + seqOff) and 0xFFFF
        if (ds.u8(p + U_SIDE) == 1) pic = (pic + 0xBF) and 0xFFFF
        val cx = ((ds.u8(p + U_Y) shl 8) or (ds.s8(p + U_X) and 0xFFFF)) and 0xFFFF

        val drawCount = ds.u16(DRAW_COUNT)
        if (drawCount < 36) {
            val rec = DRAW_RECORDS + 6 * drawCount
            ds.w16(rec + 0, cx)
            ds.w16(rec + 2, pic)
            ds.w8(rec + 4, frame)
            ds.w8(rec + 5, anim)
            ds.w16(DRAW_COUNT, drawCount + 1)
        }
        if (advance) {
            val nextFrame = (frame + 1) and 0xFF
            ds.w8(p + U_FRAME, nextFrame)
            if (ds.u8(ANIM_FRAMES + anim) <= nextFrame) {
                ds.w8(p + U_FRAME, 0)
            }
        }
    }

    // ------------------------------------------------------------------ combat & morale

    /** `ov2:B7BE`: effective morale `(morale + max(charisma - |dx| - |dy|, 0)) & 0xFF` for Roman units with living commander. */
    fun eff(i: Int): Int {
        val p = ds.unitAddr(i)
        val morale = ds.u8(p + U_MORALE)
        val g = GameState.COMMANDERS + 6 * ds.u8(BATTLE_COMMANDER)
        if (ds.u8(g + 4) != 0 || ds.u8(p + U_SIDE) != 0) return morale
        val q = ds.unitAddr(ds.u8(ROMAN_GENERAL))
        val dx = abs(ds.s8(q + U_X) - ds.s8(p + U_X))
        val dy = abs(ds.s8(q + U_Y) - ds.s8(p + U_Y))
        var v = ds.u8(g + 2) - dy - dx
        if (v < 0) v = 0
        return (v + morale) and 0xFF
    }

    /**
     * `ov2:B319`: computes melee damage from unit record at DS address [attacker] against
     * unit record at DS address [defender].
     */
    fun damage(attacker: Int, defender: Int, rng: Rng): Int {
        val ta = ds.u8(attacker + U_TYPE)
        val td = ds.u8(defender + U_TYPE)
        val k = (ds.u8(attacker + U_FACING) - ds.u8(defender + U_FACING)) and 3
        var div = ds.u8(DAMAGE_DIV + (ta * 3 + td) * 4 + k)
        val diff = ds.u8(LEVELS)
        val sideD = ds.u8(defender + U_SIDE)
        if ((diff == 0 && sideD == 0) || (diff == 3 && sideD == 1)) {
            div = ((div * 3) / 2) and 0xFF
        } else if (diff == 2 && sideD == 1) {
            div = ((div * 5) / 4) and 0xFF
        }
        val maxroll = 64 / div
        val rolls = ((ds.s16(attacker + U_MEN) / ds.u8(HIT_DIV + ta)) + 1) and 0xFFFF
        var dmg = 0
        for (r in 0 until rolls) {
            dmg = (dmg + rng.next((maxroll + 1) and 0xFFFF)) and 0xFFFF
        }
        if (td != ELE && dmg < 1) dmg = 1
        return dmg
    }

    /**
     * `ov2:B0E0`: resolves melee attacks from unit [i] into its `W[type]` front cells.
     * Faithful to `Q-LAND-01` (reads `DS:C28E + 2 * attacker.side`) and `Q-LAND-05` (`dec u16` on general men).
     */
    fun melee(i: Int, rng: Rng) {
        val p = ds.unitAddr(i)
        if (ds.u16(p + U_MEN) == 0) return
        val t = ds.u8(p + U_TYPE)
        val st = ds.u8(p + U_STATE)
        if ((t != ELE && st == STATE_PANICKED) || st == STATE_GONE) return
        val width = ds.unitWidth(t)
        val cells = front(ds.u8(p + U_FACING), i)
        for (k in 0 until width) {
            val j = if (k < 2) cells[k] else 0
            if (j == 0 || j == WALL || j == 0xFF) continue
            val q = ds.unitAddr(j)
            val attackerType = ds.u8(p + U_TYPE)
            val attackerSide = ds.u8(p + U_SIDE)
            if (ds.u8(q + U_SIDE) == attackerSide && attackerType != ELE) continue

            setNext(i, ATTACK)
            // Q-LAND-01: THE ELEPHANT BUG reads DS:C28E[attacker.side] (C290 for side-1 elephants)
            if (attackerType == ELE && ds.u16(BATTLE_INEXP + 2 * attackerSide) != 0) {
                val thresh = maxOf(eff(j) - 25, 0)
                if (rng.next(100) > thresh) {
                    ds.w8(q + U_STATE, STATE_PANICKED)
                    flee(j)
                }
            }
            if (ds.u8(q + U_CMD) == IDLE && ds.u8(p + U_STATE) < STATE_PANICKED) {
                val f = (ds.u8(p + U_FACING) + 2) and 3
                if (f != ds.u8(q + U_FACING)) {
                    ds.w16(q + U_TURNING, 0xFFFF)
                    ds.w8(q + U_ORDER1, (f shl 6) or 1)
                }
            }
            var pend = ds.u16(ds.pendingAddr(j))
            if (ds.u8(q + U_TYPE) == GEN) {
                // Q-LAND-05: 16-bit dec wraps 0 -> 0xFFFF if struck twice at men == 1 on same tick
                val nextMen = (ds.u16(q + U_MEN) - 1) and 0xFFFF
                ds.w16(q + U_MEN, nextMen)
                if (nextMen == 0) {
                    setNext(j, DIE)
                    val defSide = ds.u8(q + U_SIDE)
                    generalDies(defSide, rng)
                    if (defSide == 0) {
                        ds.w8(GameState.COMMANDERS + 6 * ds.u8(BATTLE_COMMANDER) + 4, 2)
                    }
                }
            } else {
                val dmg = if (attackerType == GEN) 0 else damage(p, q, rng)
                pend = (pend - dmg) and 0xFFFF
                if ((pend and 0x8000) != 0) pend = 0
            }
            ds.w16(ds.pendingAddr(j), pend)
        }
    }

    /** `ov2:B405`: applies pending casualties simultaneously, updates morale, and runs panic / elephant-only checks. */
    fun casualties(rng: Rng) {
        val count = ds.battleUnitCount()
        for (i in 1 until count) {
            val p = ds.unitAddr(i)
            val men = ds.u16(p + U_MEN)
            if (men == 0 || ds.u8(p + U_TYPE) == GEN) continue
            val pend = ds.u16(ds.pendingAddr(i))
            val lost = (men - pend) and 0xFFFF
            val x16 = ((lost shl 4) and 0xFFFF).toShort().toInt()
            val menS = men.toShort().toInt()
            if (x16 > menS) {
                val lostS = lost.toShort().toInt()
                val half = (lostS / 2) and 0xFF
                var m = (ds.u8(p + U_MORALE) - half) and 0xFF
                if ((m and 0x80) != 0) m = 0
                ds.w8(p + U_MORALE, m)
                if (ds.s8(p + U_MORALE) < 50) {
                    val e = eff(i)
                    if (rng.next(100) > ((e shl 1) and 0xFFFF)) {
                        panic(i)
                    }
                }
            } else if (ds.u8(p + U_TYPE) == ELE && lost != 0) {
                val hit = rng.next(100) > 75
                if (hit) panic(i)
                elephantOnlyTests.add(Triple(tick, i, hit))
            }
            ds.w16(p + U_MEN, pend)
            if (pend == 0) {
                setNext(i, DIE)
            }
        }
    }

    /** Marks unit [i] panicked (`state = 3`) and sets its flee order. */
    fun panic(i: Int) {
        ds.w8(ds.unitAddr(i) + U_STATE, STATE_PANICKED)
        flee(i)
    }

    /** `ov2:B4E5`: lowers morale by 15 (floored at 0) and runs panic tests on every non-gone unit of [side]. */
    fun generalDies(side: Int, rng: Rng) {
        val count = ds.battleUnitCount()
        val s = side and 0xFF
        for (i in 1 until count) {
            val p = ds.unitAddr(i)
            if (ds.u8(p + U_SIDE) != s || ds.u8(p + U_STATE) == STATE_GONE) continue
            val m = maxOf(ds.s8(p + U_MORALE) - 15, 0)
            ds.w8(p + U_MORALE, m)
            val r8 = rng.next(100).toByte().toInt()
            if (ds.s8(p + U_MORALE) < r8) {
                panic(i)
            }
        }
    }

    /** `ov2:D08E`: sets unit [i]'s flee order toward its side's map edge (`y = 0` for side 1, `y = 0x2C` for side 0). */
    fun flee(i: Int) {
        val p = ds.unitAddr(i)
        if (ds.u8(p + U_STATE) == STATE_GONE) return
        val d: Int
        val n: Int
        if (ds.u8(p + U_SIDE) == 1) {
            d = 3
            n = ds.u8(p + U_Y)
        } else {
            d = 1
            n = (0x2C - ds.u8(p + U_Y)) and 0xFF
        }
        ds.w8(p + U_ORDER1, ((d shl 6) or n) and 0xFF)
        if (ds.u8(p + U_FACING) != d) {
            ds.w16(p + U_TURNING, 0xFFFF)
        }
    }

    // ------------------------------------------------------------------ movement & AI

    /** `ov2:B5E3`: chooses a pursuit order toward the nearest standing enemy (ties prefer `GEN`; `Q-LAND-02` seam via `front`). */
    fun seek(i: Int) {
        val p = ds.unitAddr(i)
        val mySide = ds.u8(p + U_SIDE)
        var best = 0
        var bestd = 0xFFFF
        val count = ds.battleUnitCount()
        for (j in 1 until count) {
            val q = ds.unitAddr(j)
            val qState = ds.u8(q + U_STATE)
            if (ds.u8(q + U_SIDE) == mySide || qState == STATE_PANICKED || qState == STATE_GONE) continue
            val dy = ds.s8(p + U_Y) - ds.s8(q + U_Y)
            val dx = ds.s8(p + U_X) - ds.s8(q + U_X)
            val d = (dy * dy + dx * dx) and 0xFFFF
            if (d < bestd || (d == bestd && ds.u8(q + U_TYPE) == GEN)) {
                best = j
                bestd = d
            }
        }
        if (best == 0) {
            ds.w8(p + U_ORDER1, 0x80)
            return
        }
        val q = ds.unitAddr(best)
        val dx = ds.s8(p + U_X) - ds.s8(q + U_X)
        val dy = ds.s8(p + U_Y) - ds.s8(q + U_Y)
        var ox = (((if (dx > 0) 2 else 0) shl 6) or (((abs(dx) + 1) / 2) and 0xFF)) and 0xFF
        var oy = (((if (dy > 0) 3 else 1) shl 6) or (((abs(dy) + 1) / 2) and 0xFF)) and 0xFF
        if (dy > dx) {
            val tmp = ox
            ox = oy
            oy = tmp
        }
        if ((ox and 0x3F) != 0) {
            ds.w8(p + U_ORDER1, ox)
            val cells = front(ox ushr 6, i)
            for (k in 0 until 2) {
                val c = cells[k]
                if (c != 0 && ds.u8(ds.unitAddr(c) + U_SIDE) == mySide) {
                    ds.w8(p + U_ORDER1, oy)
                }
            }
        } else {
            ds.w8(p + U_ORDER1, oy)
        }
        ds.w16(p + U_TURNING, 0xFFFF)
    }

    /** `ov2:CC7C`: rotates unit [i] toward `order1`'s direction, applying `DS:740A`/`741A` shifts for `ELE`/`GEN`. */
    fun turn(i: Int) {
        val p = ds.unitAddr(i)
        val o = ds.u8(p + U_ORDER1)
        if ((o and 0x3F) == 0) {
            ds.w16(p + U_TURNING, 0)
            return
        }
        remove(i)
        val old = ds.u8(p + U_FACING)
        val newDir = (o ushr 6) and 3
        if (newDir == old) {
            ds.w16(p + U_TURNING, 0)
        } else if (ds.u8(p + U_TYPE) == INF) {
            ds.w16(p + U_TURNING, 0)
            ds.w8(p + U_FACING, newDir)
            setNext(i, IDLE)
        } else {
            val f = if (abs(newDir - old) == 2) (newDir + old) / 2 else newDir
            ds.w8(p + U_FACING, f)
            val pos = ds.u16(p + U_X)
            val t = ds.u8(p + U_TYPE)
            if (t == ELE || t == GEN) {
                ds.w8(p + U_X, ds.u8(p + U_X) + ds.u8(TURN_SHIFT_X + old * 4 + f))
                ds.w8(p + U_Y, ds.u8(p + U_Y) + ds.u8(TURN_SHIFT_Y + old * 4 + f))
            }
            if (blocked(p, i) == 0xFF) {
                ds.w16(p + U_X, pos)
                ds.w8(p + U_FACING, old)
                setNext(i, IDLE)
            } else {
                if (ds.u8(p + U_FACING) == newDir) {
                    ds.w16(p + U_TURNING, 0)
                }
                setNext(i, ((old shl 4) or TURN) and 0xFF)
            }
        }
        place(i)
    }

    /** `ov2:CDC7`: advances unit [i] one cell along `order1`, handling collisions, re-seeking, off-field exit, and `SIDE_MOVED`. */
    fun step(i: Int): Int {
        val p = ds.unitAddr(i)
        val cur = ds.u8(p + U_CMD)
        if (ds.u16(p + U_MEN) == 0 || ds.u8(p + U_STATE) == STATE_GONE || cur == DIE || (cur and 0x0F) == TURN) {
            return 0
        }
        var o = ds.u8(p + U_ORDER1)
        var steps = o and 0x3F
        if (o == 0x80 || steps == 0) {
            if (ds.u8(p + U_STATE) == STATE_RELEASED) {
                seek(i)
                return 0xFFFF
            }
            return 0
        }
        val pos = ds.u16(p + U_X)
        remove(i)
        var d = (o ushr 6) and 3
        when (d) {
            0 -> ds.w8(p + U_X, ds.u8(p + U_X) + 1)
            1 -> ds.w8(p + U_Y, ds.u8(p + U_Y) + 1)
            2 -> ds.w8(p + U_X, ds.u8(p + U_X) - 1)
            else -> ds.w8(p + U_Y, ds.u8(p + U_Y) - 1)
        }
        steps = (steps - 1) and 0xFF
        setNext(i, WALK)
        var moved: Int
        if (ds.u8(p + U_STATE) == STATE_PANICKED && ds.u8(p + U_TYPE) != ELE) {
            if (blockedEnemy(p) == 0xFF) {
                steps = (steps + 1) and 0xFF
                ds.w16(p + U_X, pos)
                setNext(i, IDLE)
                moved = 0
            } else {
                moved = 0xFFFF
            }
        } else if (blocked(p, i) != 0xFF) {
            moved = 0xFFFF
        } else {
            steps = (steps + 1) and 0xFF
            ds.w16(p + U_X, pos)
            val cells = front(ds.u8(p + U_FACING), i)
            val mySide = ds.u8(p + U_SIDE)
            var noEnemy = true
            for (k in 0 until 2) {
                val c = cells[k]
                if (c != 0 && ds.u8(ds.unitAddr(c) + U_SIDE) != mySide) {
                    noEnemy = false
                }
            }
            moved = 0
            setNext(i, IDLE)
            if (noEnemy && ds.u8(p + U_STATE) == STATE_RELEASED) {
                ds.w8(p + U_ORDER1, 0x80)
                seek(i)
                o = ds.u8(p + U_ORDER1)
                d = (o ushr 6) and 3
                steps = o and 0x3F
            }
        }
        if (steps != 0) {
            ds.w8(p + U_ORDER1, ((d shl 6) or steps) and 0xFF)
        } else {
            ds.w16(p + U_TURNING, 0xFFFF)
            if (ds.u8(p + U_STATE) == STATE_RELEASED) {
                seek(i)
                moved = 0xFFFF
            } else {
                ds.w8(p + U_ORDER1, ds.u8(p + U_ORDER2))
                ds.w8(p + U_ORDER2, ds.u8(p + U_ORDER3))
                ds.w8(p + U_ORDER3, 0x80)
            }
        }
        place(i)
        val ny = ds.u8(p + U_Y)
        if (ny == 1 || ny == 0x2C) {
            ds.w8(p + U_STATE, STATE_GONE)
            remove(i)
        }
        ds.w16(SIDE_MOVED + 2 * ds.u8(p + U_SIDE), moved)
        return moved
    }

    /** `ov2:D012`: panicked elephant picks a random or straight 2-step order into `order2`. */
    fun rampage(i: Int, rng: Rng) {
        val p = ds.unitAddr(i)
        if (ds.u16(p + U_MEN) == 0) return
        val f = ds.u8(p + U_FACING)
        remove(i)
        val d = if (rng.next(3) == 0) rng.next(4) else f
        if (d != f) {
            ds.w16(p + U_TURNING, 0xFFFF)
        }
        rampages.add(Triple(tick, i, d != f))
        ds.w8(p + U_ORDER2, ((d shl 6) or 2) and 0xFF)
        place(i)
    }

    /** `ov2:B54C`: tests whether state-1 enemy unit [i] breaks formation into `STATE_RELEASED`. */
    fun aiRelease(tick: Int, i: Int, rng: Rng) {
        if ((tick and 0xFFFF) <= 15) return
        val count = ds.battleUnitCount()
        var n = 0
        for (j in 1 until count) {
            if (ds.u8(ds.unitAddr(j) + U_STATE) != STATE_GONE) n++
        }
        if (n > 13) n = 13
        val row = (RELEASE_THRESH + (((n - 1) and 0xFFFF) and 0xFFFC)) and 0xFFFF
        val p = ds.unitAddr(i)
        if (ds.u8(p + U_STATE) != STATE_ORDERS) return
        val r = rng.next(100)
        val idx = ds.s8(p + U_MORALE) / 25
        val thresh = ds.u8((row + idx) and 0xFFFF)
        val v = (ds.u8(BATTLE_ENEMY + 9) - thresh) and 0xFFFF
        if (v < r) {
            ds.w8(p + U_STATE, STATE_RELEASED)
        }
    }

    // ------------------------------------------------------------------ player commands & tick loop

    /** `ov2:E5B8`: increments `DS:AA4C` when either side has no standing non-general unit; returns true when `> 30`. */
    fun isOver(): Boolean {
        if (!bothSidesStand()) {
            val c = (ds.u8(END_COUNTER) + 1) and 0xFF
            ds.w8(END_COUNTER, c)
            if (c > 30) return true
        }
        return false
    }

    private fun bothSidesStand(): Boolean {
        var romanOk = false
        var enemyOk = false
        val count = ds.battleUnitCount()
        for (i in 1 until count) {
            val p = ds.unitAddr(i)
            if (ds.u16(p + U_MEN) == 0 || ds.u8(p + U_TYPE) == GEN) continue
            val st = ds.u8(p + U_STATE)
            if (st == STATE_PANICKED || st == STATE_GONE) continue
            val side = ds.u8(p + U_SIDE)
            if (side == 0) romanOk = true
            if (side == 1) enemyOk = true
        }
        return romanOk && enemyOk
    }

    /** `Q-LAND-08`: takes the Romans off the field when their retreat is stuck; the end test then ends the battle. */
    private fun endStuckRetreat() {
        if (!retreating) return
        val units = 1 until ds.battleUnitCount()
        val field = units.map { listOf(ds.unitSide(it), ds.unitMen(it), ds.unitX(it), ds.unitY(it), ds.unitState(it)) }
        fun romans(f: List<List<Int>>) = f.filter { it[0] == 0 } to f.sumOf { if (it[0] == 0) 0 else it[1] }
        quietField = if (field == lastField) quietField + 1 else 0
        quietRomans = if (romans(field) == romans(lastField)) quietRomans + 1 else 0
        lastField = field
        if (quietField < STUCK_TICKS && quietRomans < STUCK_TICKS_ENEMY_WALKS || !bothSidesStand()) return
        for (i in units) if (ds.unitSide(i) == 0 && ds.unitState(i) != STATE_GONE) {
            ds.setUnitState(i, STATE_GONE)
            remove(i)
        }
    }

    /** `ov2:CBEE`: encodes a move order byte from [unit] toward target grid cell `(tx, ty)`. */
    fun orderForTarget(unit: Int, tx: Int, ty: Int): Int {
        val p = ds.unitAddr(unit)
        val dx = ds.s8(p + U_X) - (tx and 0xFF)
        val dy = ds.s8(p + U_Y) - (ty and 0xFF)
        val adx = abs(dx)
        val ady = abs(dy)
        val n = maxOf(adx, ady) and 0xFF
        if (n == 0) return 0
        val d = if (ady <= adx) {
            if (adx == dx) 2 else 0
        } else {
            if (ady == dy) 3 else 1
        }
        return ((d shl 6) or n) and 0xFF
    }

    /** `ov2:D491..D4BE`: snapshots `(dir << 6) | (if (steps != 0) 1 else 0)` from [unit]'s `order1`. */
    fun orderByte(unit: Int): Int {
        val o = ds.u8(ds.unitAddr(unit) + U_ORDER1)
        return (o and 0xC0) or (if ((o and 0x3F) != 0) 1 else 0)
    }

    /** Applies a single player command-bar state mutation (`ov2:E13C`). */
    fun applyCommand(cmd: BattleCommand) {
        if (cmd !is BattleCommand.CommitOrder || cmd.moved) {
            // Retreat again: the units may set off now, but the long wait need not start anew.
            quietField = 0
            quietRomans = if (retreating && cmd == BattleCommand.Retreat) minOf(quietRomans, STUCK_TICKS_ENEMY_WALKS - STUCK_TICKS) else 0
            retreating = cmd == BattleCommand.Retreat
        }
        when (cmd) {
            BattleCommand.Melee -> {
                val count = ds.battleUnitCount()
                for (i in 1 until count) {
                    val p = ds.unitAddr(i)
                    if (ds.u8(p + U_SIDE) != 0) continue
                    if (ds.u8(p + U_STATE) == STATE_RELEASED) {
                        ds.w8(p + U_ORDER1, ds.u8(p + U_ORDER1) and 0xC0)
                        ds.w8(p + U_STATE, STATE_ORDERS)
                    }
                    if (ds.u8(p + U_STATE) == STATE_ORDERS) {
                        if (ds.u8(p + U_TYPE) == GEN) {
                            ds.w8(p + U_ORDER1, ds.u8(p + U_ORDER1) and 0xC0)
                        } else {
                            ds.w8(p + U_STATE, STATE_RELEASED)
                            seek(i)
                        }
                    }
                }
            }
            BattleCommand.Retreat -> {
                val count = ds.battleUnitCount()
                for (i in 1 until count) {
                    val p = ds.unitAddr(i)
                    if (ds.u8(p + U_SIDE) != 0 || ds.u8(p + U_STATE) == STATE_GONE) continue
                    if (ds.u8(p + U_STATE) == STATE_RELEASED) {
                        ds.w8(p + U_STATE, STATE_ORDERS)
                    }
                    flee(i)
                }
            }
            is BattleCommand.MoveTarget -> {
                val p = ds.unitAddr(cmd.unit)
                ds.w8(p + U_ORDER1, orderForTarget(cmd.unit, cmd.x, cmd.y))
                ds.w8(p + U_ORDER2, 0x80)
                ds.w8(p + U_ORDER3, 0x80)
            }
            is BattleCommand.ClearOrders -> {
                val p = ds.unitAddr(cmd.unit)
                for (k in 0 until 3) ds.w8(p + U_ORDER1 + k, 0x80)
            }
            is BattleCommand.CommitOrder -> {
                if (cmd.moved) {
                    val p = ds.unitAddr(cmd.unit)
                    ds.w16(p + U_TURNING, 0xFFFF)
                    ds.w8(p + U_STATE, STATE_ORDERS)
                }
            }
            is BattleCommand.ReleaseCohort -> {
                val p = ds.unitAddr(cmd.unit)
                if (ds.u8(p + U_TYPE) == GEN) return
                val hadSteps = (ds.u8(p + U_ORDER1) and 0x3F) != 0
                if (ds.u8(p + U_STATE) == STATE_RELEASED) {
                    ds.w8(p + U_ORDER1, ds.u8(p + U_ORDER1) and 0xC0)
                    ds.w8(p + U_STATE, STATE_ORDERS)
                }
                if (ds.u8(p + U_STATE) != STATE_ORDERS) return
                ds.w8(p + U_STATE, STATE_RELEASED)
                seek(cmd.unit)
                if (hadSteps) {
                    ds.w8(p + U_ORDER2, ds.u8(p + U_ORDER1))
                    ds.w8(p + U_ORDER1, cmd.orderByte)
                }
            }
            is BattleCommand.RunAway -> {
                val p = ds.unitAddr(cmd.unit)
                val hadSteps = (ds.u8(p + U_ORDER1) and 0x3F) != 0
                if (ds.u8(p + U_STATE) == STATE_GONE) return
                if (ds.u8(p + U_STATE) == STATE_RELEASED) {
                    ds.w8(p + U_STATE, STATE_ORDERS)
                }
                flee(cmd.unit)
                if (hadSteps) {
                    ds.w8(p + U_ORDER2, ds.u8(p + U_ORDER1))
                    ds.w8(p + U_ORDER1, cmd.orderByte)
                }
            }
        }
    }

    /** Top half of `ov2:E07D..E128`: clears draw list, snapshots `pending`, steps all units, and applies `casualties`. */
    fun stepUnitsAndCasualties(rng: Rng) {
        clearDrawList(ds)
        val count = ds.battleUnitCount()
        for (i in 1 until count) {
            ds.w16(ds.pendingAddr(i), ds.unitMen(i))
        }
        for (i in 1 until count) {
            val p = ds.unitAddr(i)
            if (ds.u8(p + U_STATE) == STATE_GONE) continue
            if (ds.u8(p + U_FRAME) == 0) {
                if (ds.u16(p + U_TURNING) == 0) {
                    if (step(i) == 0) {
                        melee(i, rng)
                    }
                    if (ds.u8(p + U_STATE) == STATE_PANICKED && ds.u8(p + U_TYPE) == ELE) {
                        rampage(i, rng)
                    }
                } else {
                    turn(i)
                }
                if (ds.u8(p + U_SIDE) == 1) {
                    aiRelease(tick, i, rng)
                }
                advanceCmd(i)
            }
            recordDrawAndAdvanceFrame(i, advance = true)
        }
        casualties(rng)
    }

    /** Bottom half of `ov2:E13F..E199`: updates idle counters, zeroes `SIDE_MOVED`, releases aggressive AI, bumps [tick]. Before that, not in DOS: `Q-LAND-08`. */
    fun finishTickIdleAndAggressive() {
        endStuckRetreat()
        for (s in 0 until 2) {
            if (ds.u16(SIDE_MOVED + 2 * s) == 0) {
                ds.w8(IDLE_TICKS + s, ds.u8(IDLE_TICKS + s) + 1)
            } else {
                ds.w8(IDLE_TICKS + s, 0)
            }
            ds.w16(SIDE_MOVED + 2 * s, 0)
        }
        if (ds.u8(ENEMY_AGGRESSIVE) == 1 && ds.u8(IDLE_TICKS + 1) >= 10) {
            val count = ds.battleUnitCount()
            for (i in 1 until count) {
                val p = ds.unitAddr(i)
                if (ds.u8(p + U_SIDE) == 1 && ds.u8(p + U_STATE) == STATE_ORDERS) {
                    ds.w8(p + U_STATE, STATE_RELEASED)
                }
            }
        }
        tick++
    }

    /** One pass from `ov2:E19C` to the next `ov2:E19C`; returns `true` when the battle is over. */
    fun advanceOneTick(rng: Rng, cmds: List<BattleCommand> = emptyList()): Boolean {
        if (isOver()) return true
        stepUnitsAndCasualties(rng)
        cmds.forEach(::applyCommand)
        finishTickIdleAndAggressive()
        return false
    }

    // ------------------------------------------------------------------ post-battle writeback

    private fun addU32(addr: Int, delta: Int) {
        val cur = ds.u16(addr).toLong() or (ds.u16(addr + 2).toLong() shl 16)
        val total = cur + (delta and 0xFFFF).toLong()
        ds.w16(addr, (total and 0xFFFF).toInt())
        ds.w16(addr + 2, ((total ushr 16) and 0xFFFF).toInt())
    }

    /**
     * `ov2:E21A..E3EC` + `E46D` + `E575..E58A` + `E1B9..E1F3`: writes battle survivors, casualties,
     * legion courage/disband, province manpower, neighbour awe, `BATTLES_WON`, 32-bit career
     * casualties, and enemy record back into DS.
     *
     * Faithful to `Q-LAND-05`: checks `DS:C29A == province` (instead of `enemy == 0xFF`) and
     * omits surviving elephants from `enemySurvivors` / province manpower while including them
     * in `enemyCasualties` and `DS:C2A2`.
     */
    fun writeback(province: Int, legion: Int, enemy: Int): BattleResult {
        var win = false
        var rc = 0
        var ri = 0
        var ec = 0
        var ee = 0
        var ei = 0
        val count = ds.battleUnitCount()
        for (i in 1 until count) {
            val p = ds.unitAddr(i)
            val men = ds.u16(p + U_MEN)
            if (men == 0) continue
            val t = ds.u8(p + U_TYPE)
            val s = ds.u8(p + U_SIDE)
            if (s == 0) {
                val st = ds.u8(p + U_STATE)
                if (st != STATE_PANICKED && st != STATE_GONE && t != GEN) {
                    win = true
                }
                when (t) {
                    CAV -> rc = (rc + men) and 0xFFFF
                    INF -> ri = (ri + men) and 0xFFFF
                }
            }
            if (s == 1) {
                when (t) {
                    CAV -> ec = (ec + men) and 0xFFFF
                    ELE -> ee = (ee + men) and 0xFFFF
                    INF -> ei = (ei + men) and 0xFFFF
                }
            }
        }

        val leg = GameState.LEGIONS + 20 * legion
        val rLost = (ds.u16(leg + 0x06) + ds.u16(leg + 0x08) - ri - rc) and 0xFFFF
        val rLeft = (ri + rc) and 0xFFFF
        ds.w16(leg + 0x08, rc)
        ds.w16(leg + 0x06, ri)

        val eLost = (ds.u8(BATTLE_ENEMY + 8) - ei - ee - ec + ds.u16(BATTLE_ENEMY + 4) + ds.u16(BATTLE_ENEMY + 2)) and 0xFFFF
        val eLeft = (ei + ec) and 0xFFFF
        ds.w16(BATTLE_ENEMY + 2, ec)
        ds.w8(BATTLE_ENEMY + 8, ee)
        ds.w16(BATTLE_ENEMY + 4, ei)

        val provId = province and 0xFFFF
        if (win) {
            ds.w16(BATTLE_ENEMY + 6, 0)
            val c = ds.u8(leg + 0x0B)
            ds.w8(leg + 0x0B, if (c > 0x5E) 0x63 else c + 5)
            if (ds.u16(BATTLE_ENEMY) == provId) {
                val prov = GameState.PROVINCES + 32 * province
                ds.w16(prov + 0x08, eLeft)
                if (ds.u16(prov + 0x0A) < eLeft) {
                    ds.w16(prov + 0x08, ds.u16(prov + 0x0A))
                }
            }
            for (k in 0 until 8) {
                val nb = ds.u8(NEIGHBOURS + 8 * province + k)
                if (nb < GameState.PROVINCE_COUNT) {
                    val aweAddr = GameState.PROVINCES + 32 * nb + 0x11
                    ds.w8(aweAddr, addCapped(ds.s8(aweAddr), 25, 100))
                }
            }
            ds.w16(BATTLES_WON, ds.u16(BATTLES_WON) + 1)
        } else if (rc == 0 && ri == 0) {
            GameState(ds).disbandLegion(legion)
        } else {
            ds.w8(leg + 0x0B, subFloored(ds.u8(leg + 0x0B), 5, 0))
        }

        addU32(CAREER_ROMAN_LOST, rLost)
        addU32(CAREER_ENEMY_LOST, eLost)

        if (ds.u16(BATTLE_ENEMY) != provId) {
            val army = GameState.ARMIES + 14 * enemy + 2
            for (k in 0 until 12) ds.w8(army + k, ds.u8(BATTLE_ENEMY + k))
        } else if (!win) {
            val prov = GameState.PROVINCES + 32 * province
            ds.w16(prov + 0x06, ds.u16(BATTLE_ENEMY + 2))
            ds.w8(prov + 0x10, ds.u8(BATTLE_ENEMY + 8))
            ds.w16(prov + 0x04, ds.u16(BATTLE_ENEMY + 4))
        }

        return BattleResult(
            win = win,
            romanCasualties = rLost,
            enemyCasualties = eLost,
            romanSurvivors = rLeft,
            enemySurvivors = eLeft,
            enemyElephantsLeft = ee,
        )
    }

    /** `ov2:E58E..E5A5`: true when the Roman battle commander fell (state `2`) and [legion] was not disbanded. */
    fun needsCommanderReplacement(legion: Int): Boolean =
        GameState(ds).let { it.commanderState(ds.u8(BATTLE_COMMANDER)) == 2 && it.legionType(legion) != NONE }
}
