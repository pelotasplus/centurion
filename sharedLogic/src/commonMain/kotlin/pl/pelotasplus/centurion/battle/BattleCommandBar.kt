package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.boot.waitKey
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.BATTLE_COMMANDER
import pl.pelotasplus.centurion.strategic.HELD
import pl.pelotasplus.centurion.strategic.KEY
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.MapEvent
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.romanNumeral
import pl.pelotasplus.centurion.strategic.s8
import pl.pelotasplus.centurion.strategic.strcpy
import pl.pelotasplus.centurion.strategic.toUpper
import pl.pelotasplus.centurion.strategic.waitClick
import pl.pelotasplus.centurion.strategic.waitInput
import pl.pelotasplus.centurion.strategic.waitRelease
import pl.pelotasplus.centurion.timing.GameScheduler

// ov2:D21E..D84D command-bar message string/pointer addresses in OVL0 DGROUP.
private const val RELEASE_PTR = 0x74B6      // u16 ptr -> "Release"
private const val THE_LEGION_PTR = 0x74B8   // u16 ptr -> " The Legion!"
private const val RETREAT_ALL_STR = 0x74D4  // direct cstr "Run Away!\nRun Away!"
private const val RUN_AWAY_STR = 0x74E8     // direct cstr "Run Away!"
private const val SPACE_STR = 0x74F2        // direct cstr " "

private const val NEARBY_COUNT = 12

/**
 * `ov2:D978`: maps command-bar hotkey in `DS:C07F` (`S->0, D->1, M->2, R->3`) or pointer hit against
 * the four `DS:748E` rects (when `PRESENT == 0 || BUTTONS != 0`) to `0..3`, or `4` for battlefield click.
 */
internal fun hitCommandBar(ds: DsImage): Int {
    when (toUpper(ds.u8(KEY))) {
        'S'.code -> return 0
        'D'.code -> return 1
        'M'.code -> return 2
        'R'.code -> return 3
    }
    if (ds.u16(MouseDriver.PRESENT) == 0 || ds.u16(MouseDriver.BUTTONS) != 0) {
        val mx = ds.s16(MouseDriver.POS_X)
        val my = ds.s16(MouseDriver.POS_Y)
        for (k in 0 until 4) {
            val r = BAR_RECTS + 8 * k
            if (mx >= ds.s16(r) && mx <= ds.s16(r + 4) && my >= ds.s16(r + 2) && my <= ds.s16(r + 6)) {
                return k
            }
        }
    }
    return 4
}

/**
 * `ov2:D34F..D370` + `ov2:D2DD`: reads the grid cell at `(gx, gy)`; if `0`, walks the 12 `(dx, dy)`
 * signed-byte offsets at `DS:74BC..74D3`, returning the first value not in `{0, 0xFE, 0xFF}` or the
 * last byte read.
 */
internal fun nearestUnit(ds: DsImage, gx: Int, gy: Int): Int {
    val exact = gridCellSigned(ds, gx, gy)
    return if (exact != 0) exact else searchNearby(ds, gx, gy)
}

/**
 * `ov2:D8AD`: returns `true` iff the Roman commander is alive (`state == 0`) and the squared grid
 * distance from the Roman general to [unitIndex] is `<= voice^2` in unsigned 16-bit arithmetic.
 */
internal fun inVoiceRange(ds: DsImage, unitIndex: Int): Boolean {
    val commander = ds.u8(BATTLE_COMMANDER)
    val cRec = GameState.COMMANDERS + 6 * commander
    if (ds.u8(cRec + 4) != 0) return false
    val gen = ds.u8(ROMAN_GENERAL)
    val dx = (s8(ds.unitX(gen)) - s8(ds.unitX(unitIndex))) and 0xFFFF
    val dy = (s8(ds.unitY(gen)) - s8(ds.unitY(unitIndex))) and 0xFFFF
    val distSq = (dx * dx + dy * dy) and 0xFFFF
    val voice = ds.u8(cRec + 3)
    val voiceSq = (voice * voice) and 0xFFFF
    return distSq <= voiceSq
}

/**
 * `ov2:D0F2..D197`: unconditionally checks left/right mouse press counts (when mouse present) and
 * `keyboard.read()`, and if triggered runs the interactive command bar until Done/Esc/Melee/Retreat.
 * Always hides the cursor before returning (`ov2:D18F`).
 */
