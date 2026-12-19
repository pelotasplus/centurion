package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.strategic.MapOutcome

/** Port end title (Q-EXIT-01); boot exits read as Quit. */
fun gameOverTitle(outcome: BootOutcome): String = when ((outcome as? BootOutcome.GameOver)?.reason) {
    MapOutcome.Fallen -> "The Roman Empire Has Fallen"
    MapOutcome.Victory -> "Victory"
    MapOutcome.Quit, null -> "Quit"
}

/** Q-EXIT-01: the game ended; [onRestart] boots afresh, [onClose] (desktop only) exits. */
@Composable
fun GameOverOverlay(outcome: BootOutcome, onRestart: () -> Unit, onClose: (() -> Unit)?, modifier: Modifier = Modifier) {
    Surface(modifier.widthIn(max = 360.dp), tonalElevation = 6.dp, shape = MaterialTheme.shapes.medium) {
        Column(
            Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(gameOverTitle(outcome), style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onRestart) { Text("Restart") }
                onClose?.let { Button(it) { Text("Close") } }
            }
        }
    }
}
