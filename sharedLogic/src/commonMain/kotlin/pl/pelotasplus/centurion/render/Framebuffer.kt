package pl.pelotasplus.centurion.render

import pl.pelotasplus.centurion.picture.Palette

/** Indexed 8-bit framebuffer; pixels are CMAP indices. */
class Framebuffer(val width: Int = 320, val height: Int = 200) {
    init {
        require(width > 0 && height > 0) { "framebuffer ${width}x$height must be positive" }
    }

    val pixels = ByteArray(width * height)

    fun clear(color: Byte = 0) = pixels.fill(color)

    fun get(x: Int, y: Int): Int = if (inBounds(x, y)) pixels[y * width + x].toInt() and 0xFF else 0

    fun set(x: Int, y: Int, color: Int) {
        if (inBounds(x, y)) pixels[y * width + x] = color.toByte()
    }

    /** Inclusive rectangle, clipped; inverted rect draws nothing. */
    fun fill(x1: Int, y1: Int, x2: Int, y2: Int, color: Int) {
        if (x1 > x2 || y1 > y2) return
        val l = maxOf(x1, 0)
        val r = minOf(x2, width - 1)
        val t = maxOf(y1, 0)
        val b = minOf(y2, height - 1)
        if (l > r || t > b) return
        for (y in t..b) pixels.fill(color.toByte(), y * width + l, y * width + r + 1)
    }

    private fun inBounds(x: Int, y: Int) = x in 0 until width && y in 0 until height
}

fun Framebuffer.toArgb(palette: Palette): IntArray = IntArray(pixels.size) { palette.argb(pixels[it].toInt() and 0xFF) }