internal suspend fun GameScheduler.checkAndRunCommandBar(
    m: GameMachine,
    sim: BattleSim,
    assets: BattleAssets,
) {
    val ds = m.ds
    var triggered = false
    if (ds.u16(MouseDriver.PRESENT) != 0) {
        val p0 = m.mouse.pressCount(0)
        if (p0 != 0) triggered = true
        val p1 = m.mouse.pressCount(1)
        if (p1 != 0) triggered = true
    }
    val k = m.keyboard.read()
    if (k != 0) {
        if (k == 0x20 || k == 0x10 || k == 0x2B || k == 0x0D) triggered = true
        ds.w8(KEY, k)
    }
    if (triggered) {
        m.endHolds() // not in DOS: what is held must be pressed again (Q-INPUT-06)
        ds.w8(HELD, 0) // the arrows' release comes only with the next tick
        m.gfx.finishBack()
        drawField(m.gfx, assets)
        drawMen(m.gfx, assets)
        m.gfx.saveToBack(0, 0, 319, 199)
        while (!commandBarTurn(m, sim)) {
            // Stay in command bar until Done / Esc / Melee / Retreat.
        }
        m.gfx.copyBack(0, 0, 319, 199)
        m.gfx.presentBack()
        m.mouse.pressCount(1)
        m.mouse.pressCount(0)
    }
    m.cursor.hide()
}

/**
 * `ov2:D198..D2DC`: one command-bar interaction turn. Returns `true` when the command bar should close
 * (Done, Esc, Melee, or Retreat) and `false` to remain open (Show All Orders or Select Unit).
 */
internal suspend fun GameScheduler.commandBarTurn(m: GameMachine, sim: BattleSim): Boolean {
    val ds = m.ds
    var done = false
    m.mouse.poll()
    m.gfx.copyBack(0, 0, 319, 199)
    drawCommandBar(m.gfx)
    m.cursor.show()

    var gotInput = false
    while (!gotInput) {
        val ev = waitInput(m)
        if (ev != MapEvent.Key) {
            ds.w8(KEY, 0)
            gotInput = true
        } else {
            if (ds.u8(KEY) == 0x1B) {
                ds.w8(KEY, 0)
                return true
            }
            val up = toUpper(ds.u8(KEY))
            ds.w8(KEY, up)
            if (up == 'M'.code || up == 'R'.code || up == 'D'.code || up == 'S'.code) {
                gotInput = true
            }
        }
        if (!gotInput) nextTick()
    }

    when (hitCommandBar(ds)) {
        0 -> showAllOrders(m)
        1 -> done = true
        2 -> {
            meleeAll(m, sim)
            done = true
        }
        3 -> {
            retreatAll(m, sim)
            done = true
        }
        else -> selectAndOrderUnit(m, sim)
    }
    waitRelease(m)
    return done
}

/**
 * `ov2:D33A..D77B`: resolves the unit under the pointer, inspects enemies or non-editable Roman units,
 * and otherwise edits a Roman unit's orders via mouse drag (`D66A..D6E2`), bar hotkeys/clicks (`D714..D74E`),
 * or the no-mouse 9-tick keypad loop (`D4E2..D669`).
 */
