package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import pl.pelotasplus.centurion.debug.DebugMenu
import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.debug.Inspector
import pl.pelotasplus.centurion.debug.hex
import pl.pelotasplus.centurion.debug.seedText
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState

private const val ROWS = 4
private const val SHOWN = ROWS * Inspector.ROW
private const val INSPECTOR_LOG_LINES = 3
private const val PLACE_COLUMNS = 3

/** Which page of the debug panel is open, and where the inspector looks. */
internal class InspectorState {
    var open by mutableStateOf(false)
        private set

    /** Why the last button did nothing, or null. */
    var problem by mutableStateOf<String?>(null)

    /** The chosen byte, among the [SHOWN] ones from [top] on. */
    var at by mutableStateOf(GameState.PROVINCES)
    var top by mutableStateOf(GameState.PROVINCES)
        private set

    fun show(on: Boolean) {
        open = on
        problem = null
    }

    fun goTo(address: Int) {
        at = address
        top = minOf(address, DsImage.SIZE - SHOWN)
    }

    fun page(step: Int) = goTo((top + step * SHOWN).coerceIn(0, DsImage.SIZE - SHOWN))
}

/** Stays in view above the inspector, whose field and buttons do not all fit in a small window. */
@Composable
internal fun InspectorHeader(problem: String?, onBack: () -> Unit) {
    Surface(Modifier.widthIn(max = 320.dp), tonalElevation = 4.dp, shape = MaterialTheme.shapes.medium) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("This can break the game.")
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
            DebugButton("Helpers", onClick = onBack)
        }
    }
}

/** All that the page shows of the game: its memory is no Compose state. */
private class InspectorValues(inspector: Inspector, menu: DebugMenu, machine: GameMachine, top: Int, at: Int) {
    val rows = List(ROWS) { top + it * Inspector.ROW }.associateWith(inspector::row)
    val now = inspector.row(at).first()
    val places = inspector.places()
    val seed = inspector.seed
    val onMap = machine.debugPoint == DebugPoint.Map
    val canUndo = menu.canUndo
    val log = menu.log.takeLast(INSPECTOR_LOG_LINES).asReversed()
    val changed = machine.debugModified
}

/** One field for all that is typed: a byte, an address or a seed, as the button says. [frame], [onFocusLost]: as for [DebugPanel]. */
@Composable
internal fun InspectorPanel(menu: DebugMenu, machine: GameMachine, state: InspectorState, frame: Long, onFocusLost: () -> Unit) {
    val inspector = remember(menu) { Inspector(menu) }
    var uses by remember(menu) { mutableStateOf(0) }
    var typed by remember(menu) { mutableStateOf("") }
    val values = remember(menu, frame, uses, state.top, state.at) { InspectorValues(inspector, menu, machine, state.top, state.at) }
    val keyboard = LocalSoftwareKeyboardController.current

    /** [action] returns why it did nothing, or null. */
    fun useTyped(action: () -> String?) {
        state.problem = action()
        if (state.problem == null) {
            typed = ""
            keyboard?.hide()
        }
        uses++
    }
    fun setByte() = useTyped { inspector.setByte(state.at, typed) }
    fun look(action: () -> Unit) {
        action()
        state.problem = null
    }

    Surface(Modifier.widthIn(max = 320.dp), tonalElevation = 4.dp, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TextField(
                typed, { typed = it }, Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Hex") },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done,
                ),
                // Held, Enter repeats in the emptied field.
                keyboardActions = KeyboardActions(onDone = { if (typed.isNotEmpty()) setByte() }),
            )
            ButtonRow {
                DebugButton("Set ${state.at.hex(4)}", Modifier.weight(1f), "now ${values.now.hex(2)}", onClick = ::setByte)
                DebugButton("Go to", Modifier.weight(1f)) {
                    useTyped {
                        val address = inspector.address(typed) ?: return@useTyped Inspector.BAD_ADDRESS
                        state.goTo(address)
                        null
                    }
                }
            }
            for ((address, bytes) in values.rows) ByteRow(address, bytes, state.at) { look { state.at = it } }
            ButtonRow {
                DebugButton("Previous", Modifier.weight(1f)) { look { state.page(-1) } }
                DebugButton("Next", Modifier.weight(1f)) { look { state.page(1) } }
            }
            for (places in values.places.chunked(PLACE_COLUMNS)) ButtonRow {
                for (place in places) DebugButton(place.name, Modifier.weight(1f)) { look { state.goTo(place.at) } }
                repeat(PLACE_COLUMNS - places.size) { Spacer(Modifier.weight(1f)) }
            }
            ButtonRow {
                DebugButton("Set seed", Modifier.weight(1f), "now ${seedText(values.seed)}") { useTyped { inspector.setSeed(typed) } }
                if (values.onMap) DebugButton("Undo", Modifier.weight(1f), enabled = values.canUndo) {
                    look(menu::undo)
                    uses++
                    onFocusLost()
                }
            }
            for (line in values.log) Text(line.short(), style = MaterialTheme.typography.bodySmall)
            if (values.changed) Text(GAME_CHANGED)
        }
    }
}

@Composable
private fun ButtonRow(content: @Composable RowScope.() -> Unit) =
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
private fun ByteRow(address: Int, bytes: List<Int>, chosen: Int, onChoose: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(address.hex(4), Modifier.weight(1f), fontFamily = FontFamily.Monospace)
        bytes.forEachIndexed { i, byte ->
            val at = address + i
            val colour = if (at == chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
            Box(
                Modifier.size(48.dp).background(colour, MaterialTheme.shapes.small)
                    .selectable(at == chosen, role = Role.Button) { onChoose(at) }
                    .semantics { contentDescription = at.hex(4) },
                contentAlignment = Alignment.Center,
            ) {
                Text(byte.hex(2), fontFamily = FontFamily.Monospace)
            }
        }
    }
}
