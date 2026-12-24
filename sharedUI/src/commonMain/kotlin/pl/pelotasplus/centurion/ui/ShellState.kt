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
    private val music: MusicPlayer = MusicPlayer.silent(),
) {
    init { music.volume = settings.current.volume }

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

    /** 0..100, the player's own. */
    var musicVolume by mutableStateOf(music.volume)
        private set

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

    /** Only on the game's thread, as [MusicPlayer] asks. */
    fun changeMusicVolume(volume: Int) {
        music.volume = volume
        musicVolume = music.volume
        settings.update { it.copy(volume = musicVolume) }
    }
}

/** What Settings says about the music. [soundOn]: the game's own switch, Ctrl+S. */
fun musicLine(hasMusic: Boolean, soundOn: Boolean, volume: Int): String = when {
    !hasMusic -> "No music on this platform yet."
    !soundOn -> "Music: off (Ctrl+S turns it on)"
    volume == 0 -> "Music: off"
    else -> "Music volume: $volume%"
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
