package pl.pelotasplus.centurion.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.Binding
import pl.pelotasplus.centurion.input.Bindings
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.strategic.MapOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OverlayStateTest {
    private val noData = object : DataSource {
        override fun read(name: String): ByteArray? = null
        override fun list(): List<String> = emptyList()
    }

    private fun shell(touch: Boolean = false) = ShellState(noData, "x", touchControls = touch) { LoadResult.Ready(emptyMap()) }

    private fun session() = TestSessions.session()

    @Test
    fun touchActionsPerContext() {
        assertEquals(listOf("Skip"), overlayActions(InputContext.Attract, touch = true))
        assertEquals(emptyList(), overlayActions(InputContext.Attract, touch = false))
        assertTrue("Type answer" in overlayActions(InputContext.CopyProtection, touch = true))
        assertTrue("OK" in overlayActions(InputContext.CopyProtection, touch = true))
        assertEquals(emptyList(), overlayActions(InputContext.CopyProtection, touch = false))
        assertEquals(emptyList(), overlayActions(InputContext.StrategicMap, touch = false))
    }

    @Test
    fun Q_TOUCH_01_noListButtons() {
        assertEquals(listOf(RIGHT_CLICK, MENU), overlayActions(InputContext.StrategicMap, touch = true))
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
        assertTrue(isTextEditKey(Key.A, 'a'.code, ctrl = false, alt = false))
        assertTrue(isTextEditKey(Key.Spacebar, ' '.code, ctrl = false, alt = false))
        assertTrue(isTextEditKey(Key.Backspace, 0, ctrl = false, alt = false))
        // Esc and Enter stay game keys (Q-BOOT-02 Esc accepts); Ctrl+S toggles sound.
        assertFalse(isTextEditKey(Key.Escape, 0, ctrl = false, alt = false))
        assertFalse(isTextEditKey(Key.Enter, 0, ctrl = false, alt = false))
        assertFalse(isTextEditKey(Key.S, 0x13, ctrl = true, alt = false))
        assertFalse(isTextEditKey(Key.F1, 0, ctrl = false, alt = false))
    }

    @Test
    fun numpadDigitsAreTextKeysOnlyWithNumLock() {
        // NumLock on: the host reports the digit; the field types it, so the game must not get the key too.
        assertTrue(isTextEditKey(Key.NumPad5, '5'.code, ctrl = false, alt = false))
        assertTrue(isTextEditKey(Key.NumPadDot, '.'.code, ctrl = false, alt = false))
        // NumLock off: keypad navigation stays a game key.
        assertFalse(isTextEditKey(Key.NumPad5, 0, ctrl = false, alt = false))
        assertFalse(isTextEditKey(Key.NumPad5, '5'.code, ctrl = true, alt = false))
    }

    @Test
    fun fieldFollowsTheGameBufferOnceInputDrains() {
        val typed = TextFieldValue("MMMMMMMMMMMMMMMM", TextRange(16))
        // Width cap kept 15: snap back with the caret at the end.
        assertEquals(TextFieldValue("MMMMMMMMMMMMMMM", TextRange(15)), reconcileField(typed, "MMMMMMMMMMMMMMM", idle = true))
        // Queued actions not applied yet: leave the field alone.
        assertEquals(typed, reconcileField(typed, "MMM", idle = false))
        // Not reading a line: leave it.
        assertEquals(typed, reconcileField(typed, null, idle = true))
        // Hardware typing before the field mounted.
        assertEquals(TextFieldValue("ab", TextRange(2)), reconcileField(TextFieldValue(""), "ab", idle = true))
        // Same text: keep the user's selection.
        val sel = TextFieldValue("ab", TextRange(0, 1))
        assertEquals(sel, reconcileField(sel, "ab", idle = true))
        // IME composing: do not fight it.
        val composing = TextFieldValue("ab", TextRange(2), composition = TextRange(1, 2))
        assertEquals(composing, reconcileField(composing, "a", idle = true))
    }

    @Test
    fun fieldEditsAreClampedToPrintableAsciiAndLineLength() {
        // Dead key / non-ASCII: dropped by ActionInjector, so it must never reach the field (would turn into a Backspace later).
        assertEquals(TextFieldValue("Rom", TextRange(3)), sanitizeFieldEdit(TextFieldValue("Rom\u00B4", TextRange(4), composition = TextRange(3, 4))))
        assertEquals(emptyList(), textEntryActions("Rom", sanitizeFieldEdit(TextFieldValue("Rom\u00B4", TextRange(4))).text))
        // Paste is bounded to readLine's 20 chars: no multi-second queue stall.
        assertEquals("a".repeat(MAX_FIELD_CHARS), sanitizeFieldEdit(TextFieldValue("a".repeat(1000))).text)
        // Clean edits pass through untouched (selection/composition kept).
        val ok = TextFieldValue("ab", TextRange(1), composition = TextRange(0, 2))
        assertEquals(ok, sanitizeFieldEdit(ok))
    }

    @Test
    fun fieldEditsWhilePausedAreDropped() {
        val state = shell(touch = true)
        val s = session()
        state.toggleHelp()
        s.syncOverlays(state)
        assertFalse(textEntryEnabled(s))
        state.toggleHelp()
        s.syncOverlays(state)
        assertTrue(textEntryEnabled(s))
        for (reason in listOf(GameSession.Pause.UserPaused, GameSession.Pause.FocusLost)) {
            s.setPaused(reason, true)
            assertFalse(textEntryEnabled(s), "$reason")
            s.setPaused(reason, false)
            assertTrue(textEntryEnabled(s))
        }
    }

    @Test
    fun helpTitleIsReadable() {
        assertEquals("Copy protection", contextLabel(InputContext.CopyProtection))
        assertEquals("Strategic map", contextLabel(InputContext.StrategicMap))
    }

    @Test
    fun strategicMapBindings() {
        val actions = Bindings.forContext(InputContext.StrategicMap).map { it.action }
        assertTrue("End Turn" in actions)
        assertTrue("Game Control Menu" in actions)
        val rows = Bindings.forContext(InputContext.StrategicMap)
        assertTrue(Binding("panel: Esc, C", "leave panel") in rows)
        val moves = listOf(
            Binding("move: click a marked place", "move there"),
            Binding("move: Esc, own place", "stay"),
            Binding("ships: click + / - (held repeats)", "count"),
            Binding("ships, no mouse: Up / Down; Enter, Space, +", "count; buy"),
        )
        val at = rows.indexOf(moves[0])
        assertTrue(at > rows.indexOf(Binding("lists: click, no mouse: Space", "continue")), "after the panel rows")
        assertEquals(moves, rows.subList(at, at + 4))
    }

    @Test
    fun gameOverTitles() {
        assertEquals("Quit", gameOverTitle(BootOutcome.GameOver(MapOutcome.Quit)))
        assertEquals("The Roman Empire Has Fallen", gameOverTitle(BootOutcome.GameOver(MapOutcome.Fallen)))
        assertEquals("Victory", gameOverTitle(BootOutcome.GameOver(MapOutcome.Victory)))
        assertEquals("Quit", gameOverTitle(BootOutcome.Exit(1)))
    }
}
