package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.GameDataManifest
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.importShippedSaves
import pl.pelotasplus.centurion.util.findCaseInsensitive

/**
 * Shell UI state; validates [dataSource] once on construction. [settings]: read here, told of every change.
 * [musicHint]: how to get the music, shown when [music] has none to play.
 */
class ShellState(
    private val dataSource: DataSource,
    val dataLocationLabel: String,
    private val settings: SettingsStore = MemorySettingsStore(),
    val saves: SaveStorage = MemorySaveStorage(),
    private val music: MusicPlayer = MusicPlayer.silent(),
    val musicHint: String? = null,
    loader: (DataSource) -> LoadResult = { GameDataLoader.validate(it) },
) {
    init { music.volume = settings.current.volume }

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
    var touchControls by mutableStateOf(settings.current.touchControls)
        private set
    /** [SettingsStore.problem] */
    var settingsProblem by mutableStateOf(settings.problem)
        private set
    var importStatus by mutableStateOf<String?>(null)
        private set

    val musicStatus: MusicStatus get() = music.status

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
        remember { it.copy(touchControls = touchControls) }
    }

    /** Only on the game's thread, as [MusicPlayer] asks. */
    fun changeMusicVolume(volume: Int) {
        music.volume = volume
        musicVolume = music.volume
        remember { it.copy(volume = musicVolume) }
    }

    private fun remember(change: (Settings) -> Settings) {
        settings.update(change)
        settingsProblem = settings.problem
    }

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

/** What Settings says about the music. [soundOn]: the game's own switch, Ctrl+S. */
fun musicLine(status: MusicStatus, soundOn: Boolean, volume: Int, hint: String?): String = when (status) {
    MusicStatus.Ready -> when {
        !soundOn -> "Music: off (Ctrl+S turns it on)"
        volume == 0 -> "Music: off"
        else -> "Music volume: $volume%"
    }
    MusicStatus.Missing -> listOfNotNull("Music is not prepared.", hint).joinToString("\n")
    MusicStatus.Unusable -> listOfNotNull("The prepared music is incomplete or from another version.", hint).joinToString("\n")
    MusicStatus.Unsupported -> "No music on this platform yet."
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
