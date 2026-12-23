package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.GameDataManifest
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.importShippedSaves
import pl.pelotasplus.centurion.util.findCaseInsensitive

/** Shell UI state; validates [dataSource] once on construction. [touchControls]: initial setting. */
class ShellState(
    private val dataSource: DataSource,
    val dataLocationLabel: String,
    touchControls: Boolean = false,
    val saves: SaveStorage = MemorySaveStorage(),
    loader: (DataSource) -> LoadResult = { GameDataLoader.validate(it) },
) {
    val load: LoadResult = loader(dataSource)
    private val shippedSavesPresent: Boolean by lazy {
        val names = dataSource.list()
        GameDataManifest.optionalSaves.any { findCaseInsensitive(names, it) != null }
    }

    var helpOpen by mutableStateOf(false)
        private set
    var debugOpen by mutableStateOf(false)
        private set
    var settingsOpen by mutableStateOf(false)
        private set
    var touchControls by mutableStateOf(touchControls)
        private set
    var importStatus by mutableStateOf<String?>(null)
        private set

    fun toggleHelp() { helpOpen = !helpOpen }
    fun toggleDebug() { debugOpen = !debugOpen }
    fun toggleSettings() { settingsOpen = !settingsOpen }

    /** The Settings panel's Debug button, in the contexts whose Help row has none; it closes the debug panel too. */
    fun debugFromSettings() {
        settingsOpen = false
        toggleDebug()
    }

    fun toggleTouchControls() { touchControls = !touchControls }

    fun hasShippedSaves(): Boolean = shippedSavesPresent

    fun importShipped(): List<Int> =
        importShippedSaves(dataSource, saves).also { slots ->
            importStatus = if (slots.isEmpty()) {
                "No empty slots to import (1–3 already exist or missing)."
            } else {
                "Imported slots ${slots.joinToString { (it + 1).toString() }}."
            }
        }
}

/** Why a game that starts now is paused; [focused]: its window has the focus. */
internal fun ShellState.pauses(focused: Boolean): Set<GameSession.Pause> = buildSet {
    if (!focused) add(GameSession.Pause.FocusLost)
    if (helpOpen) add(GameSession.Pause.HelpOpen)
    if (debugOpen) add(GameSession.Pause.DebugOpen)
    if (settingsOpen) add(GameSession.Pause.SettingsOpen)
}

/** Help, debug and settings panels pause the game; touch controls and text entry do not. */
fun GameSession.syncOverlays(state: ShellState) {
    setPaused(GameSession.Pause.HelpOpen, state.helpOpen)
    setPaused(GameSession.Pause.DebugOpen, state.debugOpen)
    setPaused(GameSession.Pause.SettingsOpen, state.settingsOpen)
}
