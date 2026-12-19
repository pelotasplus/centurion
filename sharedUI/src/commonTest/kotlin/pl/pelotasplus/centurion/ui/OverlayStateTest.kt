package pl.pelotasplus.centurion.ui

import androidx.compose.ui.input.key.Key
import pl.pelotasplus.centurion.boot.BootAssets
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.Binding
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.DsImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OverlayStateTest {
    private val assets = object : BootAssets {
        private val pic = Picture(1, 1, 0, 0, 0, 0, ByteArray(1), true)
        override val cmap = ByteArray(750)
        override val places = ByteArray(66 * 20)
        override val romulus = pic
        override val title = pic
        override val world = pic
        override val mmenu = emptyList<Picture>()
        override val init = emptyList<Picture>()
        override val init2 = emptyList<Picture>()
    }

    private val noData = object : DataSource {
        override fun read(name: String): ByteArray? = null
        override fun list(): List<String> = emptyList()
    }

    private fun shell(touch: Boolean = false) = ShellState(noData, "x", touchControls = touch) { LoadResult.Ready(emptyMap()) }

    private fun session() = GameSession(
        LoadResult.Ready(emptyMap()),
        BootOptions(biosTicks = 4),
        machineFactory = { _, _ -> GameMachine(DsImage(), assets) },
        script = { while (true) nextTick() },
    )

    @Test
    fun touchActionsPerContext() {
        assertEquals(listOf("Skip"), overlayActions(InputContext.Attract, touch = true))
        assertEquals(emptyList(), overlayActions(InputContext.Attract, touch = false))
        assertTrue("Type answer" in overlayActions(InputContext.CopyProtection, touch = true))
        assertTrue("OK" in overlayActions(InputContext.CopyProtection, touch = true))
        assertEquals(emptyList(), overlayActions(InputContext.CopyProtection, touch = false))
        assertEquals(emptyList(), overlayActions(InputContext.StrategicMapStub, touch = true))
    }

    @Test
    fun touchControlsSettingDefaultsOffAndToggles() {
        val s = shell()
        assertFalse(s.touchControls)
        s.toggleTouchControls()
        assertTrue(s.touchControls)
        assertTrue(shell(touch = true).touchControls)
    }

    @Test
    fun helpListsShellAndContextBindings() {
        val q = helpBindings(InputContext.CopyProtection)
        assertTrue(Binding("F1", "help") in q)
        assertTrue(Binding("Esc", "accept") in q)
        val a = helpBindings(InputContext.Attract)
        assertTrue(Binding("click/tap", "skip") in a)
        assertFalse(Binding("Esc", "accept") in a)
    }

    @Test
    fun helpTogglingPausesTheSession() {
        val state = shell()
        val s = session()
        state.toggleHelp()
        s.syncOverlays(state)
        assertTrue(GameSession.Pause.HelpOpen in s.pauses)
        s.onFrame(0); s.onFrame(100)
        assertEquals(0, s.machine.ticks)
        state.toggleHelp()
        s.syncOverlays(state)
        assertFalse(s.paused)
        s.onFrame(200); s.onFrame(214)
        assertEquals(1, s.machine.ticks)
    }

    @Test
    fun settingsAndDebugPauseToo() {
        val state = shell()
        val s = session()
        state.toggleSettings(); state.toggleDebug()
        s.syncOverlays(state)
        assertEquals(setOf(GameSession.Pause.SettingsOpen, GameSession.Pause.DebugOpen), s.pauses)
    }

    @Test
    fun touchSkipTapsEnterInAttract() {
        val s = session()
        s.machine.context = InputContext.Attract
        s.post(GameAction.Skip)
        s.onFrame(0); s.onFrame(14)
        assertEquals(0x0D, s.machine.keyboard.read())
    }

    @Test
    fun textEntryVisibility() {
        assertTrue(textEntryVisible(InputContext.CopyProtection, touch = true))
        assertFalse(textEntryVisible(InputContext.CopyProtection, touch = false))
        assertFalse(textEntryVisible(InputContext.Attract, touch = true))
    }

    @Test
    fun textEditsBecomeCharAndBackspace() {
        assertEquals(listOf(GameAction.Char('a'.code), GameAction.Char('B'.code)), textEntryActions("", "aB"))
        assertEquals(listOf(GameAction.Backspace), textEntryActions("abc", "ab"))
        assertEquals(listOf(GameAction.Backspace, GameAction.Char('x'.code)), textEntryActions("ab", "ax"))
        assertEquals(emptyList(), textEntryActions("ab", "ab"))
    }

    @Test
    fun textEntryDoesNotPauseAndReachesTheKeyboard() {
        val state = shell(touch = true)
        val s = session()
        s.syncOverlays(state)
        assertFalse(s.paused)
        textEntryActions("", "q").forEach(s::post)
        s.post(GameAction.Confirm)
        // One queued event per tick.
        s.onFrame(0); s.onFrame(14); s.onFrame(28)
        assertEquals('q'.code, s.machine.keyboard.read())
        assertEquals(0x0D, s.machine.keyboard.read())
    }

    @Test
    fun focusedFieldOwnsTextKeysOnly() {
        assertTrue(isTextEditKey(Key.A, ctrl = false, alt = false))
        assertTrue(isTextEditKey(Key.Spacebar, ctrl = false, alt = false))
        assertTrue(isTextEditKey(Key.Backspace, ctrl = false, alt = false))
        // Esc and Enter stay game keys (Q-BOOT-02 Esc accepts); Ctrl+S toggles sound.
        assertFalse(isTextEditKey(Key.Escape, ctrl = false, alt = false))
        assertFalse(isTextEditKey(Key.Enter, ctrl = false, alt = false))
        assertFalse(isTextEditKey(Key.S, ctrl = true, alt = false))
        assertFalse(isTextEditKey(Key.F1, ctrl = false, alt = false))
    }
}
