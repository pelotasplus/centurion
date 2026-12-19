package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.boot.BootAssets
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.timing.GameScheduler

/** 0x100 = no pick (`552B` / `5593`); 0xFF = Esc. */
private const val NONE = 0x100
const val MENU_ESC = 0xFF

private const val KEY = 0xC07F
private const val HELD = 0xA2
private const val LAST = 0xA3
private const val COUNTER = 0xA5
private const val PANEL = 0x6346
private const val COLOUR = 0x9AFA
private const val TEXT = 0x9B69

/**
 * An 18-byte menu descriptor at `DS:addr`, read live (the active word is written by `55EA` / `55FF`).
 * Layout as `tools/panel.py` `MENU` / `item_fields`: x1 y1 x2 y2 colour items title (u16), count flag (u8),
 * active (u16); 12-byte items: label (u16), hotkey (u8, upper case), disabled (u8), box x1 y1 x2 y2
 * (panel-relative, inclusive).
 */
class MenuDesc(val ds: DsImage, val addr: Int) {
    val x1 get() = ds.s16(addr)
    val y1 get() = ds.s16(addr + 2)
    val x2 get() = ds.s16(addr + 4)
    val y2 get() = ds.s16(addr + 6)
    val colour get() = ds.u16(addr + 8)
    val items get() = ds.u16(addr + 0x0A)
    val title get() = ds.u16(addr + 0x0C)
    val count get() = ds.u8(addr + 0x0E)
    val flag get() = ds.u8(addr + 0x0F)
    var active: Int
        get() = ds.u16(addr + 0x10)
        set(v) = ds.w16(addr + 0x10, v)

    fun label(i: Int) = ds.cstr(ds.u16(item(i)))
    fun hotkey(i: Int) = ds.u8(item(i) + 2)
    fun disabled(i: Int) = ds.u8(item(i) + 3) != 0
    fun boxX1(i: Int) = ds.s16(item(i) + 4)
    fun boxY1(i: Int) = ds.s16(item(i) + 6)
    fun boxX2(i: Int) = ds.s16(item(i) + 8)
    fun boxY2(i: Int) = ds.s16(item(i) + 0x0A)

    private fun item(i: Int) = items + 12 * i
}

/**
 * `017f:5614(mode, menu)`: mode 2 bevel in `DS:6346`, 1 the carved MMENU frame, else none; each label at
 * (x1 + item.x1 + 11, y1 + item.y1) in the menu colour, 6 when disabled; the marks (`56B6`) while active.
 */
fun Gfx.drawMenu(d: MenuDesc, mode: Int, assets: BootAssets) {
    cursor?.push(false)
    when (mode) {
        2 -> bevel(d.x1, d.y1, d.x2, d.y2, ds.u16(PANEL))
        1 -> carvedFrame(d.x1, d.y1, assets.mmenu)
    }
    for (i in 0 until d.count) {
        ds.w16(TEXT, if (d.disabled(i)) 6 else d.colour)
        text(d.label(i), d.x1 + d.boxX1(i) + 0x0B, d.y1 + d.boxY1(i))
    }
    if (d.active != 0) marks(d, assets)
    cursor?.pop()
}

/** `017f:55EA`: active word = FFFF, then the marks (`56B6`). */
fun Gfx.activateMenu(d: MenuDesc, assets: BootAssets) {
    d.active = 0xFFFF
    marks(d, assets)
}

/** `017f:55FF`: active word = 0, then `57F7`: with the flag the bar strip in `DS:6346`, the title in colour 6. */
fun Gfx.deactivateMenu(d: MenuDesc) {
    d.active = 0
    ds.w16(COLOUR, ds.u16(PANEL))
    if (d.flag != 0) {
        val x = d.x1 + d.boxX1(0)
        fill(x, d.y1 + d.boxY1(0), x + 8, d.y1 + d.boxY2(d.count - 1) - 1)
    }
    ds.w16(TEXT, 6)
    title(d)
}

/** `017f:585B(menu, k, FFFF)`. */
fun Gfx.lightItem(d: MenuDesc, i: Int) = item(d, i, true)

/** `017f:585B(menu, k, 0)`. */
fun Gfx.unlightItem(d: MenuDesc, i: Int) = item(d, i, false)

/**
 * `017f:585B`: k = 0xFF draws nothing. Label in the menu colour (6 disabled), lit 0x0F; without a mouse
 * driver also the 5x3 mark at (x + 2, y + 3), colour 8 lit, else `DS:6346`.
 */
private fun Gfx.item(d: MenuDesc, k: Int, lit: Boolean) {
    if (k == MENU_ESC) return
    cursor?.push(false)
    ds.w16(COLOUR, ds.u16(PANEL))
    ds.w16(TEXT, if (d.disabled(k)) 6 else d.colour)
    if (lit) {
        ds.w16(COLOUR, 8)
        ds.w16(TEXT, 0x0F)
    }
    val x = d.x1 + d.boxX1(k)
    val y = d.y1 + d.boxY1(k)
    text(d.label(k), x + 0x0B, y)
    if (ds.u16(MouseDriver.PRESENT) == 0) fill(x + 2, y + 3, x + 6, y + 5)
    cursor?.pop()
}

