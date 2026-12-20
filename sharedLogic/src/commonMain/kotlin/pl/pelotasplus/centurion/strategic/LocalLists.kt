package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.numberLeft
import pl.pelotasplus.centurion.render.numberRight
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.timing.GameScheduler

/** Header lines, "  Select Legion  " / fleet title, "None". */
private const val LEGION_HEADER = 0x1EFA
private const val FLEET_HEADER = 0x1314
private const val SELECT_LEGION = 0x1F5E
private const val SELECT_FLEET = 0x1390
private const val NO_LEGION = 0x139E

/** Boxes: legion has acted (`1D0E`), no legion here can act (`1D32`); fleet likewise (`1348`, `136A`). */
private const val LEGION_ACTED = 0x1D0E
private const val LEGIONS_ACTED = 0x1D32
private const val FLEET_ACTED = 0x1348
private const val FLEETS_ACTED = 0x136A

/** `1B7E` y2 (`1B84`) and count (`1B8C`); `1B4C` rect y2 (`1B52`). */
private const val PICK_MENU_Y2 = PICK_MENU + 6
private const val PICK_MENU_COUNT = PICK_MENU + 0x0E
private const val LIST_Y2 = LIST_RECT + 6

private const val NO_PICK = 0xFF

private fun GameMachine.fontH() = ds.u8(FONT_H)
private fun GameMachine.fontL() = ds.u8(FONT_L)

/**
 * `3CB0`/`2DB2` shared body: [n] (≥ 1) entries of the [here] table as rows across the top in `1B7E`: y0 = title ? H+2+5 : 5; `1B8C = min(n, 3)`;
 * `1B84 = 1B52 = (n+1)(H+2) + y0 + 7`; save (2,0)-(0x13D, that); `5614(1B7E, 2)`; [header] at ([hx], y0); rows.
 */
private fun drawLocalList(
    m: GameMachine, n: Int, title: Int, here: Int, header: Int, hx: Int, row: (Int, Int) -> Unit,
) {
    val ds = m.ds
    val step = m.fontH() + 2
    var y = if (title != 0) step + 5 else 5
    val count = minOf(n, 3)
    ds.w8(PICK_MENU_COUNT, count)
    val bottom = (count + 1) * step + y + 7
    ds.w16(PICK_MENU_Y2, bottom)
    ds.w16(LIST_Y2, bottom)
    m.gfx.saveToBack(2, 0, 0x13D, bottom)
    m.gfx.drawMenu(MenuDesc(ds, PICK_MENU), 2, m.assets)
    ds.w16(TEXT_COLOUR, 0)
    m.gfx.text(ds.cstr(header), hx, y)
    y += step
    for (i in 0 until count) {
        row(ds.u8(here + i), y)
        y += step
    }
}

/**
 * `017f:3CB0(loc, title)`: the legions at [loc] (at most 3) across the top, courage column (`3DB7` mode FFFF).
 * With `1B90` set only the title part runs. Title ≠ 0: strip (7,5)-(0x138,0x0F) in `DS:6346`, title colour 0x0F
 * centred at (0xA0, 5). Then `1B90` = FFFF.
 */
fun localLegionList(m: GameMachine, loc: Int, title: Int) {
    val ds = m.ds
    m.cursor.push(false)
    val n = GameState(ds).countLegions(loc)
    if (n != 0) {
        if (ds.u16(LIST_SHOWN) == 0) {
            drawLocalList(m, n, title, LEGIONS_HERE, LEGION_HEADER, 0x73) { k, y -> legionRow(m, k, y, 0xFFFF) }
        }
        if (title != 0) {
            ds.w16(FILL_COLOUR, ds.u16(PANEL_COLOUR))
            m.gfx.fill(7, 5, 0x138, 0x0F)
            ds.w16(TEXT_COLOUR, 0x0F)
            m.gfx.textCentred(ds.cstr(title), 0xA0, 5)
        }
        ds.w16(LIST_SHOWN, 0xFFFF)
    }
    m.cursor.pop()
}

/** `017f:3F23`: with `1B90` set, back -> screen over `1B4C..1B52`; `1B90` = 0. */
fun restoreListBox(m: GameMachine) {
    val ds = m.ds
    if (ds.u16(LIST_SHOWN) != 0) {
        m.gfx.copyBack(ds.s16(LIST_RECT), ds.s16(LIST_RECT + 2), ds.s16(LIST_RECT + 4), ds.s16(LIST_Y2))
    }
    ds.w16(LIST_SHOWN, 0)
}

