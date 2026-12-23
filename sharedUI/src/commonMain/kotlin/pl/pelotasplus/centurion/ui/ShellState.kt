package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.audio.SONGS
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataManifest
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.importShippedSaves
import pl.pelotasplus.centurion.util.findCaseInsensitive

/**
 * Shell UI state. [load]: what the check of [dataSource] gave. [settings]: read here, told of every change.
 * [maker] makes the music that is missing, in [scope], which is the UI's: Settings offers it only with both.
 */
class ShellState(
    private val dataSource: DataSource,
    val dataLocationLabel: String,
    val load: LoadResult,
    private val settings: SettingsStore = MemorySettingsStore(),
    val saves: SaveStorage = MemorySaveStorage(),
    private val music: MusicPlayer = MusicPlayer.silent(),
    private val maker: MusicMaker? = null,
    private val scope: CoroutineScope? = null,
) {
    init { music.volume = settings.current.volume }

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
    /** In the place of the open Settings panel, so the game is paused as by that. */
    var aboutOpen by mutableStateOf(false)
        private set
    var touchControls by mutableStateOf(settings.current.touchControls)
        private set
    /** [SettingsStore.problem] */
    var settingsProblem by mutableStateOf(settings.problem)
        private set
    var importStatus by mutableStateOf<String?>(null)
        private set

    var musicStatus by mutableStateOf(music.status)
        private set

    /** Null: nothing is being made, and the last run did not fail. */
    var musicWork by mutableStateOf<MusicWork?>(null)
        private set

    /** The button in Settings. */
    val offersMusic: Boolean
        get() = canMakeMusic && musicWork !is MusicWork.Running &&
            (musicStatus == MusicStatus.Missing || musicStatus == MusicStatus.Unusable)

    val canMakeMusic: Boolean = maker != null && scope != null

    /** 0..100, the player's own. */
    var musicVolume by mutableStateOf(music.volume)
        private set

    fun toggleHelp() { helpOpen = !helpOpen }
    fun toggleDebug() { debugOpen = !debugOpen }
    fun toggleSettings() {
        settingsOpen = !settingsOpen
        aboutOpen = false
        settingsProblem = settings.problem // the window writes there too
    }

    fun openAbout() { aboutOpen = settingsOpen }
    fun closeAbout() { aboutOpen = false }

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

    /** Only on the game's thread, as [MusicPlayer] asks; [scope] must run there too. */
    fun makeMusic() {
        if (!offersMusic || maker == null || load !is LoadResult.Ready) return
        musicWork = MusicWork.Running(0, SONGS.size)
        scope?.launch {
            var failed: MusicWork.Failed? = null
            try {
                when (val made = maker.make(load) { done, of -> musicWork = MusicWork.Running(done, of) }) {
                    is MadeMusic.Ready -> {
                        music.reload(made.manifest, made.output)
                        musicStatus = music.status
                    }
                    is MadeMusic.Failed -> failed = MusicWork.Failed(made.message)
                }
            } finally {
                musicWork = failed
            }
        }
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

/** What Settings says about the music. [soundOn]: the game's own switch, Ctrl+S. [canMake]: there is a [MusicMaker]. */
fun musicLine(
    status: MusicStatus, soundOn: Boolean, volume: Int, work: MusicWork? = null, canMake: Boolean = false,
): String = when {
    status == MusicStatus.Ready -> when {
        !soundOn -> "Music: off (Ctrl+S turns it on)"
        volume == 0 -> "Music: off"
        else -> "Music volume: $volume%"
    }
    work is MusicWork.Running -> "Making the music: ${work.done} of ${work.of}"
    work is MusicWork.Failed -> work.message
    status == MusicStatus.Missing ->
        if (canMake) "No music yet. It is made from your game files and takes 55 MB." else "Music is not prepared."
    status == MusicStatus.Unusable ->
        if (canMake) "The music files cannot be used." else "The prepared music is incomplete or from another version."
    else -> "No music on this platform yet."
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
