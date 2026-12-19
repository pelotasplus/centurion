package pl.pelotasplus.centurion.text

import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.IntRect

object TextLayout {
    /** 017f:8C58: sum of `width + extra`, stops at NUL or `\n`, skips bytes < 0x20 (and >= 0x80, signed compare). */
    fun measure(font: Font, s: String): Int {
        var w = 0
        for (ch in s) {
            if (ch == '\u0000' || ch == '\n') break
            w += font.advance(ch)
        }
        return w
    }

    /** 017f:8C9F: box (x1, y1, x2, y2) centred on (cx, cy); a leading `\n` is skipped, halves truncate toward 0. */
    fun rect(font: Font, s: String, cx: Int, cy: Int, extraLines: Int, minWidth: Int): IntArray {
        var w = minWidth
        var lines = extraLines
        if (s.isNotEmpty()) {
            var p = 0
            while (true) {
                if (p < s.length && s[p] == '\n') p++
                w = maxOf(w, measure(font, s.substring(p)))
                lines++
                p = s.indexOf('\n', p).takeIf { it >= 0 } ?: break
            }
        }
        val hw = w / 2
        val hh = lines * (font.height + font.leading) / 2
        return intArrayOf(cx - hw, cy - hh, cx + hw, cy + hh)
    }

    /** 017f:8BE4: each line centred on [xCentre], y steps by height + leading. */
    fun drawCentred(
        fb: Framebuffer, font: Font, s: String, xCentre: Int, y: Int,
        colorNibble: Int, tables: PaletteTables, tableIndex: Int, clip: IntRect? = null,
    ) {
        var ly = y
        for (line in s.split('\n')) {
            TextRenderer.draw(fb, font, line, xCentre - (measure(font, line) shr 1), ly, colorNibble, tables, tableIndex, clip)
            ly += font.height + font.leading
        }
    }
}
