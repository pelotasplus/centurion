package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState

/** What the player chooses for a [Helper]. */
enum class Pick { None, Province, Legion, Fleet }

/**
 * One line of the debug menu. The Int is the chosen record, 0 for [Pick.None].
 * [value]: the current value as text. [why]: why it cannot be used now, or null. [apply] null: a line only to read.
 * [note]: what the player should know before using it, or null.
 */
class Helper(
    val id: String,
    val label: String,
    val group: String,
    val pick: Pick,
    val value: (DsImage, DebugPoint, Int) -> String,
    val why: (DsImage, DebugPoint, Int) -> String?,
    val apply: ((DsImage, DebugPoint, Int) -> Unit)?,
    val note: (DsImage) -> String? = { null },
)

/** Changes the game of [machine], only at a [DebugPoint]. Every change marks the game and is logged. */
class DebugMenu(internal val machine: GameMachine) {
    /** [before]: the game as it was. It stands still until [closed]. */
    private class Edit(val what: String, val value: (DsImage) -> String, val before: ByteArray)

    private val ds get() = machine.ds
    private val lines = mutableListOf<String>()
    private var last: Edit? = null
    private var redrawDue = false
    private var gamesReplaced = machine.gamesReplaced

    private val choices = mutableMapOf<Pick, Int>()

    val log: List<String>
        get() {
            forgetOldGame()
            return lines.toList()
        }

    /** On the map, until the panel closes: from then on the game may have built on the edit. */
    val canUndo: Boolean
        get() {
            forgetOldGame()
            return machine.debugPoint == DebugPoint.Map && last != null
        }

    /** Those of the current point. */
    fun helpers(): List<Helper> = when (machine.debugPoint) {
        DebugPoint.Map -> MAP_HELPERS
        is DebugPoint.Battle -> BATTLE_HELPERS
        is DebugPoint.Sea -> SEA_HELPERS
        DebugPoint.Race -> RACE_HELPERS
        DebugPoint.Bout -> BOUT_HELPERS
        is DebugPoint.Talk -> TALK_HELPERS
        null -> emptyList()
    }

    /** The record chosen for the helpers with [pick]; if it is gone, the next one there is. Null: there is none. */
    fun chosen(pick: Pick): Int? {
        val all = GameState(ds).records(pick)
        val choice = choices[pick] ?: 0
        return all.firstOrNull { it >= choice } ?: all.firstOrNull()
    }

    /** [step] records on; after the last comes the first. */
    fun choose(pick: Pick, step: Int) {
        val all = GameState(ds).records(pick)
        val now = chosen(pick) ?: return
        choices[pick] = all[(all.indexOf(now) + step).mod(all.size)]
    }

    fun run(h: Helper, index: Int = 0) {
        val point = machine.debugPoint ?: return
        val apply = h.apply ?: return
        if (h.why(ds, point, index) != null) return
        val what = if (h.pick == Pick.None) h.label else "${GameState(ds).recordName(h.pick, index)}, ${h.label}"
        edit(what, { h.value(it, point, index) }) { apply(it, point, index) }
    }

    internal fun edit(what: String, value: (DsImage) -> String, change: (DsImage) -> Unit) {
        forgetOldGame()
        val point = machine.debugPoint ?: return
        val before = ds.bytes.copyOf()
        val old = value(ds)
        change(ds)
        if (before.contentEquals(ds.bytes)) return
        changed("$what: $old → ${value(ds)}")
        last = if (point == DebugPoint.Map) Edit(what, value, before) else null
    }

    fun undo() {
        if (!canUndo) return
        val edit = last ?: return
        val old = edit.value(ds)
        edit.before.copyInto(ds.bytes)
        changed("Undo ${edit.what}: $old → ${edit.value(ds)}")
        last = null
    }

    /** To be called when the panel closes, however it does: draws the map again if it has changed. The undo is gone. */
    fun closed() {
        forgetOldGame()
        last = null
        if (!redrawDue || machine.debugPoint != DebugPoint.Map) return
        redrawDue = false
        machine.postFirst(GameAction.Char('M'.code))
    }

    private fun changed(line: String) {
        machine.debugModified = true
        lines += line
        if (machine.debugPoint == DebugPoint.Map) redrawDue = true
    }

    /** After Load or New Game equal bytes may belong to another game. */
    private fun forgetOldGame() {
        if (gamesReplaced == machine.gamesReplaced) return
        gamesReplaced = machine.gamesReplaced
        lines.clear()
        last = null
        redrawDue = false
    }
}
