package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.input.GameAction

/** Button bitmask (1 = left, 2 = right) -> edges; a press outside the image is dropped, releases always go out. */
class PointerButtons {
    private var down = 0

    fun update(now: Int, inside: Boolean): List<GameAction.PointerButton> {
        val out = ArrayList<GameAction.PointerButton>(2)
        for (b in 0..1) {
            val bit = 1 shl b
            if ((now xor down) and bit == 0) continue
            val pressed = now and bit != 0
            if (!pressed || inside) out += GameAction.PointerButton(b + 1, pressed)
        }
        down = now
        return out
    }

    /** Releases may be missed while paused. */
    fun clear() { down = 0 }
}
