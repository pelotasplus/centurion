package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.timing.GameScheduler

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

/** `017f:2B40(f)`: moving fleet [f] (Task 11); for now `494A(FF)`. */
@Suppress("UNUSED_PARAMETER")
suspend fun GameScheduler.moveFleet(m: GameMachine, f: Int, hooks: StrategicHooks) {
    redrawMap(m, 0xFF)
}
