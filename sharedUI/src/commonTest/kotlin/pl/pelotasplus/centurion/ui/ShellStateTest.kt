package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.data.LoadResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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
    fun musicThatPlaysHasNoText() {
        assertNull(musicLine(hasMusic = true, soundOn = true))
        assertEquals("Music: off (Ctrl+S turns it on)", musicLine(hasMusic = true, soundOn = false))
        for (soundOn in listOf(true, false)) assertEquals("No music on this platform yet.", musicLine(hasMusic = false, soundOn))
    }
}
