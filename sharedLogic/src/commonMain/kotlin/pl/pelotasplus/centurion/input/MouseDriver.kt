package pl.pelotasplus.centurion.input

import pl.pelotasplus.centurion.state.DsImage

/** INT 33h driver as seen by `017f:0632..072D`; host side holds the driver's position and buttons. */
class MouseDriver(private val ds: DsImage) {
    var hostPresent: Boolean = true
    var x = 0; private set
    var y = 0; private set
    /** Bit 0 left, bit 1 right. */
    var buttons = 0; private set
    private val pressCounts = IntArray(3)

    /** Game pixels, clamped to the range in `DS:00BC..00C2` as the driver does. */
    fun hostMove(x: Int, y: Int) {
        this.x = clamp(x, MIN_X, MAX_X)
        this.y = clamp(y, MIN_Y, MAX_Y)
    }

    /** Moves from the current position, including one set by [setPosition]; clamped as [hostMove]. */
    fun hostDelta(dx: Int, dy: Int) = hostMove(x + dx, y + dy)

    /** 0 left, 1 right, 2 middle; others ignored. */
    fun hostButton(button: Int, down: Boolean) {
        if (button !in 0..2) return
        val bit = 1 shl button
        if (down && (buttons and bit) == 0) pressCounts[button] = (pressCounts[button] + 1) and 0xFFFF
        buttons = if (down) buttons or bit else buttons and bit.inv()
    }

    /** `0692` (INT 33h AX=5 + `06D4`): presses of [button] since last call, resetting it to 0. */
    fun pressCount(button: Int): Int {
        if (!present() || button !in 0..2) return 0
        val c = pressCounts[button]
        pressCounts[button] = 0
        ds.w16(BUTTONS, buttons)
        ds.w16(PRESS_COUNT, c)
        return c
    }

    /** `0632`: 0 without a driver, else the AX=0 reset result. */
    fun detect(): Int = if (hostPresent) 0xFFFF else 0

    /** `0644`. */
    fun poll() {
        val present = ds.u16(PRESENT)
        ds.w16(BUTTONS, present)
        if (present == 0) return
        ds.w16(BUTTONS, buttons); ds.w16(POS_X, x); ds.w16(POS_Y, y)
    }

    /** `066A`. */
    fun setPosition(x: Int, y: Int) {
        ds.w16(POS_X, x); ds.w16(POS_Y, y)
        if (present()) hostMove(x, y)
        poll()
    }

    /** `06E4`. */
    fun setRangeX(min: Int, max: Int) {
        ds.w16(MIN_X, min); ds.w16(MAX_X, max)
        if (present()) x = clamp(x, MIN_X, MAX_X)
    }

    /** `0709`. */
    fun setRangeY(min: Int, max: Int) {
        ds.w16(MIN_Y, min); ds.w16(MAX_Y, max)
        if (present()) y = clamp(y, MIN_Y, MAX_Y)
    }

    /** INT 33h AX=7/8 exchange an inverted min/max. */
    private fun clamp(v: Int, minAt: Int, maxAt: Int): Int {
        val a = ds.s16(minAt); val b = ds.s16(maxAt)
        return v.coerceIn(minOf(a, b), maxOf(a, b))
    }

    private fun present() = ds.u16(PRESENT) != 0

    companion object {
        const val BUTTONS = 0xB2
        const val PRESS_COUNT = 0xB4
        const val POS_X = 0xB6
        const val POS_Y = 0xB8
        const val PRESENT = 0xBA
        const val MIN_X = 0xBC
        const val MIN_Y = 0xBE
        const val MAX_X = 0xC0
        const val MAX_Y = 0xC2
    }
}
