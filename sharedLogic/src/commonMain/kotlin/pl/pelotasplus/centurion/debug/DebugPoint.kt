package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.machine.GameMachine

/**
 * A wait at which the debug menu may change the game: the script holds nothing that such a change would break.
 * [Battle], [Race] and [Bout] are also set in the last waits, when the event is already decided: a helper checks that.
 */
sealed interface DebugPoint {
    /** The bare map: no panel, menu, talk or End Turn is open. */
    data object Map : DebugPoint

    /** Between two steps of the land battle of [legion]; also in the last ones, when one side has nobody standing. */
    data class Battle(val legion: Int) : DebugPoint

    /** Between two passes of the sea duel of fleet [player]. */
    data class Sea(val player: Int) : DebugPoint

    /** Between two frames of the chariot race; also after the last one, when the race is over. */
    data object Race : DebugPoint

    /** Between two passes of the gladiators' bout; also while a man falls and after it. */
    data object Bout : DebugPoint

    /** The menu of [legion]'s parley with [province]. Its band and weaker flag are already worked out: only read here. */
    data class Talk(val province: Int, val legion: Int, val state: Int) : DebugPoint
}

/** Runs [wait] with [point] as the machine's [GameMachine.debugPoint]. */
internal inline fun <T> GameMachine.at(point: DebugPoint, wait: () -> T): T {
    debugPoint = point
    try {
        return wait()
    } finally {
        debugPoint = null
    }
}
