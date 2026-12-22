package pl.pelotasplus.centurion.render

import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.Display
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.text.Font
import pl.pelotasplus.centurion.text.FontLoader
import pl.pelotasplus.centurion.text.TextLayout
import pl.pelotasplus.centurion.text.TextRenderer
import kotlin.math.abs

/** Original VGA drawing primitives; colours and clip come from DS. */
class Gfx(val ds: DsImage, val display: Display, val tables: PaletteTables) {
    private val fb get() = display.target

    /** Wired by the composition root (GameMachine); null draws without a pointer. */
    var cursor: SoftwareCursor? = null

    fun font(): Font = FontLoader.load(ds, FONT_DS)

    /** Copies the 10-byte font descriptor at [descriptorAddr] into `DS:9B56` ([FONT_DS]) (`ov5:BEF7`, `B3DB`, `BCDF`, `BD2C`, `B655`). */
    fun selectFont(descriptorAddr: Int) {
        ds.bytes.copyInto(ds.bytes, FONT_DS, descriptorAddr, descriptorAddr + 10)
    }

    /** `017f:67B6..67E3`: saves full screen to back when `DS:4F96 == 1 || DS:9B26 == 2`, else copies back to screen. */
    fun saveBackOnVga() {
        if (ds.u16(0x4F96) == 1 || ds.u16(0x9B26) == 2) saveToBack(0, 0, 319, 199)
        else copyBack(0, 0, 319, 199)
    }

    /** `017f:8AF2`: clears `[x .. x + w]` from `y + yOffsets[0]` to `+ DS:9B5C` in `DS:9AFA`, then draws [n] left-aligned. */
    fun numberLeftBox(n: Long, x: Int, y: Int, w: Int) {
        val top = y + font().yOffsets[0]
        fill(x, top, x + w, top + ds.u8(0x9B5C))
        numberLeft(n, x, y)
    }

    /** `017f:8B2C`: clears `[x - w .. x]` from `y + yOffsets[0]` to `+ DS:9B5C` in `DS:9AFA`, then draws [n] right-aligned. */
    fun numberRightBox(n: Long, x: Int, y: Int, w: Int) {
        val top = y + font().yOffsets[0]
        fill(x - w, top, x, top + ds.u8(0x9B5C))
        numberRight(n, x, y)
    }

    /**
     * 017f:7E74, corners inclusive, colour DS:9AFA (high byte 0x40 = XOR). With DS:9B24 != 0 corners are
     * ordered and clipped to DS:C0DA..C0E0; with 0 the original runs unchecked 16-bit counts, the port draws
     * only the in-order part inside the framebuffer.
     */
    fun fill(x1: Int, y1: Int, x2: Int, y2: Int) {
        var l = x1; var t = y1; var r = x2; var b = y2
        if (ds.u16(0x9B24) != 0) {
            if (t > b) { val s = t; t = b; b = s }
            if (l > r) { val s = l; l = r; r = s }
            t = maxOf(t, ds.s16(0xC0DC)); b = minOf(b, ds.s16(0xC0E0))
            l = maxOf(l, ds.s16(0xC0DA)); r = minOf(r, ds.s16(0xC0DE))
        }
        val c = ds.u16(0x9AFA)
        if (c shr 8 != 0x40) return fb.fill(l, t, r, b, c and 0xFF)
        for (y in maxOf(t, 0)..minOf(b, fb.height - 1)) for (x in maxOf(l, 0)..minOf(r, fb.width - 1)) {
            fb.set(x, y, fb.get(x, y) xor (c and 0xFF))
        }
    }

    /** 017f:899C, nibble DS:9B69 & 0x0F, table DS:9B6A & 0x3F. */
    fun text(s: String, x: Int, y: Int): Int = TextRenderer.draw(fb, font(), s, x, y, nibble(), tables, table(), clipRect())

    /** 017f:8BE4. */
    fun textCentred(s: String, xc: Int, y: Int) =
        TextLayout.drawCentred(fb, font(), s, xc, y, nibble(), tables, table(), clipRect())

    /** 017f:8E62. */
    fun sprite(p: Picture, x: Int, y: Int) = Blitter.draw(fb, p, x, y, tables, clip = clipRect())

    /** DS:C0DA..C0E0 while DS:9B24 != 0, else unclipped. */
    fun clipRect(): IntRect? =
        if (ds.u16(0x9B24) == 0) null else IntRect(ds.s16(0xC0DA), ds.s16(0xC0DC), ds.s16(0xC0DE), ds.s16(0xC0E0))

