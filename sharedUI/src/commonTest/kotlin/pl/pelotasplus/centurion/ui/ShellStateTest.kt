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
        assertFalse(state.helpOpen || state.debugOpen)
        state.toggleHelp()
        assertTrue(state.helpOpen)
        assertFalse(state.debugOpen)
        state.toggleDebug()
        assertTrue(state.helpOpen && state.debugOpen)
        state.toggleHelp()
        state.toggleDebug()
        assertFalse(state.helpOpen || state.debugOpen)
    }

    @Test
    fun eachPanelPausesAGameThatStarts() {
        val state = ShellState("x", ready)
        assertEquals(emptySet(), state.pauses())
        for ((toggle, pause) in listOf(
            state::toggleHelp to GameSession.Pause.HelpOpen,
            state::toggleDebug to GameSession.Pause.DebugOpen,
        )) {
            toggle()
            assertEquals(setOf(pause), state.pauses())
            toggle()
        }
        assertEquals(emptySet(), state.pauses())
    }

    @Test
    fun musicThatPlaysHasNoText() {
        assertNull(musicLine(hasMusic = true, soundOn = true))
        assertEquals("Music: off (Ctrl+S turns it on)", musicLine(hasMusic = true, soundOn = false))
        for (soundOn in listOf(true, false)) assertEquals("No music on this platform yet.", musicLine(hasMusic = false, soundOn))
    }
}