/**
 * `017f:56B6` in colour 8. No mouse: INIT sprite 1 (`DS:C1D6`) at each item's (x, top + 1). Mouse, flag 0:
 * a bar per item; mouse, flag set: one bar from item 0's top to the last item's y2 - 1. Bar = columns
 * x + 2, 4, 6 and caps x + 1..x + 7 on both end rows (925C; level/upright, drawn with 7E74). Then the title.
 */
private fun Gfx.marks(d: MenuDesc, assets: BootAssets) {
    ds.w16(COLOUR, 8)
    val mouse = ds.u16(MouseDriver.PRESENT) != 0
    for (i in 0 until d.count) {
        val x = d.x1 + d.boxX1(i)
        val top = d.y1 + d.boxY1(i)
        if (!mouse) sprite(assets.init[1], x, top + 1)
        else if (d.flag == 0) bar(x, top, d.y1 + d.boxY2(i) - 1)
    }
    if (mouse && d.flag != 0) bar(d.x1 + d.boxX1(0), d.y1 + d.boxY1(0), d.y1 + d.boxY2(d.count - 1) - 1)
    ds.w16(TEXT, d.colour xor 0x0F)
    title(d)
}

private fun Gfx.bar(x: Int, top: Int, bottom: Int) {
    for (j in 1..3) fill(x + 2 * j, top, x + 2 * j, bottom)
    fill(x + 1, top, x + 7, top)
    fill(x + 1, bottom, x + 7, bottom)
}

/** Title centred on ((x1 + x2) / 2, y1 + 6) (`8BE4`). */
private fun Gfx.title(d: MenuDesc) = textCentred(ds.cstr(d.title), (d.x1 + d.x2) / 2, d.y1 + 6)

/**
 * `017f:54C8(menu, current)`: the item index or 0xFF (Esc). No item-enabled test anywhere (Q-MENU-01).
 * With a mouse: pointer shown, wait release, then each `359B` event: Left -> [hitTest], Right or Key ->
 * [hotkey] of `DS:C07F` (0 after a click, so a right click picks nothing). The pick is drawn lit; wait
 * release. The original busy-loops on a miss; the port yields one tick per miss. Without a mouse: `5901`.
 */
suspend fun GameScheduler.runMenu(m: GameMachine, d: MenuDesc, current: Int): Int {
    if (m.ds.u16(MouseDriver.PRESENT) == 0) return keyboardMenu(m, d, current)
    m.cursor.push(true)
    waitRelease(m)
    var r: Int
    while (true) {
        r = when (waitInput(m)) {
            MapEvent.Left -> hitTest(m.ds, d)
            else -> hotkey(d, m.ds.u8(KEY))
        }
        if (r != NONE) break
        nextTick()
    }
    m.gfx.lightItem(d, r)
    waitRelease(m)
    m.cursor.pop()
    return r
}

/** `017f:552B`: the pointer (`DS:00B6/B8`) in the menu rect, then the first item box holding it (`8238`, inclusive). */
private fun hitTest(ds: DsImage, d: MenuDesc): Int {
    val x = ds.s16(MouseDriver.POS_X)
    val y = ds.s16(MouseDriver.POS_Y)
    if (x < d.x1 || x > d.x2 || y < d.y1 || y > d.y2) return NONE
    val px = x - d.x1
    val py = y - d.y1
    for (i in 0 until d.count) {
        if (px >= d.boxX1(i) && px <= d.boxX2(i) && py >= d.boxY1(i) && py <= d.boxY2(i)) return i
    }
    return NONE
}

/** `017f:5593`: toupper (`9DDC`; ctype `DS:A435` bit 2 is set for 'a'..'z' only) vs each hotkey; Esc -> 0xFF. */
private fun hotkey(d: MenuDesc, key: Int): Int {
    val k = if (key in 0x61..0x7A) key - 0x20 else key
    for (i in 0 until d.count) if (d.hotkey(i) == k) return i
    return if (k == 0x1B) MENU_ESC else NONE
}

/**
 * `017f:5901`: keyboard cursor. Each pass: with `DS:00A2` held and 10 ticks since mark 0, mark 0 and step
 * (A2 exactly 8 or 2 back, exactly 4 or 1 forward, wrapping), A2 ^= A3 when A5 == 0; then `03AA`:
 * '+', Enter, Insert (0x10), Space return the current item, 0 or an unmatched key keeps going, a hotkey
 * (or Esc) moves the light and returns. One pass per tick.
 */
private suspend fun GameScheduler.keyboardMenu(m: GameMachine, d: MenuDesc, current: Int): Int {
    val ds = m.ds
    val gfx = m.gfx
    var si = current
    gfx.lightItem(d, si)
    while (true) {
        if (ds.u8(HELD) != 0 && m.timer.elapsed0() >= 10) {
            m.timer.mark0()
            gfx.unlightItem(d, si)
            val held = ds.u8(HELD)
            if (held == 8 || held == 2) {
                if (si == 0) si = d.count
                si--
            }
            if (held == 4 || held == 1) {
                si++
                if (si == d.count) si = 0
            }
            gfx.lightItem(d, si)
            if (ds.u8(COUNTER) == 0) ds.w8(HELD, ds.u8(HELD) xor ds.u8(LAST))
        }
        when (val key = m.keyboard.read()) {
            0x2B, 0x0D, 0x10, 0x20 -> return si
            0 -> {}
            else -> {
                val r = hotkey(d, key)
                if (r != NONE) {
                    gfx.unlightItem(d, si)
                    gfx.lightItem(d, r)
                    return r
                }
            }
        }
        nextTick()
    }
}
