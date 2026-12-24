package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pl.pelotasplus.centurion.input.Binding
import pl.pelotasplus.centurion.input.Bindings
import pl.pelotasplus.centurion.input.InputContext

/** `CopyProtection` -> "Copy protection". */
fun contextLabel(context: InputContext): String =
    context.name.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ").lowercase().replaceFirstChar { it.uppercaseChar() }

/** [window]: it can fill the screen. */
fun helpBindings(context: InputContext, window: Boolean = false): List<Binding> =
    Bindings.shell + listOfNotNull(FULL_SCREEN.takeIf { window }) + Bindings.everywhere + Bindings.forContext(context)

private val FULL_SCREEN = Binding("F11, Ctrl+Cmd+F", "full screen")

/** F1 / Help button; the session is paused while it is open. [notes]: what the player should know first. [dataLocation]: where the game data is. */
@Composable
fun KeyboardHelpOverlay(
    context: InputContext,
    bindings: List<Binding> = helpBindings(context),
    notes: List<String> = emptyList(),
    dataLocation: String? = null,
) {
    Surface(Modifier.widthIn(max = 360.dp), tonalElevation = 4.dp, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Keys: ${contextLabel(context)}", style = MaterialTheme.typography.titleMedium)
            notes.forEach { Text(it) }
            bindings.forEach { b ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(b.keys, Modifier.width(160.dp), fontWeight = FontWeight.Bold)
                    Text(b.action)
                }
            }
            dataLocation?.let { Text("Game data: $it") }
        }
    }
}