/** `3EA3` / `2F5A` body: `1B52 = (H+6)·2 + L`; save and bevel (2,0)-(0x13D, that); [header] at ([hx], 5); [row] at H+L+5. */
private fun moveBox(m: GameMachine, header: Int, hx: Int, row: (Int) -> Unit) {
    val ds = m.ds
    val bottom = (m.fontH() + 6) * 2 + m.fontL()
    ds.w16(LIST_Y2, bottom)
    m.cursor.push(false)
    m.gfx.saveToBack(2, 0, 0x13D, bottom)
    m.gfx.bevel(2, 0, 0x13D, bottom, ds.u16(PANEL_COLOUR))
    ds.w16(TEXT_COLOUR, 0)
    m.gfx.text(ds.cstr(header), hx, 5)
    row(m.fontH() + m.fontL() + 5)
    m.cursor.pop()
}

/** `017f:3EA3(k)`: Move Legion's box, legion [k]'s row in courage mode. `1B90` untouched. */
fun moveLegionBox(m: GameMachine, k: Int) = moveBox(m, LEGION_HEADER, 0x73) { y -> legionRow(m, k, y, 0xFFFF) }

/** `017f:2F5A(f)`: Move Fleet's box, fleet [f]'s row. */
fun moveFleetBox(m: GameMachine, f: Int) = moveBox(m, FLEET_HEADER, 0x50) { y -> fleetRow(m, f, y) }

/**
 * `017f:3BAF(loc, mode)` (`3BAF..3CAD`): a legion at [loc] or 0xFF. [mode] 0 = ready only, FFFF = any. The list
 * stays drawn (`1B90` set) for the caller's [restoreListBox]. No `585B` unlight.
 */
suspend fun GameScheduler.pickLegion(m: GameMachine, loc: Int, mode: Int): Int {
    val ds = m.ds
    val s = GameState(ds)
    var r = 0x0C
    var si = 0
    var n = s.countLegions(loc)
    if (n == 0) return NO_PICK
    n = minOf(n, 3)
    ds.w8(PICK_MENU_COUNT, n)
    m.cursor.push(false)
    if (n > 1 || s.legionStatus(ds.u8(LEGIONS_HERE)) != 0) {
        localLegionList(m, loc, if (ds.u8(READY_LEGIONS) != 0) SELECT_LEGION else 0)
    }
    if (n <= 1 || (ds.u8(READY_LEGIONS) == 0 && mode == 0)) {
        r = ds.u8(LEGIONS_HERE)
        if (s.legionStatus(r) != 0 && mode == 0) {
            messageBox(m, ds.cstr(if (n > 1) LEGIONS_ACTED else LEGION_ACTED))
            r = NO_PICK
        }
    } else {
        val d = MenuDesc(ds, PICK_MENU)
        m.gfx.activateMenu(d, m.assets)
        while (r == 0x0C) {
            si = runMenu(m, d, si)
            if (si == MENU_ESC) {
                r = NO_PICK
            } else if (s.legionStatus(ds.u8(LEGIONS_HERE + si)) != 0 && mode == 0) {
                messageBox(m, ds.cstr(LEGION_ACTED))
            } else {
                r = ds.u8(LEGIONS_HERE + si)
            }
        }
        m.gfx.deactivateMenu(d)
    }
    m.cursor.pop()
    return r
}

/**
 * `017f:2DB2(loc, title)`: as [localLegionList] with fleets, header `1314` at (0x50, y0), rows [fleetRow]. The title
 * is drawn whether `1B90` was set or not, colour 0x0F centred at (0xA0, 5), no strip; title 0 reads `DS:0000`.
 */
fun localFleetList(m: GameMachine, loc: Int, title: Int) {
    val ds = m.ds
    m.cursor.push(false)
    val n = GameState(ds).countFleets(loc)
    if (n != 0) {
        if (ds.u16(LIST_SHOWN) == 0) {
            drawLocalList(m, n, title, FLEETS_HERE, FLEET_HEADER, 0x50) { f, y -> fleetRow(m, f, y) }
        }
        ds.w16(TEXT_COLOUR, 0x0F)
        m.gfx.textCentred(ds.cstr(title), 0xA0, 5)
        ds.w16(LIST_SHOWN, 0xFFFF)
    }
    m.cursor.pop()
}

