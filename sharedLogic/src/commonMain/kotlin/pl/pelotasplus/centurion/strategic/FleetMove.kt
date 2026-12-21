package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.timing.GameScheduler

private const val NONE = 0xFF

/** "Complete Fleet List -- ". */
private const val FLEET_LIST_TITLE = 0x13A3

/**
 * `017f:2FD6` (key F): every fleet alive in one box; waits for a click. h = (`A6A1` + 3)·H + L + 12 in a byte,
 * top = (200 − h) / 2 (`3008..3010`), rows from L + top + 5 + 2H, H apart.
 */
suspend fun GameScheduler.showFleetList(m: GameMachine) {
    val ds = m.ds
    val gfx = m.gfx
    val s = GameState(ds)
    m.cursor.push(false)
    s.countFleets(ds.u8(CURRENT))
    val n = ds.u8(FLEETS_ALIVE)
    if (n != 0) {
        val h = ds.u8(FONT_H)
        val l = ds.u8(FONT_L)
        val boxH = ((n + 3) * h + l + 12) and 0xFF
        val top = (200 - boxH) / 2
        val bottom = top + boxH
        gfx.saveToBack(2, top, 0x13D, bottom)
        gfx.bevel(2, top, 0x13D, bottom, ds.u16(PANEL_COLOUR))
        ds.w16(TEXT_COLOUR, 0x0F)
        gfx.textCentred(ds.cstr(FLEET_LIST_TITLE) + ds.cstr(ds.u16(FOOTER)), 0xA0, top + 5)
        ds.w16(TEXT_COLOUR, 0)
        gfx.text(ds.cstr(FLEET_HEADER), 0x50, (h + 3) * 2 + top)
        var y = l + top + 5 + 2 * h
        for (f in 0 until ROME_FLEETS) {
            if (!s.fleetActive(f)) continue
            y += h
            fleetRow(m, f, y)
        }
        waitClick(m)
        gfx.copyBack(2, top, 0x13D, bottom)
    }
    m.cursor.pop()
}

/** `017f:08C9..08ED`: a left click on sea [loc] whose last fleet is Roman: pick (`2C6F`), `3F23`, `2F5A`, `2B40`. */
suspend fun GameScheduler.fleetClick(m: GameMachine, loc: Int, hooks: StrategicHooks) {
    val f = pickFleet(m, loc)
    restoreListBox(m)
    if (f < ROME_FLEETS) {
        moveFleetBox(m, f)
        moveFleet(m, f, hooks)
    }
}

/**
 * `017f:2B40(f)`: `[bp-4]` = FF; marks (`8E62`, sprite #7 `DS:C0F2`) at the anchor of every neighbour 0x1B ≤ n < FF
 * of `own = +06`; `1CCE`; `35DB` / `359B` until Esc (`2BB8`) or a click: own ends (`2BD1`); land or FF is ignored;
 * a sea neighbour runs [fleetMoveTo] and sets `[bp-4]` = that sea whatever the outcome (Q-MOVE-01, `2C4D`); any
 * other sea keeps waiting. Exit `494A([bp-4])`, `1D8A`.
 */
suspend fun GameScheduler.moveFleet(m: GameMachine, f: Int, hooks: StrategicHooks) {
    val ds = m.ds
    var target = NONE
    val own = GameState(ds).fleetLoc(f)
    m.cursor.push(false)
    val near = neighbours(ds, own)
    for (n in near) {
        if (n >= GameState.PROVINCE_COUNT && n != NONE) {
            anchor(ds, n).let { (x, y) -> m.gfx.sprite(m.assets.init[7], x, y) }
        }
    }
    m.cursor.show()
    var done = false
    while (!done) {
        waitRelease(m)
        if (waitInput(m) == MapEvent.Key) {
            if (ds.u8(KEY) == 0x1B) done = true
            continue
        }
        val loc = locationClick(m, ds.s16(MouseDriver.POS_X), ds.s16(MouseDriver.POS_Y))
        if (loc == own) done = true
        if (loc < GameState.PROVINCE_COUNT || loc == NONE || loc !in near) continue
        fleetMoveTo(m, f, loc, hooks)
        target = loc
        done = true
    }
    redrawMap(m, target)
    m.cursor.pop()
}

/**
 * `017f:2C05..2C49` (model `tools/turn.py fleet_move`): `+08` = 1 (Moved), `1E21`; [meetArmiesAtSea] then
 * [fleetBattles] (`B09E` → `ov5:B0E0`, 1 = all won); both won → `+06` = [sea] and the legion at `+09` (≠ FF) gets
 * `+0C` = [sea], whatever that slot holds (Q-NAVAL-01). False when the fleet stayed.
 */
suspend fun GameScheduler.fleetMoveTo(m: GameMachine, f: Int, sea: Int, hooks: StrategicHooks): Boolean {
    val s = GameState(m.ds)
    s.setFleetStatus(f, 1)
    if (!meetArmiesAtSea(m, sea, f, hooks)) return false
    if (!fleetBattles(m, f, sea, hooks)) return false
    s.setFleetLoc(f, sea)
    val g = s.fleetLegion(f)
    if (g != NONE) s.setLegionLoc(g, sea)
    return true
}

/**
 * `017f:4ADA(f, sea)`: each army 0..10 active (`+08` ≠ 0) at [sea], in slot order: `4BAC(a, sea, 0, 1100[f])` box,
 * `1E21`, `531F(a)` builds the Marauding Fleet, `B0C2(6, f)` (the `seaDuel` hook); a result without bit 2 stops: false.
 */
suspend fun GameScheduler.meetArmiesAtSea(m: GameMachine, sea: Int, f: Int, hooks: StrategicHooks): Boolean {
    val ds = m.ds
    val s = GameState(ds)
    for (a in 0 until ARMY_SLOTS) {
        if (!s.armyActive(a) || s.armyLoc(a) != sea) continue
        messageBox(m, armyBox(m, a, sea, 0, ds.u16(FLEET_NAMES + 2 * f)))
        s.marauders(a, m.rng)
        if (with(hooks) { seaDuel(m, f, GameState.MARAUDERS) } and 2 == 0) return false
    }
    return true
}

/** `ov5:B0E0(f, sea)`: each navy 3..5 alive at [sea]: `ov5:B12A` (the `seaDuel` hook); without bit 2 → false. */
suspend fun GameScheduler.fleetBattles(m: GameMachine, f: Int, sea: Int, hooks: StrategicHooks): Boolean {
    val s = GameState(m.ds)
    for (k in NAVIES) {
        if (s.fleetLoc(k) != sea || !s.fleetActive(k)) continue
        if (with(hooks) { seaDuel(m, f, k) } and 2 == 0) return false
    }
    return true
}
