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
class DebugMenu(private val machine: GameMachine) {
    /** A changed word at the even address [at]: a byte alone may be equal by chance when the game has written the word. */
    private class Changed(val at: Int, val old: Int, val new: Int)

    private class Edit(val what: String, val value: (DsImage) -> String, val words: List<Changed>)

    private val ds get() = machine.ds
    private val lines = mutableListOf<String>()
    private var last: Edit? = null
    private var redrawDue = false
    private var gamesReplaced = machine.gamesReplaced

    /** The one chosen for the helpers with [Pick.Province]. */
    var province = 0
        private set

    val log: List<String>
        get() {
            forgetOldGame()
            return lines.toList()
        }

    /** On the map, while the words the last edit changed are as it left them. */
    val canUndo: Boolean
        get() {
            forgetOldGame()
            return machine.debugPoint == DebugPoint.Map && last?.words?.all { ds.u16(it.at) == it.new } == true
        }

    /** Those of the current point. */
    fun helpers(): List<Helper> = if (machine.debugPoint == DebugPoint.Map) MAP_HELPERS else emptyList()

    /** [step] provinces on; after the last comes the first. */
    fun chooseProvince(step: Int) {
        province = (province + step).mod(GameState.PROVINCE_COUNT)
    }

    fun run(h: Helper, index: Int = 0) {
        val point = machine.debugPoint ?: return
        val apply = h.apply ?: return
        if (h.why(ds, point, index) != null) return
        val what = if (h.pick == Pick.Province) "${GameState(ds).provinceName(index)}, ${h.label}" else h.label
        edit(what, { h.value(it, point, index) }) { apply(it, point, index) }
    }

    internal fun edit(what: String, value: (DsImage) -> String, change: (DsImage) -> Unit) {
        forgetOldGame()
        val point = machine.debugPoint ?: return
        val before = DsImage(ds.bytes.copyOf())
        val old = value(ds)
        change(ds)
        val words = (0 until DsImage.SIZE step 2).filter { before.u16(it) != ds.u16(it) }.map { Changed(it, before.u16(it), ds.u16(it)) }
        if (words.isEmpty()) return
        changed("$what: $old → ${value(ds)}")
        last = if (point == DebugPoint.Map) Edit(what, value, words) else null
    }

    fun undo() {
        if (!canUndo) return
        val edit = last ?: return
        val old = edit.value(ds)
        for (w in edit.words) ds.w16(w.at, w.old)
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
