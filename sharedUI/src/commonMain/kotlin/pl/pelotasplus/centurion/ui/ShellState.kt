package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult

/** Shell UI state; validates [dataSource] once on construction. */
class ShellState(
    dataSource: DataSource,
    val dataLocationLabel: String,
    loader: (DataSource) -> LoadResult = { GameDataLoader.validate(it) },
) {
    val load: LoadResult = loader(dataSource)

    var helpOpen by mutableStateOf(false)
        private set
    var debugOpen by mutableStateOf(false)
        private set
    var settingsOpen by mutableStateOf(false)
        private set

    fun toggleHelp() { helpOpen = !helpOpen }
    fun toggleDebug() { debugOpen = !debugOpen }
    fun toggleSettings() { settingsOpen = !settingsOpen }
}
