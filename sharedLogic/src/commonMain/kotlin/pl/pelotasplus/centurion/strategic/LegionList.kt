package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.numberRight
import pl.pelotasplus.centurion.render.textRight
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.timing.GameScheduler

/** Font height and leading. */
private const val FONT_H = 0x9B5C
private const val FONT_L = 0x9B5D

/** `3F44` output: active legions. */
private const val ACTIVE_LEGIONS = 0xA6AE

/** Current location. */
private const val CURRENT = 0xC080

/** "Complete Legion List -- ", the header line, and `3E40` (footer pointer). */
private const val LEGION_LIST_TITLE = 0x1F70
private const val LEGION_LIST_HEADER = 0x1ECC
private const val FOOTER = 0x3E40

/** Name tables: legion types, statuses, fleets, provinces, courage words. */
private const val TYPE_NAMES = 0x1C64
private const val STATUS_NAMES = 0x1B54
private const val FLEET_NAMES = 0x1100
private const val PLACE_NAMES = 0x5222
private const val COURAGE_NAMES = 0x7486

/** `017f:4280` (key L): every legion with a type in one box; waits for a click. */
suspend fun GameScheduler.showLegionList(m: GameMachine) {
    val ds = m.ds
    val gfx = m.gfx
    m.cursor.push(false)
    GameState(ds).countLegions(ds.u8(CURRENT))
    val n = ds.u8(ACTIVE_LEGIONS)
    if (n != 0) {
        val h = ds.u8(FONT_H)
        val l = ds.u8(FONT_L)
        val boxH = ((n + 3) * h + l + 12) and 0xFF
        val top = (200 - boxH) / 2
        val bottom = top + boxH
        gfx.saveToBack(2, top, 0x13D, bottom)
        gfx.bevel(2, top, 0x13D, bottom, ds.u16(0x6346))
        ds.w16(0x9B69, 0x0F)
        gfx.textCentred(ds.cstr(LEGION_LIST_TITLE) + ds.cstr(ds.u16(FOOTER)), 0xA0, top + 5)
        ds.w16(0x9B69, 0)
        gfx.text(ds.cstr(LEGION_LIST_HEADER), 0x73, (h + 3) * 2 + top)
        var y = l + top + 5 + 2 * h
        for (k in 0 until 12) {
            if (GameState(ds).legionType(k) == 0xFF) continue
            y += h
            legionRow(m, k, y, 0)
        }
        waitClick(m)
        gfx.copyBack(2, top, 0x13D, bottom)
    }
    m.cursor.pop()
}

/** `017f:3DB7`: legion [k]'s row at [y]; [mode] 0 shows where it stands, else its courage (Q-PANEL-02). */
fun legionRow(m: GameMachine, k: Int, y: Int, mode: Int) {
    val ds = m.ds
    val gfx = m.gfx
    val s = GameState(ds)
    ds.w16(0x9B69, 0)
    val x0 = if (mode == 0) 25 else 35
    gfx.textRight(romanNumeral(ds, s.legionNumber(k)), x0, y)
    gfx.text(s.legionName(k), x0 + 2, y)
    gfx.text(ds.ptrStr(TYPE_NAMES, s.legionType(k)), 0x4D, y)
    gfx.numberRight(s.infantry(k).toLong(), 0x90, y)
    gfx.numberRight(s.cavalry(k).toLong(), 0xBC, y)
    val where = when {
        mode != 0 -> ds.ptrStr(COURAGE_NAMES, s.legionCourage(k) / 25)
        s.legionFleet(k) == 0xFF -> ds.ptrStr(PLACE_NAMES, s.legionLoc(k))
        else -> ds.ptrStr(FLEET_NAMES, s.legionFleet(k))
    }
    gfx.textCentred(where, 0xEC, y)
    gfx.textCentred(ds.ptrStr(STATUS_NAMES, s.legionStatus(k)), 0x124, y)
}