/**
 * `017f:2E96(f, y)`: name at (0x19, y); ships right-aligned at 0x68, 0xA2, 0xD8; the carried legion's numeral
 * ("None" for FF) centred at 0x100; status centred at 0x127.
 */
fun fleetRow(m: GameMachine, f: Int, y: Int) {
    val ds = m.ds
    val gfx = m.gfx
    val s = GameState(ds)
    ds.w16(TEXT_COLOUR, 0)
    gfx.text(ds.ptrStr(FLEET_NAMES, f), 0x19, y)
    for ((i, x) in listOf(0x68, 0xA2, 0xD8).withIndex()) gfx.numberRight(s.ships(f, i).toLong(), x, y)
    val k = s.fleetLegion(f)
    gfx.textCentred(if (k == 0xFF) ds.cstr(NO_LEGION) else romanNumeral(ds, s.legionNumber(k)), 0x100, y)
    gfx.textCentred(ds.ptrStr(STATUS_NAMES, s.fleetStatus(f)), 0x127, y)
}

/**
 * `017f:2C6F(loc)`: as [pickLegion] mode 0 with fleets; sentinel 3; the menu runs only when n > 1 and some fleet
 * is ready (`A69C`); a picked fleet that has acted shows `1348` and picks again.
 */
suspend fun GameScheduler.pickFleet(m: GameMachine, loc: Int): Int {
    val ds = m.ds
    val s = GameState(ds)
    var r = 3
    var si = 0
    var n = s.countFleets(loc)
    if (n == 0) return NO_PICK
    n = minOf(n, 3)
    ds.w8(PICK_MENU_COUNT, n)
    m.cursor.push(false)
    if (n > 1 || s.fleetStatus(ds.u8(FLEETS_HERE)) != 0) {
        localFleetList(m, loc, if (ds.u8(READY_FLEETS) != 0) SELECT_FLEET else 0)
    }
    if (n <= 1 || ds.u8(READY_FLEETS) == 0) {
        r = ds.u8(FLEETS_HERE)
        if (s.fleetStatus(r) != 0) {
            messageBox(m, ds.cstr(if (n > 1) FLEETS_ACTED else FLEET_ACTED))
            r = NO_PICK
        }
    } else {
        val d = MenuDesc(ds, PICK_MENU)
        m.gfx.activateMenu(d, m.assets)
        while (r == 3) {
            si = runMenu(m, d, si)
            if (si == MENU_ESC) {
                r = NO_PICK
            } else if (s.fleetStatus(ds.u8(FLEETS_HERE + si)) == 0) {
                r = ds.u8(FLEETS_HERE + si)
            } else {
                messageBox(m, ds.cstr(FLEET_ACTED))
            }
        }
        m.gfx.deactivateMenu(d)
    }
    m.cursor.pop()
    return r
}

/**
 * `017f:8AF2(n, x, y, w)`: fill (x, y + yoff(' ')) - (x + w, that + H) in `DS:9AFA`, then [n] left-aligned at
 * (x, y) (`8A9E`). Callers set `9AFA` / `9B69`.
 */
fun numberBox(m: GameMachine, n: Int, x: Int, y: Int, w: Int) {
    val top = y + m.gfx.font().yOffsets[0]
    m.gfx.fill(x, top, x + w, top + m.fontH())
    m.gfx.numberLeft(n.toLong(), x, y)
}

/** `017f:44E5`: `9AFA = [6346]`, `9B69 = 0`, the treasury in (0xD3, 0xA7), width 0x37. */
fun showTalents(m: GameMachine) {
    numberColours(m)
    numberBox(m, GameState(m.ds).treasury, 0xD3, 0xA7, 0x37)
}

/** `017f:4510(v)`: as [showTalents], [v] in (0xE1, 0x80), width 0x18. */
fun showManpower(m: GameMachine, v: Int) {
    numberColours(m)
    numberBox(m, v, 0xE1, 0x80, 0x18)
}

private fun numberColours(m: GameMachine) {
    m.ds.w16(FILL_COLOUR, m.ds.u16(PANEL_COLOUR))
    m.ds.w16(TEXT_COLOUR, 0)
}
