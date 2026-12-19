package pl.pelotasplus.centurion.text

import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.IntRect

/** OVL0 017f:899C/8D56 text blit: set bits in palette_table[tableIndex][colorNibble], clear bits transparent. */
object TextRenderer {
    /** Returns x after the last char's `width + extra`. */
    fun draw(
        fb: Framebuffer, font: Font, text: String, x: Int, y: Int,
        colorNibble: Int, tables: PaletteTables, tableIndex: Int = 0, clip: IntRect? = null,
    ): Int {
        val color = tables.map(tableIndex, colorNibble)
        var cx = x
        var cy = y
        for (ch in text) {
            if (ch == '\n') {
                cx = x
                cy += font.height + font.leading
                continue
            }
            val i = font.glyphIndex(ch)
            if (i < 0) continue
            val w = font.widths[i]
            if (w == 0) { cx += font.extra; continue }
            val top = cy + font.yOffsets[i]
            for (r in 0 until font.height) {
                val bits = font.row(i, r)
                for (c in 0 until minOf(w, font.rowBits)) {
                    if (bits and (1 shl (font.rowBits - 1 - c)) == 0) continue
                    val px = cx + c; val py = top + r
                    if (clip == null || (px in clip.x1..clip.x2 && py in clip.y1..clip.y2)) fb.set(px, py, color)
                }
            }
            cx += w + font.extra
        }
        return cx
    }
}
