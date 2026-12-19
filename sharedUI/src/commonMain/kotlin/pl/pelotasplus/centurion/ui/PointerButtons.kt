package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

/**
 * Touch press held back until release (tap = left click) or [HOLD_MILLIS] (long press = right click, its release
 * swallowed); Q-INPUT-03. [rightNext]: the one-shot "Right click" toggle. A press outside the image is dropped.
 */
class TouchPress {
    var rightNext by mutableStateOf(false)
    private var downAt: Long? = null
    private var fired = false

    /** Uptime at which a held press turns into a right click, or null. */
    val dueAt: Long? get() = downAt?.takeIf { !fired }?.plus(HOLD_MILLIS)

    fun press(now: Long, inside: Boolean): List<GameAction.PointerButton> {
        downAt = if (inside) now else null
        fired = false
        return emptyList()
    }

    fun poll(now: Long): List<GameAction.PointerButton> {
        val due = dueAt ?: return emptyList()
        if (now < due) return emptyList()
        fired = true
        return click(2)
    }

    fun release(now: Long): List<GameAction.PointerButton> {
        if (downAt == null) return emptyList()
        val out = if (fired) emptyList() else poll(now).ifEmpty { click(if (rightNext) 2 else 1) }
        downAt = null
        fired = false
        return out
    }

    /** Pause: drop the pending press. */
    fun clear() {
        downAt = null
        fired = false
    }

    private fun click(button: Int): List<GameAction.PointerButton> {
        rightNext = false
        return listOf(GameAction.PointerButton(button, true), GameAction.PointerButton(button, false))
    }

    companion object {
        const val HOLD_MILLIS = 500L
    }
}

/** Q-INPUT-01: a move goes out only when the game pixel changes, so a game warp holds until the user moves. */
class PointerMoves {
    private var last: Pair<Int, Int>? = null

    fun update(at: Pair<Int, Int>?): GameAction.PointerMove? {
        if (at == null || at == last) return null
        last = at
        return GameAction.PointerMove(at.first, at.second)
    }
}
