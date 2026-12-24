package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.data.LoadResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShellStateTest {
    private val ready = LoadResult.Ready(emptyMap())

    @Test
    fun overlaysToggleIndependently() {
        val state = ShellState("x", ready)
        assertFalse(state.helpOpen || state.debugOpen || state.settingsOpen)
        state.toggleHelp()
        assertTrue(state.helpOpen)
        assertFalse(state.debugOpen || state.settingsOpen)
        state.toggleDebug()
        state.toggleSettings()
        assertTrue(state.helpOpen && state.debugOpen && state.settingsOpen)
        state.toggleHelp()
        state.toggleDebug()
        state.toggleSettings()
        assertFalse(state.helpOpen || state.debugOpen || state.settingsOpen)
    }

    @Test
    fun eachPanelPausesAGameThatStarts() {
        val state = ShellState("x", ready)
        assertEquals(emptySet(), state.pauses())
        for ((toggle, pause) in listOf(
            state::toggleHelp to GameSession.Pause.HelpOpen,
            state::toggleDebug to GameSession.Pause.DebugOpen,
            state::toggleSettings to GameSession.Pause.SettingsOpen,
        )) {
            toggle()
            assertEquals(setOf(pause), state.pauses())
            toggle()
        }
        state.toggleTouchControls()
        assertEquals(emptySet(), state.pauses())
    }

    @Test
    fun volumeReachesThePlayer() {
        val music = MusicPlayer(MusicStatus.Ready, null, null)
        val settings = MemorySettingsStore(Settings(volume = 40))
        val state = ShellState("x", ready, settings, music = music)
        assertEquals(listOf(40, 40), listOf(music.volume, state.musicVolume), "the remembered one at first")
        for ((asked, heard) in listOf(70 to 70, 130 to 100, -5 to 0)) {
            state.changeMusicVolume(asked)
            assertEquals(heard, music.volume, "$asked")
            assertEquals(heard, state.musicVolume, "$asked")
            assertEquals(heard, settings.current.volume, "$asked")
        }
    }

    @Test
    fun eachMusicStatusHasItsText() {
        fun line(status: MusicStatus, soundOn: Boolean = true, volume: Int = 70) = musicLine(status, soundOn, volume)
        assertEquals("Music volume: 70%", line(MusicStatus.Ready))
        assertEquals("Music: off", line(MusicStatus.Ready, volume = 0))
        for (volume in listOf(70, 0)) {
            assertEquals("Music: off (Ctrl+S turns it on)", line(MusicStatus.Ready, soundOn = false, volume = volume))
        }
        for (soundOn in listOf(true, false)) {
            assertEquals("Music is not prepared.", line(MusicStatus.Missing, soundOn))
            assertEquals("The prepared music is incomplete or from another version.", line(MusicStatus.Unusable, soundOn))
            assertEquals("No music on this platform yet.", line(MusicStatus.Unsupported, soundOn))
        }
    }
}
