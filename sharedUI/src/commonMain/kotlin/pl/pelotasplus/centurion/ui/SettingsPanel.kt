package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun SettingsPanel(state: ShellState, offerDebug: Boolean = false, soundOn: Boolean = true) {
    Surface(Modifier.widthIn(max = 320.dp), tonalElevation = 4.dp, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Settings", style = MaterialTheme.typography.titleMedium)
            Text("Game data: ${state.dataLocationLabel}")
            state.settingsProblem?.let { Text(it) }
            // Debug wraps to a line of its own where the text is too large.
            FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(state.touchControls, { state.toggleTouchControls() })
                Text("Touch controls")
                if (offerDebug) {
                    Button(state::debugFromSettings) {
                        Text(if (state.debugOpen) "Close debug" else "Debug", maxLines = 1, softWrap = false)
                    }
                }
            }
            musicLine(state.hasMusic, soundOn)?.let { Text(it) }
        }
    }
}
