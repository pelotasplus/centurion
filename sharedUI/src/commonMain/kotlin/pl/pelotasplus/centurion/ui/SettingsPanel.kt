package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun SettingsPanel(state: ShellState, offerDebug: Boolean = false, soundOn: Boolean = true) {
    Surface(Modifier.widthIn(max = 320.dp), tonalElevation = 4.dp, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Settings", style = MaterialTheme.typography.titleMedium)
            Text("Game data: ${state.dataLocationLabel}")
            state.settingsProblem?.let { Text(it) }
            if (offerDebug) {
                Button(state::debugFromSettings) {
                    Text(if (state.debugOpen) "Close debug" else "Debug", maxLines = 1, softWrap = false)
                }
            }
            musicLine(state.hasMusic, soundOn)?.let { Text(it) }
        }
    }
}
