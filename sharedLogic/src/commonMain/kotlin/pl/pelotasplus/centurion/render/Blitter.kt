package pl.pelotasplus.centurion.render

import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture

/** Inclusive clip rectangle (DS:C0DA..C0E0 layout). */
data class IntRect(val x1: Int, val y1: Int, val x2: Int, val y2: Int) {
    fun contains(x: Int, y: Int) = x in x1..x2 && y in y1..y2
}

object Blitter {
    /**
     * Top-left = (xDraw - hotX, yDraw - hotY). Table-mapped pictures skip nibble == key before
     * mapping (017f:8E62 VGA path); raw pictures are opaque CMAP indices (017f:8790 has no key).
     */
    fun draw(fb: Framebuffer, picture: Picture, xDraw: Int, yDraw: Int, tables: PaletteTables, transparent: Boolean = true, clip: IntRect? = null) {
        if (picture.width <= 0 || picture.height <= 0) return
        val left = xDraw.toLong() - picture.hotX
        val top = yDraw.toLong() - picture.hotY
        val xl = maxOf(0, clip?.x1 ?: 0).toLong()
        val xr = minOf(fb.width - 1, clip?.x2 ?: Int.MAX_VALUE).toLong()
        val yt = maxOf(0, clip?.y1 ?: 0).toLong()
        val yb = minOf(fb.height - 1, clip?.y2 ?: Int.MAX_VALUE).toLong()
        val c0 = (xl - left).coerceIn(0L, picture.width.toLong()).toInt()
        val c1 = (xr + 1 - left).coerceIn(0L, picture.width.toLong()).toInt()
        val r0 = (yt - top).coerceIn(0L, picture.height.toLong()).toInt()
        val r1 = (yb + 1 - top).coerceIn(0L, picture.height.toLong()).toInt()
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
