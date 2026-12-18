package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ShellStateTest {
    private val empty = object : DataSource {
        override fun read(name: String): ByteArray? = null
        override fun list(): List<String> = emptyList()
    }

    @Test
    fun emptySourceIsInvalidAndListsEveryRequiredFile() {
        val state = ShellState(empty, "./game-data")
        val invalid = assertIs<LoadResult.Invalid>(state.load)
        assertEquals(19, invalid.missing.size)
        assertTrue("OVL0.OVL" in invalid.missing && "CENT.DAT" in invalid.missing)
        assertTrue(invalid.message.contains("Missing:"))
        assertEquals("./game-data", state.dataLocationLabel)
    }

    @Test
    fun loaderRunsOnceAndItsResultIsKept() {
        var calls = 0
        val ready = LoadResult.Ready(emptyMap())
        val state = ShellState(empty, "x") { calls++; ready }
        assertSame(ready, state.load)
        assertSame(ready, state.load)
        assertEquals(1, calls)
    }

    @Test
    fun overlaysToggleIndependently() {
        val state = ShellState(empty, "x") { LoadResult.Ready(emptyMap()) }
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
}
