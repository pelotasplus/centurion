package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pl.pelotasplus.centurion.data.LoadResult

@Composable
fun SetupScreen(result: LoadResult.Invalid, dataLocationLabel: String? = null) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Game data setup", style = MaterialTheme.typography.headlineSmall)
        if (dataLocationLabel != null) Text("Data directory: $dataLocationLabel")
        Text("Place the original GOG Centurion: Defender of Rome files in the data directory, or pass --data-dir <path>.")
        if (result.missing.isNotEmpty()) FileList("Missing files", result.missing)
        if (result.wrong.isNotEmpty()) FileList("Wrong size or SHA-256", result.wrong)
    }
}

@Composable
private fun FileList(title: String, names: List<String>) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        names.forEach { Text("• $it") }
    }
}
