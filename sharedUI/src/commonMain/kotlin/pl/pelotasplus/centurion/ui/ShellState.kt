package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult

/** Shell UI state; validates [dataSource] once on construction. [touchControls]: initial setting. */
class ShellState(
    dataSource: DataSource,
    val dataLocationLabel: String,
    touchControls: Boolean = false,
    loader: (DataSource) -> LoadResult = { GameDataLoader.validate(it) },
) {
    val load: LoadResult = loader(dataSource)

    var helpOpen by mutableStateOf(false)
        private set
    var debugOpen by mutableStateOf(false)
        private set
    var settingsOpen by mutableStateOf(false)
        private set
    var touchControls by mutableStateOf(touchControls)
        private set

    fun toggleHelp() { helpOpen = !helpOpen }
    fun toggleDebug() { debugOpen = !debugOpen }
    fun toggleSettings() { settingsOpen = !settingsOpen }
    fun toggleTouchControls() { touchControls = !touchControls }
}

/** Help, debug and settings panels pause the game; touch controls and text entry do not. */
fun GameSession.syncOverlays(state: ShellState) {
    setPaused(GameSession.Pause.HelpOpen, state.helpOpen)
    setPaused(GameSession.Pause.DebugOpen, state.debugOpen)
    setPaused(GameSession.Pause.SettingsOpen, state.settingsOpen)
}
