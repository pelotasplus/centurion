package pl.pelotasplus.centurion.input

/** Host input as posted by the UI; [ActionInjector] turns it into the original keyboard/mouse events. */
sealed interface GameAction {
    /** Raw original key (desktop pass-through). */
    data class Key(val scan: Int, val ascii: Int, val pressed: Boolean, val biosFlags: Int = 0) : GameAction

    /** Text entry / touch; printable `0x20..0x7E` only, else ignored. */
    data class Char(val ascii: Int) : GameAction
    data object Confirm : GameAction
    data object Cancel : GameAction
    data object Backspace : GameAction

    /** Touch skip; same as [Confirm]. */
    data object Skip : GameAction

    /** Ctrl+S. */
    data object ToggleSound : GameAction

    /** Letter `A..Z` (case-insensitive), else ignored. */
    data class Hotkey(val letter: kotlin.Char) : GameAction

    /** Held `DS:00A2` bits (8 up, 4 down, 2 left, 1 right, 0x80 centre; diagonals combined). */
    data class Direction(val bits: Int, val pressed: Boolean) : GameAction

    /** Game pixels. */
    data class PointerMove(val x: Int, val y: Int) : GameAction

    /** Movement in game pixels from the current position (Q-RACE-06); `GameMachine` ignores it unless `relativePointer`. */
    data class PointerDelta(val dx: Int, val dy: Int) : GameAction

    /** 1 left, 2 right, 3 middle; others ignored. */
    data class PointerButton(val button: Int, val pressed: Boolean) : GameAction
}
