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

/** Original VGA drawing primitives; colours and clip come from DS. */
class Gfx(val ds: DsImage, val display: Display, val tables: PaletteTables) {
    private val fb get() = display.target

    /** Wired by the composition root (GameMachine); null draws without a pointer. */
    var cursor: SoftwareCursor? = null

    fun font(): Font = FontLoader.load(ds, FONT_DS)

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
    fun text(s: String, x: Int, y: Int): Int = TextRenderer.draw(fb, font(), s, x, y, nibble(), tables, table())

    /** 017f:8BE4. */
    fun textCentred(s: String, xc: Int, y: Int) = TextLayout.drawCentred(fb, font(), s, xc, y, nibble(), tables, table())

    /** 017f:8E62. */
    fun sprite(p: Picture, x: Int, y: Int) = Blitter.draw(fb, p, x, y, tables)

    /** 017f:6973: inclusive back -> screen rectangle, pointer hidden around it (1D55(0) / 1D8A). */
    fun copyBack(x1: Int, y1: Int, x2: Int, y2: Int) {
        cursor?.push(false)
        val src = display.back
        val dst = display.screen
        val l = maxOf(x1, 0); val r = minOf(x2, dst.width - 1)
        if (l <= r) for (y in maxOf(y1, 0)..minOf(y2, dst.height - 1)) {
            src.pixels.copyInto(dst.pixels, y * dst.width + l, y * src.width + l, y * src.width + r + 1)
        }
        cursor?.pop()
    }

    /** 017f:3134; [fill] 0xFFFF = no fill. Leaves DS:9AFA = 0x0F. */
    fun bevel(x1: Int, y1: Int, x2: Int, y2: Int, fill: Int) {
        if (fill != 0xFFFF) color(fill).also { fill(x1, y1, x2, y2) }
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
    private fun hline(x1: Int, y: Int, x2: Int) = fill(x1, y, x2, y)

    /** 017f:925C upright: no DS clip in the original. */
    private fun vline(x: Int, y1: Int, y2: Int) {
        val c = ds.u16(0x9AFA) and 0xFF
        for (y in maxOf(minOf(y1, y2), 0)..minOf(maxOf(y1, y2), fb.height - 1)) fb.set(x, y, c)
    }

    companion object {
        const val FONT_DS = 0x9B56
    }
}
