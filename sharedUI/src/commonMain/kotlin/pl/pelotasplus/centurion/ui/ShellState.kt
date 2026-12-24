package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.data.LoadResult

/**
 * Shell UI state. [load]: what the check of the game data gave. [settings]: read here, told of every change.
 */
class ShellState(
    val dataLocationLabel: String,
    val load: LoadResult,
    private val settings: SettingsStore = MemorySettingsStore(),
    music: MusicPlayer = MusicPlayer.silent(),
) {
    var helpOpen by mutableStateOf(false)
        private set
    var debugOpen by mutableStateOf(false)
        private set
    var settingsOpen by mutableStateOf(false)
        private set
    var touchControls by mutableStateOf(settings.current.touchControls)
        private set
    /** [SettingsStore.problem] */
    val settingsProblem: String? get() = settings.problem

    /** False: this platform cannot play it. */
    val hasMusic: Boolean = music.canPlay

    fun toggleHelp() { helpOpen = !helpOpen }
    fun toggleDebug() { debugOpen = !debugOpen }
    fun toggleSettings() { settingsOpen = !settingsOpen }

    /** The Settings panel's Debug button, in the contexts whose Help row has none; it closes the debug panel too. */
    fun debugFromSettings() {
        settingsOpen = false
        toggleDebug()
    }

    fun toggleTouchControls() {
        touchControls = !touchControls
        settings.update { it.copy(touchControls = touchControls) }
    }
}

/** What Settings says about the music; null: it plays. [soundOn]: the game's own switch, Ctrl+S. */
fun musicLine(hasMusic: Boolean, soundOn: Boolean): String? = when {
    !hasMusic -> "No music on this platform yet."
    !soundOn -> "Music: off (Ctrl+S turns it on)"
    else -> null
}

/** Why a game that starts now is paused. */
internal fun ShellState.pauses(): Set<GameSession.Pause> = buildSet {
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
