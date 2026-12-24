package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage

/** What the player chooses for a [Helper]. */
enum class Pick { None, Province, Legion, Fleet }

/**
 * One line of the debug menu. The Int is the chosen record, 0 for [Pick.None].
 * [value]: the current value as text. [why]: why it cannot be used now, or null. [apply] null: a line only to read.
 */
class Helper(
    val id: String,
    val label: String,
    val group: String,
    val pick: Pick,
    val value: (DsImage, DebugPoint, Int) -> String,
    val why: (DsImage, DebugPoint, Int) -> String?,
    val apply: ((DsImage, DebugPoint, Int) -> Unit)?,
)

/** Changes the game of [machine], only at a [DebugPoint]. Every change marks the game and is logged. */
class DebugMenu(private val machine: GameMachine) {
    private class Changed(val at: Int, val old: Byte, val new: Byte)

    private class Edit(val what: String, val value: (DsImage) -> String, val bytes: List<Changed>)

    private val ds get() = machine.ds
    private val lines = mutableListOf<String>()
    private var last: Edit? = null
    private var redrawDue = false
    private var gamesReplaced = machine.gamesReplaced

    val log: List<String>
        get() {
            forgetOldGame()
            return lines.toList()
        }

    /** On the map, while the last edit's bytes are as it left them. */
    val canUndo: Boolean
        get() {
            forgetOldGame()
            return machine.debugPoint == DebugPoint.Map && last?.bytes?.all { ds.bytes[it.at] == it.new } == true
        }

    /** Those of the current point. */
    fun helpers(): List<Helper> = if (machine.debugPoint == DebugPoint.Map) MAP_HELPERS else emptyList()

    fun run(h: Helper, index: Int = 0) {
        val point = machine.debugPoint ?: return
        val apply = h.apply ?: return
        if (h.why(ds, point, index) != null) return
        edit(h.label, { h.value(it, point, index) }) { apply(it, point, index) }
    }

    internal fun edit(what: String, value: (DsImage) -> String, change: (DsImage) -> Unit) {
        forgetOldGame()
        val point = machine.debugPoint ?: return
        val before = ds.bytes.copyOf()
        val old = value(ds)
        change(ds)
        val bytes = before.indices.filter { before[it] != ds.bytes[it] }.map { Changed(it, before[it], ds.bytes[it]) }
        if (bytes.isEmpty()) return
        changed("$what: $old → ${value(ds)}")
        last = if (point == DebugPoint.Map) Edit(what, value, bytes) else null
    }

    fun undo() {
        if (!canUndo) return
        val edit = last ?: return
        val old = edit.value(ds)
        for (b in edit.bytes) ds.bytes[b.at] = b.old
        changed("Undo ${edit.what}: $old → ${edit.value(ds)}")
        last = null
    }

    /** To be called when the panel closes, however it does: draws the map again if it has changed. */
    fun closed() {
        forgetOldGame()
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
