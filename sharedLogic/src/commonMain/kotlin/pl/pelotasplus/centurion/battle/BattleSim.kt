package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.BATTLES_FOUGHT
import pl.pelotasplus.centurion.strategic.BATTLE_COMMANDER
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY
import pl.pelotasplus.centurion.strategic.LEVELS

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

    /** `ov2:C153`: sizes cohorts by difficulty, zeroes unit/pending buffers, and builds all units. */
    fun buildRoster(legion: Int, unitsAddr: Int = HEAP_UNITS, pendingAddr: Int = HEAP_PENDING) {
        val leg = GameState.LEGIONS + 20 * legion
        val legInf = ds.u16(leg + 0x06)
        val legCav = ds.u16(leg + 0x08)
        val q = ((legInf + 11) and 0xFFFF) / 12
        val cmin = ds.u16(COHORT_MIN + 2 * ds.u8(LEVELS))
        val cohort = minOf(maxOf(q, cmin), 500)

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
}