internal suspend fun GameScheduler.selectAndOrderUnit(m: GameMachine, sim: BattleSim) {
    val ds = m.ds
    val (gx, gy) = screenToBattleCell(ds.s16(MouseDriver.POS_X), ds.s16(MouseDriver.POS_Y))
    val unit = nearestUnit(ds, gx, gy)
    if (unit == 0 || unit == 0xFF || unit == WALL) return

    if (ds.unitSide(unit) != 0) {
        drawUnitPanel(m.gfx, unit)
        if (ds.u16(MouseDriver.PRESENT) != 0) {
            waitRelease(m)
        } else {
            ds.w8(KEY, waitKey(m))
        }
        return
    }

    m.gfx.saveToBack(0, 0, 319, 199)
    drawUnitPanel(m.gfx, unit)
    drawUnitOrders(m.gfx, unit)
    val voiced = inVoiceRange(ds, unit)
    waitRelease(m)

    if (ds.unitState(unit) == STATE_PANICKED || !voiced) {
        if (ds.u16(MouseDriver.PRESENT) != 0) {
            waitRelease(m)
        } else {
            ds.w8(KEY, waitKey(m))
        }
        m.gfx.copyBack(0, 0, 319, 199)
        return
    }

    ds.w8(KEY, 0)
    if (ds.u16(MouseDriver.PRESENT) == 0) {
        val ob = sim.orderByte(unit)
        editUnitNoMouse(m, sim, unit, ob)
        return
    }

    // Mouse mode (ov2:D41B..D4DF): wait for Esc, button press, or M/R/D/S hotkey.
    var gotInput = false
    while (!gotInput) {
        val ev = waitInput(m)
        if (ev != MapEvent.Key) {
            ds.w8(KEY, 0)
            gotInput = true
        } else {
            if (ds.u8(KEY) == 0x1B) {
                ds.w8(KEY, 0)
                return
            }
            val up = toUpper(ds.u8(KEY))
            ds.w8(KEY, up)
            if (up == 'M'.code || up == 'R'.code || up == 'D'.code || up == 'S'.code) {
                gotInput = true
            }
        }
        if (!gotInput) nextTick()
    }

    var (tx, ty) = screenToBattleCell(ds.s16(MouseDriver.POS_X), ds.s16(MouseDriver.POS_Y))
    val exact = gridCellSigned(ds, tx, ty)
    val repicked = if (exact == unit) exact else searchNearby(ds, tx, ty)
    val ob = sim.orderByte(unit)

    if (repicked == unit && ds.u8(KEY) == 0) {
        // Drag loop (ov2:D66A..D70D).
        var moved = false
        while (ds.u16(MouseDriver.BUTTONS) != 0) {
            m.mouse.poll()
            m.cursor.move(ds.s16(MouseDriver.POS_X), ds.s16(MouseDriver.POS_Y))
            val (nx, ny) = screenToBattleCell(ds.s16(MouseDriver.POS_X), ds.s16(MouseDriver.POS_Y))
            if (nx != tx || ny != ty) {
                moved = true
                m.gfx.copyBack(0, 0, 319, 199)
                sim.applyCommand(BattleCommand.MoveTarget(unit, nx, ny))
                drawUnitOrders(m.gfx, unit)
                tx = nx
                ty = ny
            }
            nextTick()
        }
        sim.applyCommand(BattleCommand.CommitOrder(unit, moved))
        m.gfx.copyBack(0, 0, 319, 199)
    } else {
        // Hotkey or click off unit (ov2:D714..D74E).
        m.gfx.copyBack(0, 0, 319, 199)
        when (hitCommandBar(ds)) {
            2 -> releaseCohort(m, sim, unit, ob)
            3 -> runAwayUnit(m, sim, unit, ob)
        }
    }
}

/** `ov2:D4E2..D669` → `ov2:D6E4..D70D`: no-mouse 9-tick keypad target editor and commit. */
private suspend fun GameScheduler.editUnitNoMouse(
    m: GameMachine,
    sim: BattleSim,
    unit: Int,
    orderByte: Int,
) {
    val ds = m.ds
    var tx = ds.unitX(unit)
    var ty = ds.unitY(unit)
    var moved = false
    var done = false

    while (!done) {
        var nx = tx
        var ny = ty
        var keyUpper = 0
        var rawKey = 0
        m.timer.mark0()
        while (m.timer.elapsed0() < 9) {
            rawKey = m.keyboard.read()
            if (rawKey != 0) {
                keyUpper = toUpper(rawKey)
            }
            nextTick()
        }

        when (keyUpper) {
            'R'.code -> {
                m.gfx.copyBack(0, 0, 319, 199)
                runAwayUnit(m, sim, unit, orderByte)
                done = true
            }
            0x0D, 0x10, 0x1B, 0x2B -> done = true
            0x20 -> {
                tx = ds.unitX(unit)
                ty = ds.unitY(unit)
                m.gfx.copyBack(0, 0, 319, 199)
                sim.applyCommand(BattleCommand.ClearOrders(unit))
                drawUnitOrders(m.gfx, unit)
            }
            'M'.code -> {
                m.gfx.copyBack(0, 0, 319, 199)
                releaseCohort(m, sim, unit, orderByte)
                done = true
            }
            else -> {
                if (rawKey == 0) {
                    when (ds.u8(HELD)) {
                        1, 5 -> nx = (nx + 1) and 0xFF
                        2, 10 -> nx = (nx - 1) and 0xFF
                        4, 6 -> ny = (ny + 1) and 0xFF
                        8, 9 -> ny = (ny - 1) and 0xFF
                    }
                    if (nx != tx || ny != ty) {
                        moved = true
                        m.gfx.copyBack(0, 0, 319, 199)
                        sim.applyCommand(BattleCommand.MoveTarget(unit, nx, ny))
                        drawUnitOrders(m.gfx, unit)
                        tx = nx
                        ty = ny
                    }
                }
            }
        }
    }

    sim.applyCommand(BattleCommand.CommitOrder(unit, moved))
    m.gfx.copyBack(0, 0, 319, 199)
}

