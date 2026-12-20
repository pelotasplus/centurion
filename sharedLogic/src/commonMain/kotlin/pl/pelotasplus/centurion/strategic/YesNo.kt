package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.text.TextLayout
import pl.pelotasplus.centurion.timing.GameScheduler

// The yes/no menu; items Yes `DS:3E42`, No `3E4E`.
private const val BOX = 0x3E5A
private const val YES = 0x3E42
private const val NO = 0x3E4E

/**
 * `017f:5C20(text)`: [text] laid out round (0x9F, 0x63) with one extra line, at least 0x4A wide, grown by 7
 * into `DS:3E5A`; m = (x2 - x1) / 2, h = y2 - y1: Yes at x m - 0x1E..m - 2, No at m + 6..m + 0x1E, rows
 * h - 0x10..h - 6. Region saved, menu mode 2, text in 0x0F, `54C8(menu, 1)`, region restored. True for Yes.
 */
suspend fun GameScheduler.yesNo(m: GameMachine, text: String): Boolean {
    val ds = m.ds
    val gfx = m.gfx
    m.cursor.push(false)
    val r = TextLayout.rect(gfx.font(), text, 0x9F, 0x63, 1, 0x4A)
    val x1 = r[0] - 7; val y1 = r[1] - 7; val x2 = r[2] + 7; val y2 = r[3] + 7
    for ((i, v) in listOf(x1, y1, x2, y2).withIndex()) ds.w16(BOX + 2 * i, v)
    val mid = (x2 - x1) / 2
    val h = y2 - y1
    for ((item, xa, xb) in listOf(Triple(YES, mid - 0x1E, mid - 2), Triple(NO, mid + 6, mid + 0x1E))) {
        ds.w16(item + 4, xa)
        ds.w16(item + 6, h - 0x10)
        ds.w16(item + 8, xb)
        ds.w16(item + 0x0A, h - 6)
    }
    val d = MenuDesc(ds, BOX)
    gfx.saveToBack(x1, y1, x2, y2)
    gfx.drawMenu(d, 2, m.assets)
    ds.w16(TEXT_COLOUR, 0x0F)
    gfx.textCentred(text, (x1 + x2) / 2, y1 + 7)
    val pick = runMenu(m, d, 1)
    gfx.copyBack(x1, y1, x2, y2)
    m.cursor.pop()
    return pick == 0
}
