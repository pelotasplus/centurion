package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext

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

    /** Takes [now] as already known: what is down is no new press. */
    fun adopt(now: Int) { down = now }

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

    /** The next move goes out even to the same pixel. */
    fun clear() { last = null }
}

/** Q-RACE-06: positions in game pixels -> whole-pixel moves; the fraction left over counts towards the next one. */
class PointerDeltaTracker {
    private var last: Pair<Float, Float>? = null
    private var restX = 0f
    private var restY = 0f

    /** Moves count from here. */
    fun anchor(gx: Float, gy: Float) {
        clear()
        last = gx to gy
    }

    fun move(gx: Float, gy: Float): GameAction.PointerDelta? {
        val (x, y) = last ?: run { anchor(gx, gy); return null }
        last = gx to gy
        restX += gx - x
        restY += gy - y
        val dx = restX.toInt()
        val dy = restY.toInt()
        restX -= dx
        restY -= dy
        return if (dx != 0 || dy != 0) GameAction.PointerDelta(dx, dy) else null
    }

    /** The next position is the anchor. */
    fun clear() {
        last = null
        restX = 0f
        restY = 0f
    }
}

/** One host pointer event over a [width]x[height] canvas, in host pixels; [buttons] as in [PointerButtons]. */
internal class CanvasEvent(
    val kind: Kind,
    val mouse: Boolean,
    val buttons: Int,
    val uptime: Long,
    val width: Float,
    val height: Float,
    val pointers: List<Pointer>,
) {
    enum class Kind { Press, Enter, Exit, Other }

    class Pointer(val id: Long, val x: Float, val y: Float, val pressed: Boolean, val wasPressed: Boolean)
}

/**
 * The canvas's pointer -> game input. In menus and all other screens: the pixel under the pointer, clicks and taps
 * (Q-INPUT-01, Q-INPUT-03). While `relative`, on the race track (Q-RACE-06): moves only. The mouse steers by its
 * moves anywhere on the canvas and its buttons lash; a finger steers by dragging and never clicks.
 *
 * `relative` changes on the game's tick, so every call compares it with the last one.
 */
internal class CanvasPointer {
    val touch = TouchPress()
    private val buttons = PointerButtons()
    private val moves = PointerMoves()
    private val deltas = PointerDeltaTracker()
    private var wasRelative = false

    /** The finger that steers. */
    private var finger: Long? = null

    fun update(relative: Boolean, context: InputContext, e: CanvasEvent): List<GameAction> {
        if (follow(relative) && e.kind != CanvasEvent.Kind.Press) buttons.adopt(e.buttons)
        if (relative) return if (e.mouse) steer(e) else drag(e)
        val c = e.pointers.first()
        val at = CanvasMapping.toGame(c.x, c.y, e.width, e.height)
        val edges = if (e.mouse) {
            buttons.update(e.buttons, inside = at != null)
        } else {
            routeTouchPointer(context, c.pressed, c.wasPressed, at != null, e.uptime, buttons, touch)
        }
        return listOfNotNull(moves.update(at)) + edges
    }

    /** [TouchPress.dueAt] has passed without an event. */
    fun timeout(relative: Boolean, context: InputContext, due: Long): List<GameAction> {
        follow(relative)
        return if (relative) emptyList() else pollTouchTimeout(context, due, touch)
    }

    /** Pause and focus loss. */
    fun clear() {
        buttons.clear()
        touch.clear()
        dropMoves()
    }

    /**
     * On a change, true: drops the held-back tap and the anchors. [buttons] stay known, so that one still down is not
     * pressed again; the session has released it.
     */
    private fun follow(relative: Boolean): Boolean {
        if (relative == wasRelative) return false
        wasRelative = relative
        touch.clear()
        dropMoves()
        return true
    }

    private fun dropMoves() {
        moves.clear()
        deltas.clear()
        finger = null
    }

    private fun steer(e: CanvasEvent): List<GameAction> {
        // Coming back elsewhere is no move.
        if (e.kind == CanvasEvent.Kind.Enter || e.kind == CanvasEvent.Kind.Exit) deltas.clear()
        val c = e.pointers.first()
        val move = if (e.kind == CanvasEvent.Kind.Exit) null else gameAt(c, e)?.let { (x, y) -> deltas.move(x, y) }
        return listOfNotNull(move) + buttons.update(e.buttons, inside = true)
    }

    /** The first finger steers; when it goes, one still down takes over from where it is. */
    private fun drag(e: CanvasEvent): List<GameAction> {
        val down = e.pointers.filter { it.pressed }
        val c = down.firstOrNull { it.id == finger } ?: down.firstOrNull()
        if (c?.id != finger) deltas.clear()
        finger = c?.id
        val (x, y) = c?.let { gameAt(it, e) } ?: return emptyList()
        return listOfNotNull(deltas.move(x, y))
    }

    private fun gameAt(c: CanvasEvent.Pointer, e: CanvasEvent) = CanvasMapping.toGameFloat(c.x, c.y, e.width, e.height)
}

/** Direct touch-drag bypasses [TouchPress]'s 500 ms right-click hold so cohort drag / unit hold react at once. */
fun touchUsesDirectDrag(context: InputContext): Boolean = context == InputContext.LandBattle

/** Routes one non-mouse pointer event for [context] through direct drag ([buttons]) or [touch] (Q-INPUT-03). */
internal fun routeTouchPointer(
    context: InputContext,
    pressed: Boolean,
    previousPressed: Boolean,
    inside: Boolean,
    uptimeMillis: Long,
    buttons: PointerButtons,
    touch: TouchPress,
): List<GameAction.PointerButton> = when {
    touchUsesDirectDrag(context) -> {
        touch.clear()
        buttons.update(if (pressed) 1 else 0, inside = inside)
    }
    pressed && !previousPressed -> touch.press(uptimeMillis, inside = inside)
    !pressed && previousPressed -> buttons.update(0, inside = false) + touch.release(uptimeMillis)
    else -> touch.poll(uptimeMillis)
}

/** Handles a [TouchPress.dueAt] timeout for [context]; clears pending press instead of firing in direct-drag contexts. */
internal fun pollTouchTimeout(
    context: InputContext,
    dueMillis: Long,
    touch: TouchPress,
): List<GameAction.PointerButton> = if (touchUsesDirectDrag(context)) {
    touch.clear()
    emptyList()
} else {
    touch.poll(dueMillis)
}
