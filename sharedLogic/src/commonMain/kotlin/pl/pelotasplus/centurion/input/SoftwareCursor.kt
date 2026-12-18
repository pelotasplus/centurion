package pl.pelotasplus.centurion.input

import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage

/**
 * The game's own pointer (`017f:1BE6..1DFF`), drawn on the current target (`DS:C0D0`) like the original.
 * Save-under is 24x16 (`1C7F` on VGA: `DS:A696 = 0x18`, `A698 = 0x10`), positioned at the hot-spot corner
 * of the current sprite. The original clips only the restore (right/bottom); the port clips both to the screen.
 * Attaches itself to [gfx] so `copyBack` hides the pointer around the copy (`017f:6973`).
 */
class SoftwareCursor(private val ds: DsImage, private val gfx: Gfx) {
    private var sprite: Picture? = null
    private val saved = ByteArray(SAVE_W * SAVE_H)

    init {
        gfx.cursor = this
    }

    val visible get() = ds.u16(VISIBLE) != 0

    /** `1DF5`. */
    fun setSprite(p: Picture, handle: Int) {
        sprite = p
        ds.w16(HANDLE, handle)
    }

    /** `1CCE`. */
    fun show() {
        if (visible) return
        saveAndDraw()
    }

    /** `1D19`. */
    fun hide() {
        if (!visible) return
        restore()
        ds.w16(VISIBLE, 0)
    }

    /** `1D55`: push the visibility byte (ceiling 0x1E), then show (true), hide (false) or keep (null). */
    fun push(show: Boolean?) {
        val depth = ds.u8(DEPTH)
        if (depth >= STACK_SIZE) return
        ds.w8(STACK + depth, ds.u8(VISIBLE))
        ds.w8(DEPTH, depth + 1)
        when (show) {
            true -> show()
            false -> hide()
            null -> {}
        }
    }

    /** `1D8A`. */
    fun pop() {
        val depth = ds.u8(DEPTH)
        if (depth == 0) return
        ds.w8(DEPTH, depth - 1)
        if (visible) hide()
        val flag = ds.s8(STACK + depth - 1)
        ds.w16(VISIBLE, flag)
        if (flag != 0) saveAndDraw()
    }

    /** `1BE6`: ignored while hidden (Q-BOOT-11) or unchanged. */
    fun move(x: Int, y: Int) {
        if (!visible) return
        if (ds.u16(X) == (x and 0xFFFF) && ds.u16(Y) == (y and 0xFFFF)) return
        restore()
        ds.w16(X, x); ds.w16(Y, y)
        saveAndDraw()
    }

    private fun saveAndDraw() {
        val fb = gfx.display.target
        val l = left(); val t = top()
        for (r in 0 until SAVE_H) for (c in 0 until SAVE_W) saved[r * SAVE_W + c] = fb.get(l + c, t + r).toByte()
        sprite?.let { gfx.sprite(it, ds.s16(X), ds.s16(Y)) }
        ds.w16(VISIBLE, 0xFFFF)
    }

    private fun restore() {
        val fb = gfx.display.target
        val l = left(); val t = top()
        for (r in 0 until SAVE_H) for (c in 0 until SAVE_W) fb.set(l + c, t + r, saved[r * SAVE_W + c].toInt())
    }

    private fun left() = ds.s16(X) - (sprite?.hotX ?: 0)
    private fun top() = ds.s16(Y) - (sprite?.hotY ?: 0)

    companion object {
        const val X = 0x680
        const val Y = 0x682
        const val HANDLE = 0x684
        const val VISIBLE = 0x686
        const val DEPTH = 0x68A
        const val STACK = 0xA674
        const val STACK_SIZE = 0x1E
        const val SAVE_W = 24
        const val SAVE_H = 16
    }
}
