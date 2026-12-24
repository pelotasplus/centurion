package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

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
            MusicSettings(state, soundOn)
        }
    }
}

/** The slider stays while the music is off: at 0 it is the way back, and after Ctrl+S it sets the volume for later. */
@Composable
private fun MusicSettings(state: ShellState, soundOn: Boolean) {
    val volume = state.musicVolume
    Text(musicLine(state.hasMusic, soundOn, volume))
    if (state.hasMusic) {
        Slider(
            value = volume.toFloat(),
            onValueChange = { state.changeMusicVolume(it.roundToInt()) },
            modifier = Modifier.semantics {
                contentDescription = "Music volume"
                stateDescription = "$volume%"
            },
            valueRange = 0f..100f,
            steps = 9, // between the ends: every 10
        )
    }
}