    /**
     * 017f:83BD: offset = row table DS:AAD0[y] + x. DS:AACE (row -1) is 0, so y = -1 reads row 0 (Q-MAP-01);
     * other rows outside 0..199 and offsets outside the buffer read 0.
     */
    fun getPixel(x: Int, y: Int): Int {
        val row = when (y) { -1 -> 0; in 0 until fb.height -> y * fb.width; else -> return 0 }
        val off = row + x
        return if (off in fb.pixels.indices) fb.pixels[off].toInt() and 0xFF else 0
    }

    /** 017f:82DE, clipped by [clipRect]; VGA path exe_code:832A: DS:9AFA high byte 0x40 XORs the low byte, else stores it. */
    fun putPixel(x: Int, y: Int) {
        if (clipRect()?.contains(x, y) == false) return
        val c = ds.u16(0x9AFA)
        fb.set(x, y, if (c shr 8 == 0x40) fb.get(x, y) xor (c and 0xFF) else c and 0xFF)
    }

    /** 017f:67E4. */
    fun targetBack() { display.target = display.back }

    /** 017f:680F. */
    fun targetScreen() { display.target = display.screen }

    /** 017f:6887 (VGA path): copies full back buffer to screen without touching cursor, targeting back. */
    fun presentBack() {
        display.back.pixels.copyInto(display.screen.pixels)
        display.target = display.back
    }

    /**
     * 017f:6837 (VGA path): switches target to screen and restores screen clip (`DS:9AC0..9AC7` -> `DS:C0DA..C0E1`)
     * when `DS:9ABA != 0`, matching `686F..687C` without clobbering uninitialised synthetic DS.
     */
    fun finishBack() {
        display.target = display.screen
        if (ds.u16(0x9ABA) != 0) ds.bytes.copyInto(ds.bytes, 0xC0DA, 0x9AC0, 0x9AC8)
    }

    /** 017f:691B: inclusive screen -> back rectangle, pointer hidden around it. */
    fun saveToBack(x1: Int, y1: Int, x2: Int, y2: Int) {
        cursor?.push(false)
        copyRect(display.screen, display.back, x1, y1, x2, y2)
        cursor?.pop()
    }

    /** 017f:6973: inclusive back -> screen rectangle, pointer hidden around it (1D55(0) / 1D8A). */
    fun copyBack(x1: Int, y1: Int, x2: Int, y2: Int) {
        cursor?.push(false)
        copyRect(display.back, display.screen, x1, y1, x2, y2)
        cursor?.pop()
    }

    private fun copyRect(src: Framebuffer, dst: Framebuffer, x1: Int, y1: Int, x2: Int, y2: Int) {
        val l = maxOf(x1, 0); val r = minOf(x2, dst.width - 1)
        if (l <= r) for (y in maxOf(y1, 0)..minOf(y2, dst.height - 1)) {
            src.pixels.copyInto(dst.pixels, y * dst.width + l, y * src.width + l, y * src.width + r + 1)
        }
    }

    /**
     * 017f:950E with source = destination = the current target (`C0D0`): inclusive (x1, y1)-(x2, y2) to (dx, dy),
     * rows top to bottom. Callers never overlap downward.
     */
    fun copyWithin(x1: Int, y1: Int, x2: Int, y2: Int, dx: Int, dy: Int) {
        val f = fb
        val skip = maxOf(0, -x1, -dx)
        val sx = x1 + skip
        val tx = dx + skip
        val w = minOf(x2 - sx + 1, f.width - sx, f.width - tx)
        if (w <= 0) return
        for (row in 0..y2 - y1) {
            val sy = y1 + row; val ty = dy + row
            if (sy !in 0 until f.height || ty !in 0 until f.height) continue
            f.pixels.copyInto(f.pixels, ty * f.width + tx, sy * f.width + sx, sy * f.width + sx + w)
        }
    }

    /** 017f:32E2: colour 0 one pixel below / right of the rect, colour 8 two pixels. Leaves DS:9AFA = 8. */
    fun dropShadow(x1: Int, y1: Int, x2: Int, y2: Int) {
        for (d in 1..2) {
            color(if (d == 1) 0 else 8)
            hline(x1 + d, y2 + d, x2 + d)
            vline(x2 + d, y1 + d, y2 + d)
        }
    }

    /** 017f:3134; [fill] 0xFFFF = no fill. Leaves DS:9AFA = 0x0F. */
    fun bevel(x1: Int, y1: Int, x2: Int, y2: Int, fill: Int) {
        if (fill and 0xFFFF != 0xFFFF) color(fill).also { fill(x1, y1, x2, y2) }
        color(8)
        vline(x1, y1, y2); vline(x1 + 1, y1 + 1, y2 - 1)
        vline(x2, y1, y2); vline(x2 - 1, y1 + 1, y2 - 1)
        vline(x1 + 3, y1 + 3, y2 - 3); hline(x1 + 3, y2 - 3, x2 - 3)
        vline(x2 - 3, y1 + 3, y2 - 3); hline(x1 + 3, y1 + 3, x2 - 3)
        color(0)
        hline(x1, y2, x2); hline(x1 + 1, y2 - 1, x2 - 1)
        color(0x0F)
        hline(x1, y1, x2); hline(x1 + 1, y1 + 1, x2 - 1)
    }

