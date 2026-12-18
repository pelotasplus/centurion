package pl.pelotasplus.centurion.render

import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture

object Blitter {
    /**
     * Top-left = (xDraw - hotX, yDraw - hotY). Table-mapped pictures skip nibble == key before
     * mapping (017f:8E62 VGA path); raw pictures are opaque CMAP indices (017f:8790 has no key).
     */
    fun draw(fb: Framebuffer, picture: Picture, xDraw: Int, yDraw: Int, tables: PaletteTables, transparent: Boolean = true) {
        if (picture.width <= 0 || picture.height <= 0) return
        val left = xDraw.toLong() - picture.hotX
        val top = yDraw.toLong() - picture.hotY
        val c0 = (-left).coerceIn(0L, picture.width.toLong()).toInt()
        val c1 = (fb.width - left).coerceIn(0L, picture.width.toLong()).toInt()
        val r0 = (-top).coerceIn(0L, picture.height.toLong()).toInt()
        val r1 = (fb.height - top).coerceIn(0L, picture.height.toLong()).toInt()
        if (c0 >= c1 || r0 >= r1) return
        val skipKey = transparent && picture.usesPaletteTable
        for (r in r0 until r1) {
            val src = r * picture.width
            val dst = (top + r).toInt() * fb.width + left.toInt()
            for (c in c0 until c1) {
                val v = picture.pixels[src + c].toInt() and 0xFF
                if (skipKey && v == picture.key) continue
                fb.pixels[dst + c] = (if (picture.usesPaletteTable) tables.map(picture.tableIndex, v) else v).toByte()
            }
        }
    }
}
