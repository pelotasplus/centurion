package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.timing.GameScheduler

private const val NONE = 0xFF

/** `017f:08EF..0919`, MAIN's right click on [loc]: `3BAF(loc, 0)`, `3F23`; a legion -> `3EA3(k)`, `382A(k)`. */
suspend fun GameScheduler.localLegionMove(m: GameMachine, loc: Int, hooks: StrategicHooks) {
    val k = pickLegion(m, loc, 0)
    restoreListBox(m)
    if (k < LEGION_SLOTS) {
        moveLegionBox(m, k)
        moveLegion(m, k, hooks)
    }
}

/**
 * `017f:382A..3A2F`, move legion [k] from `own = +0C`. Marks (`8E62`, sprite #3 `DS:C10C`): every neighbour < 0x1B
 * at its anchor; from land, each neighbour's first Roman fleet (`1114..1138`) there with `+08` ≠ FF and `+09` = FF
 * is its boarding fleet, marked at anchor − (3, 4). Then `1CCE` and `35DB` / `359B` until Esc (`38FB`) or a click:
 * own location ends (`3913`); each neighbour index matching the click runs boarding (Task 9) and, for land
 * (`397E`), the move body `3987..3A19`; sea without boarding keeps waiting. Exit `494A([bp-4])`, `1D8A`.
 */
suspend fun GameScheduler.moveLegion(m: GameMachine, k: Int, hooks: StrategicHooks) {
    val ds = m.ds
    val s = GameState(ds)
    var target = NONE
    val own = s.legionLoc(k)
    val boarding = IntArray(8) { NONE }
    m.cursor.push(false)
    val near = neighbours(ds, own)
    for ((i, n) in near.withIndex()) {
        if (n < GameState.PROVINCE_COUNT) mark(m, n, 0, 0)
        if (own < GameState.PROVINCE_COUNT) {
            val f = (0 until ROME_FLEETS).firstOrNull {
                s.fleetLoc(it) == n && s.fleetActive(it) && s.fleetLegion(it) == NONE
            }
            if (f != null) {
                boarding[i] = f
                mark(m, n, 3, 4)
            }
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
        for (i in 0 until 8) {
            if (near[i] != loc) continue
            // 393D..397B: boarding the fleet at boarding[i] (3AE4) is Task 9.
            if (loc >= GameState.PROVINCE_COUNT) continue
            s.setLegionStatus(k, 1)
            m.music.stop()
            // 4B3F (armies at loc; true without any) is Task 8.
            val entered = if (s.provinceStatus(loc) == 0) {
                0 // 5F82 (revolt / parley) is Task 8; parley's default 0 keeps the legion here.
            } else {
                0xFFFF
            }
            if (entered != 0) {
                s.setLegionLoc(k, loc)
                target = loc
                if (own >= GameState.PROVINCE_COUNT) {
                    s.setFleetLegion(s.legionFleet(k), NONE)
                    s.setLegionFleet(k, NONE)
                }
            }
            done = true
        }
    }
    redrawMap(m, target)
    m.cursor.pop()
}

/** `8E62(C10C, anchor(loc) − (dx, dy))`. */
private fun mark(m: GameMachine, loc: Int, dx: Int, dy: Int) =
    anchor(m.ds, loc).let { (x, y) -> m.gfx.sprite(m.assets.init[3], x - dx, y - dy) }
