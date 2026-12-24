package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pl.pelotasplus.centurion.debug.DebugMenu
import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.debug.Helper
import pl.pelotasplus.centurion.machine.GameMachine

internal const val NO_DEBUG_POINT = "Close the open panel and go back to the map to use the helpers."
internal const val GAME_CHANGED = "This game was changed with the debug menu"
private const val LOG_LINES = 20

private class HelperRow(val helper: Helper, val value: String, val why: String?)

/** All that the panel shows of the game: its memory is no Compose state. */
private class DebugValues(menu: DebugMenu, machine: GameMachine) {
    val point = machine.debugPoint
    val groups = if (point == null) emptyMap() else {
        menu.helpers().map { HelperRow(it, it.value(machine.ds, point, 0), it.why(machine.ds, point, 0)) }.groupBy { it.helper.group }
    }
    val canUndo = menu.canUndo
    val log = menu.log.takeLast(LOG_LINES).asReversed()
    val context = machine.context
    val changed = machine.debugModified
}

/** [frame]: the game's tick. [onFocusLost]: the button just used is greyed, which drops the focus on it. */
@Composable
internal fun DebugPanel(menu: DebugMenu, machine: GameMachine, frame: Long, onFocusLost: () -> Unit) {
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
            Text("Debug", style = MaterialTheme.typography.titleMedium)
            if (values.point == null) Text(NO_DEBUG_POINT)
            for ((group, rows) in values.groups) {
                Text(group, style = MaterialTheme.typography.titleSmall)
                for (row in rows) key(row.helper.id) {
                    HelperLine(row) { use({ menu.run(row.helper) }) { values.point?.let { row.helper.why(machine.ds, it, 0) } == null } }
                }
            }
            if (values.point == DebugPoint.Map) DebugButton("Undo", values.canUndo) { use(menu::undo, menu::canUndo) }
            for (line in values.log) Text(line, style = MaterialTheme.typography.bodySmall)
            Text("tick $frame\ncontext ${values.context}")
            if (values.changed) Text(GAME_CHANGED)
        }
    }
}

@Composable
private fun HelperLine(row: HelperRow, onClick: () -> Unit) {
    val label = row.helper.label
    if (row.helper.apply == null) {
        Text("$label: ${row.value}")
        return
    }
    DebugButton("$label (now ${row.value})", enabled = row.why == null, onClick)
    row.why?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun DebugButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled) { Text(label) }
}