    /** 017f:3233: bevelled box without the ±3 inner frame; [fill] 0xFFFF = no fill. Leaves DS:9AFA = 0x0F. */
    fun insetBox(x1: Int, y1: Int, x2: Int, y2: Int, fill: Int) {
        if (fill and 0xFFFF != 0xFFFF) color(fill).also { fill(x1, y1, x2, y2) }
        color(8)
        vline(x1, y1, y2); vline(x1 + 1, y1 + 1, y2 - 1)
        vline(x2, y1, y2); vline(x2 - 1, y1 + 1, y2 - 1)
        color(0)
        hline(x1, y2, x2); hline(x1 + 1, y2 - 1, x2 - 1)
        color(0x0F)
        hline(x1, y1, x2); hline(x1 + 1, y1 + 1, x2 - 1)
    }

    /** 017f:979C -> 97B6: endpoint-inclusive Bresenham line via [putPixel] (clipped, XOR `0x40` aware). */
    fun line(x1: Int, y1: Int, x2: Int, y2: Int) = walkLine(x1, y1, x2, y2, ::putPixel)

    /** 017f:30E6: fill (x+4, y+3)-(x+0x92, y+0x71) in DS:6346, then the four MMENU sprites at (x, y). */
    fun carvedFrame(x: Int, y: Int, mmenu: List<Picture>) {
        color(ds.u16(0x6346))
        fill(x + 4, y + 3, x + 0x92, y + 0x71)
        for (k in 0 until 4) sprite(mmenu[k], x, y)
    }

    private fun color(c: Int) = ds.w16(0x9AFA, c)
    private fun nibble() = ds.u8(0x9B69) and 0x0F
    private fun table() = ds.u8(0x9B6A) and 0x3F

    /** 017f:7ECA: one row, clipped like 7E74. */
    fun hline(x1: Int, y: Int, x2: Int) = fill(x1, y, x2, y)

    /** 017f:925C upright: no DS clip in the original. */
    private fun vline(x: Int, y1: Int, y2: Int) {
        val c = ds.u16(0x9AFA) and 0xFF
        for (y in maxOf(minOf(y1, y2), 0)..minOf(maxOf(y1, y2), fb.height - 1)) fb.set(x, y, c)
    }

    companion object {
        const val FONT_DS = 0x9B56
    }
}

/** 017f:8C3A: right edge at [x] (x - 8C58 width), then 899C. */
fun Gfx.textRight(s: String, x: Int, y: Int) = text(s, x - TextLayout.measure(font(), s), y)

/** 017f:8A9E: A022 signed 32-bit ltoa base 10, then 899C. */
fun Gfx.numberLeft(n: Long, x: Int, y: Int) = text(n.toInt().toString(), x, y)

/** 017f:8AC8: A022 ltoa base 10, then 8C3A. */
fun Gfx.numberRight(n: Long, x: Int, y: Int) = textRight(n.toInt().toString(), x, y)

/**
 * `017f:97B6`: Bresenham line walker visiting both `(x1, y1)` and `(x2, y2)`.
 * Strictly `|dx| > |dy|` steps `x`; ties (`|dx| == |dy|`) and steeper lines step `y`.
 */
fun walkLine(x1: Int, y1: Int, x2: Int, y2: Int, emit: (Int, Int) -> Unit) {
    val sx = if (x2 >= x1) 1 else -1
    val sy = if (y2 >= y1) 1 else -1
    val dx = abs(x2 - x1)
    val dy = abs(y2 - y1)
    var x = x1
    var y = y1
    when {
        dx == 0 -> repeat(dy) {
            emit(x, y)
            y += sy
        }
        dy == 0 -> repeat(dx) {
            emit(x, y)
            x += sx
        }
        dx > dy -> {
            var e = 2 * dy - dx
            repeat(dx) {
                emit(x, y)
                x += sx
                if (e < 0) {
                    e += 2 * dy
                } else {
                    y += sy
                    e += 2 * dy - 2 * dx
                }
            }
        }
        else -> {
            var e = 2 * dx - dy
            repeat(dy) {
                emit(x, y)
                y += sy
                if (e < 0) {
                    e += 2 * dx
                } else {
                    x += sx
                    e += 2 * dx - 2 * dy
                }
            }
        }
    }
    emit(x, y)
}
