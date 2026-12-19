package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.text.TextLayout
import pl.pelotasplus.centurion.timing.GameScheduler

/** `DS:3E40`: "Click to continue" (`3E2E`), or "Hit any key to continue" (`3E16`) without a mouse. */
private const val FOOTER = 0x3E40

/**
 * `017f:59D4`: [text] (null = NULL pointer, the only early return; "" still shows the box) centred on (0x9F, 0x63)
 * with the footer line, grown by 7, bevelled in `DS:6346`; waits for a click and restores the saved rect.
 */
suspend fun GameScheduler.messageBox(m: GameMachine, text: String?) {
    if (text == null) return
    val ds = m.ds
    val gfx = m.gfx
    m.cursor.push(false)
    val footer = ds.cstr(ds.u16(FOOTER))
    val font = gfx.font()
    val r = TextLayout.rect(font, text, 0x9F, 0x63, 1, TextLayout.measure(font, footer))
    val x1 = r[0] - 7; val y1 = r[1] - 7; val x2 = r[2] + 7; val y2 = r[3] + 7
    gfx.saveToBack(x1, y1, x2, y2)
    gfx.bevel(x1, y1, x2, y2, ds.u16(0x6346))
    ds.w16(0x9B69, 0)
    gfx.textCentred(text, (x1 + x2) / 2, y1 + 7)
    ds.w16(0x9B69, 0x0F)
    gfx.textCentred(footer, 0x9F, y2 - 15)
    waitClick(m)
    gfx.copyBack(x1, y1, x2, y2)
    m.cursor.pop()
}
