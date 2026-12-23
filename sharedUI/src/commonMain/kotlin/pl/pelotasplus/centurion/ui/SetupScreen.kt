package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import pl.pelotasplus.centurion.data.GameDataManifest

/** Why there is no game yet. */
sealed interface SetupReason {
    data object FirstStart : SetupReason
    data class Gone(val folder: String) : SetupReason
    data class Unreadable(val folder: String) : SetupReason
    data class Unusable(val folder: String, val missing: List<String>, val wrong: List<String>) : SetupReason
}

/** Black as the game's own, for the moment of the first search; a longer one is announced. */
@Composable
fun SearchScreen() {
    var long by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(500)
        long = true
    }
    Box(Modifier.fillMaxSize().background(Color.Black).padding(24.dp)) {
        if (long) Text("Looking for the game files…", color = Color.White)
    }
}

/**
 * Asks for the game data. [onChoose]: opens the platform's picker; null without one, then there is no button.
 * [busy]: the files of the chosen folder are being checked. [remembers]: the choice holds for the next start too.
 */
@Composable
fun SetupScreen(reason: SetupReason, onChoose: (() -> Unit)? = null, busy: Boolean = false, remembers: Boolean = true) {
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // The lists scroll; the button stays in view.
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Game data setup", style = MaterialTheme.typography.headlineSmall)
                    Reason(reason)
                }
                if (onChoose != null) {
                    Button(onChoose, enabled = !busy) { Text(if (busy) "Checking the files…" else "Choose the game folder…") }
                    if (!remembers) Text("Your choice will not be remembered: the settings cannot be saved.")
                }
            }
        }
    }
}

@Composable
private fun Reason(reason: SetupReason) {
    when (reason) {
        SetupReason.FirstStart -> Text(
            "Centurion needs the files of the original game (GOG or your own copy). They stay where they are and are only read.",
        )
        is SetupReason.Gone -> Text("The game folder is not there: ${reason.folder}")
        is SetupReason.Unreadable -> Text("This folder cannot be read: ${reason.folder}")
        is SetupReason.Unusable -> {
            val nothing = reason.wrong.isEmpty() && reason.missing.size == GameDataManifest.required.size
            Text(
                when {
                    nothing -> "There are no Centurion files in this folder: ${reason.folder}"
                    reason.missing.isNotEmpty() -> "This folder is not complete: ${reason.folder}"
                    else -> "This folder cannot be used: ${reason.folder}"
                },
            )
            if (!nothing && reason.missing.isNotEmpty()) FileList("Missing files", reason.missing)
            if (reason.wrong.isNotEmpty()) FileList("These files are from another version", reason.wrong)
        }
    }
}

@Composable
private fun FileList(title: String, names: List<String>) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        names.forEach { Text("• $it") }
    }
}