/** `ov2:D9EF..DA34`: saves screen, draws all Roman order paths + voice circle, waits for click, restores screen. */
private suspend fun GameScheduler.showAllOrders(m: GameMachine) {
    m.gfx.saveToBack(0, 0, 319, 199)
    drawAllRomanOrders(m.gfx)
    waitClick(m)
    m.gfx.copyBack(0, 0, 319, 199)
}

/** `ov2:D21E..D297`: displays `"Release The Legion!"` and releases all Roman cohorts. */
private suspend fun GameScheduler.meleeAll(m: GameMachine, sim: BattleSim) {
    val ds = m.ds
    val text = ds.cstr(ds.u16(RELEASE_PTR)) + ds.cstr(ds.u16(THE_LEGION_PTR))
    ds.strcpy(MESSAGE, text)
    messageBox(m, text)
    sim.applyCommand(BattleCommand.Melee)
}

/** `ov2:D299..D2D2`: displays `"Run Away!\nRun Away!"` and orders all Roman units to flee. */
private suspend fun GameScheduler.retreatAll(m: GameMachine, sim: BattleSim) {
    messageBox(m, m.ds.cstr(RETREAT_ALL_STR))
    sim.applyCommand(BattleCommand.Retreat)
}

/** `ov2:D7E8..D8AA`: releases a single non-general Roman cohort; returns early before `messageBox` if `GEN`. */
private suspend fun GameScheduler.releaseCohort(m: GameMachine, sim: BattleSim, unit: Int, orderByte: Int) {
    val ds = m.ds
    if (ds.unitType(unit) == GEN) return
    val text = ds.cstr(ds.u16(RELEASE_PTR)) +
        ds.cstr(ds.u16(COHORT_PTR)) +
        ds.cstr(SPACE_STR) +
        romanNumeral(ds, unit)
    ds.strcpy(MESSAGE, text)
    messageBox(m, text)
    sim.applyCommand(BattleCommand.ReleaseCohort(unit, orderByte))
}

/** `ov2:D77C..D7E5`: displays `"Run Away!"` and orders [unit] to flee. */
private suspend fun GameScheduler.runAwayUnit(m: GameMachine, sim: BattleSim, unit: Int, orderByte: Int) {
    messageBox(m, m.ds.cstr(RUN_AWAY_STR))
    sim.applyCommand(BattleCommand.RunAway(unit, orderByte))
}

private fun gridCellSigned(ds: DsImage, gx: Int, gy: Int): Int {
    val offset = s8(gx) * GRID_STRIDE + s8(gy)
    return ds.u8((ds.battleGridBase() + offset) and 0xFFFF)
}

/** `ov2:D2DD..D337`: walks the 12 signed-byte `(dx, dy)` offsets at `DS:74BC..74D3`. */
private fun searchNearby(ds: DsImage, gx: Int, gy: Int): Int {
    val x0 = s8(gx)
    val y0 = s8(gy)
    val grid = ds.battleGridBase()
    var last = 0
    for (k in 0 until NEARBY_COUNT) {
        val dx = ds.s8(NEARBY_OFFSETS + 2 * k)
        val dy = ds.s8(NEARBY_OFFSETS + 2 * k + 1)
        val addr = (grid + (x0 + dx) * GRID_STRIDE + y0 + dy) and 0xFFFF
        last = ds.u8(addr)
        if (last != 0 && last != 0xFF && last != WALL) return last
    }
    return last
}
