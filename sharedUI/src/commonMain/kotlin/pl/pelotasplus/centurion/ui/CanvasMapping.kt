package pl.pelotasplus.centurion.ui

import androidx.compose.ui.geometry.Rect
import kotlin.math.floor
import kotlin.math.roundToInt

/** The 4:3 letterbox [GameCanvas] draws into, and host pixels -> game pixels. */
object CanvasMapping {
    /** Whole-pixel image rect inside a [w]x[h] canvas; empty when too small. */
    fun destRect(w: Float, h: Float): Rect {
        val scale = minOf(w / 4f, h / 3f)
        val dw = (4f * scale).roundToInt()
        val dh = (3f * scale).roundToInt()
        if (dw < 1 || dh < 1) return Rect.Zero
        val left = ((w - 4f * scale) / 2f).roundToInt().toFloat()
        val top = ((h - 3f * scale) / 2f).roundToInt().toFloat()
        return Rect(left, top, left + dw, top + dh)
    }

    /** Game pixel under ([px], [py]), or null outside the image. */
    fun toGame(px: Float, py: Float, w: Float, h: Float): Pair<Int, Int>? {
        val r = destRect(w, h)
        if (r.isEmpty || px < r.left || py < r.top || px >= r.right || py >= r.bottom) return null
        val x = floor((px - r.left) * WIDTH / r.width).toInt().coerceAtMost(WIDTH - 1)
        val y = floor((py - r.top) * HEIGHT / r.height).toInt().coerceAtMost(HEIGHT - 1)
        return x to y
    }

    /** As [toGame] with fractions, and over the whole canvas: the bars around the image too. Null when too small. */
    fun toGameFloat(px: Float, py: Float, w: Float, h: Float): Pair<Float, Float>? {
        val r = destRect(w, h)
        if (r.isEmpty) return null
        return (px - r.left) * WIDTH / r.width to (py - r.top) * HEIGHT / r.height
    }

    private const val WIDTH = 320
    private const val HEIGHT = 200
}
