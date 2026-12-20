package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.numberRight
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.timing.GameScheduler

/** Font height and leading. */
private const val FONT_H = 0x9B5C
private const val FONT_L = 0x9B5D

/** "Province List", the four heads `{ptr, x}`, the list order, `3E40` (footer pointer). */
private const val TITLE = 0x56EF
private const val HEADS = 0x57A2
private const val HEADS_END = 0x57B2
private const val ORDER = 0x5718
private const val FOOTER = 0x3E40

/** Name tables: provinces, statuses, mood words. */
private const val PLACE_NAMES = 0x5222
private const val STATUS_NAMES = 0x57B2
private const val MOOD_NAMES = 0x5734

private const val PAGE = 14

/** `017f:69CC` (key P): owned provinces (status >= 1) in `DS:5718` order, 14 a page; a click per page. */
suspend fun GameScheduler.showProvinceList(m: GameMachine) {
    val ds = m.ds
    val gfx = m.gfx
    val s = GameState(ds)
    val owned = { p: Int -> s.provinceStatus(p) >= 1 }
    val count = (0 until GameState.PROVINCE_COUNT).count(owned)
    if (count == 0) return
    val shown = minOf(count, PAGE)
    val more = count > PAGE
    val h = ds.u8(FONT_H)
    val hl = h + ds.u8(FONT_L)
    val boxH = shown * h + 3 * (hl + 4)
    val top = 0x5A - boxH / 2
    val bottom = top + boxH
    m.cursor.push(false)
    gfx.saveToBack(0x18, top, 0x127, bottom)
    gfx.bevel(0x18, top, 0x127, bottom, ds.u16(0x6346))
    ds.w16(0x9B69, 0x0F)
    gfx.textCentred(ds.cstr(TITLE), 0xA0, top + 6)
    val footerY = bottom - (hl + 2)
    gfx.textCentred(ds.cstr(ds.u16(FOOTER)), 0xA0, footerY)
    ds.w16(0x9B69, 0)
    for (at in HEADS until HEADS_END step 4) gfx.text(ds.cstr(ds.u16(at)), ds.u16(at + 2), hl + top + 6)
    val firstRow = (hl + 3) * 2 + top
    var y = firstRow
    var rows = 0
    var i = 0
    while (i < GameState.PROVINCE_COUNT) {
        val p = ds.u8(ORDER + i)
        if (owned(p)) {
            provinceRow(m, p, y)
            y += h
            if (++rows >= shown) break
        }
        i++
    }
    waitClick(m)
    if (more) {
        ds.w16(0x9AFA, ds.u16(0x6346))
        gfx.fill(0x1E, firstRow, 0x121, footerY)
        y = firstRow
        for (j in i + 1 until GameState.PROVINCE_COUNT) {
            val p = ds.u8(ORDER + j)
            if (!owned(p)) continue
            provinceRow(m, p, y)
            y += h
        }
        waitClick(m)
    }
    gfx.copyBack(0x18, top, 0x127, footerY + hl + 2)
    m.cursor.pop()
}

/** `017f:6BA2`: province [p]'s row at [y]: name, status, mood word, manpower and last tax right-aligned. */
fun provinceRow(m: GameMachine, p: Int, y: Int) {
    val ds = m.ds
    val gfx = m.gfx
    val s = GameState(ds)
    gfx.text(ds.ptrStr(PLACE_NAMES, p), 0x1E, y)
    gfx.text(ds.ptrStr(STATUS_NAMES, s.provinceStatus(p)), 0x60, y)
    gfx.text(ds.ptrStr(MOOD_NAMES, s.mood(p)), 0x8E, y)
    gfx.numberRight(s.manpower(p).toLong(), 0xE2, y)
    gfx.numberRight(s.lastTax(p).toLong(), 0x119, y)
}
