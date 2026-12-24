package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.pelotasplus.centurion.debug.DebugMenu
import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.debug.Helper
import pl.pelotasplus.centurion.debug.Pick
import pl.pelotasplus.centurion.debug.recordTitle
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState

internal const val NO_DEBUG_POINT =
    "The helpers work on the map, in battles on land and at sea, in the race, in the gladiators' bout " +
        "and while you choose an answer in a talk. No other menu or message may be open."
internal const val GAME_CHANGED = "This game was changed with the debug menu"
private const val LOG_LINES = 20

/** Longer texts come from broken memory: a name there may have no end, and 64 KB of it take seconds to lay out. */
private const val LONGEST = 400

private const val COLUMNS = 2

private class HelperCell(val helper: Helper, val index: Int, val value: String, val why: String?, val note: String?)

/** [chosen]: the name of the record that the [cells] are about, or null without one. */
private class HelperGroup(val title: String, val pick: Pick, val chosen: String?, val cells: List<HelperCell>)

/** All that the panel shows of the game: its memory is no Compose state. */
private class DebugValues(menu: DebugMenu, machine: GameMachine) {
    val point = machine.debugPoint
    val groups = if (point == null) emptyList() else menu.helpers().groupBy { it.group }.map { (title, helpers) ->
        val pick = helpers.first().pick
        val index = menu.chosen(pick)
        val cells = if (index == null) emptyList() else helpers.map {
            HelperCell(it, index, it.value(machine.ds, point, index).short(), it.why(machine.ds, point, index), it.note(machine.ds))
        }
        HelperGroup(title, pick, index?.let { GameState(machine.ds).recordTitle(pick, it).short() }, cells)
    }
    val canUndo = menu.canUndo
    val log = menu.log.takeLast(LOG_LINES).asReversed()
    val context = machine.context
    val changed = machine.debugModified
}

internal fun String.short(): String = if (length > LONGEST) take(LONGEST) + "…" else this

/** [frame]: the game's tick. [onFocusLost]: the button just used is greyed, which drops the focus on it. */
@Composable
internal fun DebugPanel(menu: DebugMenu, machine: GameMachine, frame: Long, onInspect: () -> Unit, onFocusLost: () -> Unit) {
    // While paused [frame] stands still: only the use of a button changes a value.
    var uses by remember(menu) { mutableStateOf(0) }
    val values = remember(menu, frame, uses) { DebugValues(menu, machine) }
    fun use(action: () -> Unit, enabled: () -> Boolean) {
        action()
        uses++
        if (!enabled()) onFocusLost()
    }
    Surface(Modifier.widthIn(max = 320.dp), tonalElevation = 4.dp, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Debug", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                DebugButton("Inspector…", onClick = onInspect)
                if (values.point == DebugPoint.Map) DebugButton("Undo", enabled = values.canUndo) { use(menu::undo, menu::canUndo) }
            }
            if (values.point == null) Text(NO_DEBUG_POINT)
            for (group in values.groups) {
                Text(group.title, style = MaterialTheme.typography.titleSmall)
                if (group.chosen == null) {
                    Text("You have no ${group.title.lowercase()}.")
                } else if (group.pick != Pick.None) {
                    Chooser(group.chosen) { step -> use({ menu.choose(group.pick, step) }) { true } }
                }
                val (toRead, toUse) = group.cells.partition { it.helper.apply == null }
                for (cell in toRead) Text("${cell.helper.label}\n${cell.value}")
                for (row in toUse.chunked(COLUMNS)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (cell in row) key(cell.helper.id) {
                            HelperButton(cell, Modifier.weight(1f)) {
                                use({ menu.run(cell.helper, cell.index) }) {
                                    values.point?.let { cell.helper.why(machine.ds, it, cell.index) } == null
                                }
                            }
                        }
                        if (row.size < COLUMNS) Spacer(Modifier.weight(1f))
                    }
                    for (cell in row) cell.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
            for (line in values.log) Text(line.short(), style = MaterialTheme.typography.bodySmall)
            Text("tick $frame\ncontext ${values.context}")
            if (values.changed) Text(GAME_CHANGED)
        }
    }
}

@Composable
private fun Chooser(name: String, onStep: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        DebugButton("Previous") { onStep(-1) }
        Text(name, Modifier.weight(1f), textAlign = TextAlign.Center)
        DebugButton("Next") { onStep(1) }
    }
}

/** The label with the value below it, and under the button why it is grey. */
@Composable
private fun HelperButton(cell: HelperCell, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier) {
        DebugButton(cell.helper.label, Modifier.fillMaxWidth(), "now ${cell.value}", enabled = cell.why == null, onClick)
        cell.why?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
internal fun DebugButton(
    label: String, modifier: Modifier = Modifier, value: String? = null, enabled: Boolean = true, onClick: () -> Unit,
) {
    val text = buildAnnotatedString {
        append(label)
        if (value != null) withStyle(SpanStyle(fontSize = MaterialTheme.typography.labelSmall.fontSize)) { append("\n$value") }
    }
    Button(onClick, modifier.heightIn(min = 48.dp), enabled, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        Text(text, textAlign = TextAlign.Center, lineHeight = 16.sp)
    }
}
