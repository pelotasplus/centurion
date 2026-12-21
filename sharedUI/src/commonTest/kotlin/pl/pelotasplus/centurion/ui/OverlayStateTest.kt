package pl.pelotasplus.centurion.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.readLine
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.Binding
import pl.pelotasplus.centurion.input.Bindings
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.MapOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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

    @Test
    fun saveDescriptionTextEntryVisibilityAndLabel() {
        assertTrue(textEntryVisible(InputContext.SaveDescription, touch = true))
        assertFalse(textEntryVisible(InputContext.SaveDescription, touch = false))
        assertEquals("Save description", textEntryLabel(InputContext.SaveDescription))
        assertEquals("Answer", textEntryLabel(InputContext.CopyProtection))
        assertEquals(MAX_SAVE_DESC_CHARS, maxFieldChars(InputContext.SaveDescription))
        assertEquals(MAX_FIELD_CHARS, maxFieldChars(InputContext.CopyProtection))
        assertEquals("Save description", contextLabel(InputContext.SaveDescription))
        val bindings = helpBindings(InputContext.SaveDescription)
        assertTrue(Binding("Enter", "save (empty -> Untitled)") in bindings)
        assertTrue(Binding("Esc", "cancel") in bindings)
    }

    @Test
    fun saveDescriptionTouchActions() {
        assertEquals(listOf(TYPE_DESCRIPTION, OK, CANCEL), overlayActions(InputContext.SaveDescription, touch = true))
        assertEquals(emptyList(), overlayActions(InputContext.SaveDescription, touch = false))
    }

    @Test
    fun saveDescriptionSanitizesTo48Chars() {
        val capped = sanitizeFieldEdit(TextFieldValue("a".repeat(100)), MAX_SAVE_DESC_CHARS)
        assertEquals(48, capped.text.length)
        assertEquals("a".repeat(48), capped.text)
        assertEquals(
            TextFieldValue("Rom", TextRange(3)),
            sanitizeFieldEdit(TextFieldValue("Rom\u00B4\u00E9\n", TextRange(6)), MAX_SAVE_DESC_CHARS),
        )
        assertEquals(20, sanitizeFieldEdit(TextFieldValue("a".repeat(100))).text.length)
    }

    private fun saveDescDs(initial: String) = TestSessions.keypadDs().apply {
        w16(0x9B56, 0x2000)
        w16(0x9B58, 0x2060)
        w16(0x9B5A, 0x2100)
        w8(0x9B5C, 8)
        w8(0x9B5D, 3)
        w8(0x9B5E, 1)
        w8(0x9B5F, 0)
        for (i in 0 until 96) w8(0x2000 + i, 7)
        "$initial\u0000".forEachIndexed { i, c -> w8(0xA8F0 + i, c.code) }
    }

    @Test
    fun saveDescriptionOverlayDrivesReadLineViaPostTick() {
        val ds = saveDescDs("Falcon")
        var readResult: Int? = null
        val session = GameSession(
            LoadResult.Ready(emptyMap()),
            BootOptions(biosTicks = 4),
            machineFactory = { _, _ -> GameMachine(ds, TestSessions.assets) },
            script = { m ->
                m.context = InputContext.SaveDescription
                readResult = readLine(m, StringBuilder("Falcon"), 0x41, 0x3F, 48, 0xD5, dsAddr = 0xA8F0)
                BootOutcome.Exit(0)
            },
        )
        val m = session.machine
        var nowMs = 0L
        session.onFrame(nowMs)
        fun drain() {
            var frames = 0
            while (!m.inputIdle && frames < 60) {
                nowMs += 14L
                session.onFrame(nowMs)
                frames++
            }
            assertTrue(m.inputIdle, "expected queued input to drain within 60 frames")
        }

        assertEquals(InputContext.SaveDescription, m.context)
        assertEquals(48, m.lineMaxChars)
        var field = reconcileField(TextFieldValue(), m.lineInput, m.inputIdle)
        assertEquals(TextFieldValue("Falcon", TextRange(6)), field)

        val addTwo = textEntryActions("Falcon", "Falcon2")
        assertEquals(listOf(GameAction.Char('2'.code)), addTwo)
        addTwo.forEach(session::post)
        field = TextFieldValue("Falcon2", TextRange(7))
        drain()
        assertEquals("Falcon2", ds.cstr(0xA8F0))
        field = reconcileField(field, m.lineInput, m.inputIdle)
        assertEquals("Falcon2", field.text)

        val trimToFalc = textEntryActions("Falcon2", "Falc")
        assertEquals(List(3) { GameAction.Backspace }, trimToFalc)
        trimToFalc.forEach(session::post)
        field = TextFieldValue("Falc", TextRange(4))
        drain()
        assertEquals("Falc", ds.cstr(0xA8F0))
        field = reconcileField(field, m.lineInput, m.inputIdle)
        assertEquals("Falc", field.text)

        val pasted = sanitizeFieldEdit(TextFieldValue("Falc" + "M".repeat(40), TextRange(44)), m.lineMaxChars)
        assertEquals(44, pasted.text.length)
        val pasteActions = textEntryActions("Falc", pasted.text)
        assertEquals(List(40) { GameAction.Char('M'.code) }, pasteActions)
        pasteActions.forEach(session::post)
        assertFalse(m.inputIdle)
        assertEquals("Falc", ds.cstr(0xA8F0))
        assertEquals(pasted, reconcileField(pasted, m.lineInput, m.inputIdle))
        field = pasted
        drain()
        val expectedCapped = "Falc" + "M".repeat(22)
        assertEquals(26, expectedCapped.length)
        assertEquals(expectedCapped, m.lineInput)
        assertEquals(expectedCapped, ds.cstr(0xA8F0))
        field = reconcileField(field, m.lineInput, m.inputIdle)
        assertEquals(TextFieldValue(expectedCapped, TextRange(26)), field)

        session.post(GameAction.Confirm)
        drain()
        assertEquals(-1, readResult)
        assertNull(m.lineInput)
        assertEquals(0, m.lineMaxChars)
    }

    @Test
    fun saveDescriptionOverlayCancelViaPostTick() {
        val ds = saveDescDs("Falcon")
        var readResult: Int? = null
        val session = GameSession(
            LoadResult.Ready(emptyMap()),
            BootOptions(biosTicks = 4),
            machineFactory = { _, _ -> GameMachine(ds, TestSessions.assets) },
            script = { m ->
                m.context = InputContext.SaveDescription
                readResult = readLine(m, StringBuilder("Falcon"), 0x41, 0x3F, 48, 0xD5, dsAddr = 0xA8F0)
                BootOutcome.Exit(0)
            },
        )
        val m = session.machine
        var nowMs = 0L
        session.onFrame(nowMs)
        fun drain() {
            var frames = 0
            while (!m.inputIdle && frames < 60) {
                nowMs += 14L
                session.onFrame(nowMs)
                frames++
            }
            assertTrue(m.inputIdle, "expected queued input to drain within 60 frames")
        }

        assertEquals(InputContext.SaveDescription, m.context)
        assertEquals(TextFieldValue("Falcon", TextRange(6)), reconcileField(TextFieldValue(), m.lineInput, m.inputIdle))

        textEntryActions("Falcon", "Falc").forEach(session::post)
        drain()
        assertEquals("Falc", ds.cstr(0xA8F0))

        session.post(GameAction.Cancel)
        drain()
        assertEquals(0, readResult)
        assertEquals("Falc", ds.cstr(0xA8F0))
        assertNull(m.lineInput)
        assertEquals(0, m.lineMaxChars)
    }

    @Test
    fun landBattleTouchActionsAndBindings() {
        assertEquals("Land battle", contextLabel(InputContext.LandBattle))
        val bindings = helpBindings(InputContext.LandBattle)
        assertTrue(Binding("F1", "help") in bindings)
        assertTrue(Binding("S", "show all orders") in bindings)
        assertTrue(Binding("M", "melee / release cohort") in bindings)
        assertTrue(Binding("R", "retreat / run away") in bindings)
        assertTrue(Binding("D, Esc", "done (resume battle)") in bindings)
        assertTrue(Binding("no mouse: arrows", "move pointer / target") in bindings)
        assertEquals(
            listOf(COMMAND, ORDERS, MELEE, RETREAT, DONE),
            overlayActions(InputContext.LandBattle, touch = true),
        )
        assertEquals(emptyList(), overlayActions(InputContext.LandBattle, touch = false))
        assertTrue(touchUsesDirectDrag(InputContext.LandBattle))
        assertFalse(touchUsesDirectDrag(InputContext.StrategicMap))
        assertFalse(touchUsesDirectDrag(InputContext.Attract))
        assertFalse(touchUsesDirectDrag(InputContext.CopyProtection))
        assertFalse(touchUsesDirectDrag(InputContext.SaveDescription))
    }

    @Test
    fun landBattleTouchButtonsFlowThroughPostTick() {
        val s = session()
        s.machine.context = InputContext.LandBattle
        val actions = listOf(COMMAND, ORDERS, MELEE, RETREAT, DONE).map { label ->
            requireNotNull(landBattleTouchAction(label)) { "missing action for $label" }
        }
        assertEquals(
            listOf(
                GameAction.Char(' '.code),
                GameAction.Hotkey('S'),
                GameAction.Hotkey('M'),
                GameAction.Hotkey('R'),
                GameAction.Hotkey('D'),
            ),
            actions,
        )
        actions.forEach(s::post)
        // Nothing reaches PcKeyboard until ticks run (post -> tick() replay contract).
        assertEquals(0, s.machine.keyboard.pending())
        s.onFrame(0)
        for (i in 1..actions.size) s.onFrame(i * 14L)
        assertEquals(' '.code, s.machine.keyboard.read())
        assertEquals('S'.code, s.machine.keyboard.read())
        assertEquals('M'.code, s.machine.keyboard.read())
        assertEquals('R'.code, s.machine.keyboard.read())
        assertEquals('D'.code, s.machine.keyboard.read())
        assertEquals(0, s.machine.keyboard.read())
    }

    @Test
    fun landBattleDirectTouchDragAndContextTransitions() {
        val buttons = PointerButtons()
        val touch = TouchPress()

        // 1. Direct touch-drag in LandBattle fires left press/release immediately without 500 ms hold.
        assertEquals(
            listOf(GameAction.PointerButton(1, true)),
            routeTouchPointer(
                InputContext.LandBattle,
                pressed = true,
                previousPressed = false,
                inside = true,
                uptimeMillis = 100L,
                buttons = buttons,
                touch = touch,
            ),
        )
        assertNull(touch.dueAt)
        assertEquals(
            emptyList(),
            routeTouchPointer(
                InputContext.LandBattle,
                pressed = true,
                previousPressed = true,
                inside = true,
                uptimeMillis = 120L,
                buttons = buttons,
                touch = touch,
            ),
        )
        assertEquals(
            listOf(GameAction.PointerButton(1, false)),
            routeTouchPointer(
                InputContext.LandBattle,
                pressed = false,
                previousPressed = true,
                inside = false,
                uptimeMillis = 150L,
                buttons = buttons,
                touch = touch,
            ),
        )

        // 2. Pending map long-press timeout firing after entering LandBattle is cleared (no spurious right-click).
        assertEquals(
            emptyList(),
            routeTouchPointer(
                InputContext.StrategicMap,
                pressed = true,
                previousPressed = false,
                inside = true,
                uptimeMillis = 1000L,
                buttons = buttons,
                touch = touch,
            ),
        )
        val due = requireNotNull(touch.dueAt)
        assertEquals(emptyList(), pollTouchTimeout(InputContext.LandBattle, due, touch))
        assertNull(touch.dueAt)

        // 3. Pending map press followed by touch event in LandBattle clears TouchPress and routes via PointerButtons.
        routeTouchPointer(
            InputContext.StrategicMap,
            pressed = true,
            previousPressed = false,
            inside = true,
            uptimeMillis = 2000L,
            buttons = buttons,
            touch = touch,
        )
        assertEquals(2500L, touch.dueAt)
        assertEquals(
            listOf(GameAction.PointerButton(1, true)),
            routeTouchPointer(
                InputContext.LandBattle,
                pressed = true,
                previousPressed = true,
                inside = true,
                uptimeMillis = 2100L,
                buttons = buttons,
                touch = touch,
            ),
        )
        assertNull(touch.dueAt)

        // 4. Finger held in LandBattle and released after returning to StrategicMap drains left button 1.
        val s = TestSessions.session(TestSessions::keypadDs)
        s.machine.context = InputContext.LandBattle
        val b2 = PointerButtons()
        val t2 = TouchPress()
        routeTouchPointer(
            InputContext.LandBattle,
            pressed = true,
            previousPressed = false,
            inside = true,
            uptimeMillis = 3000L,
            buttons = b2,
            touch = t2,
        ).forEach(s::hostPointer)
        s.onFrame(0); s.onFrame(14)
        assertEquals(1, s.machine.mouse.buttons)

        s.machine.context = InputContext.StrategicMap
        val releaseEdges = routeTouchPointer(
            InputContext.StrategicMap,
            pressed = false,
            previousPressed = true,
            inside = true,
            uptimeMillis = 3100L,
            buttons = b2,
            touch = t2,
        )
        assertEquals(listOf(GameAction.PointerButton(1, false)), releaseEdges)
        releaseEdges.forEach(s::hostPointer)
        s.onFrame(28)
        assertEquals(0, s.machine.mouse.buttons)

        // 5. StrategicMap long-press right-click (Q-INPUT-03) and short tap still work unchanged.
        assertEquals(
            emptyList(),
            routeTouchPointer(
                InputContext.StrategicMap,
                pressed = true,
                previousPressed = false,
                inside = true,
                uptimeMillis = 4000L,
                buttons = b2,
                touch = t2,
            ),
        )
        assertEquals(
            listOf(GameAction.PointerButton(2, true), GameAction.PointerButton(2, false)),
            pollTouchTimeout(InputContext.StrategicMap, requireNotNull(t2.dueAt), t2),
        )
        assertEquals(
            emptyList(),
            routeTouchPointer(
                InputContext.StrategicMap,
                pressed = false,
                previousPressed = true,
                inside = true,
                uptimeMillis = 4600L,
                buttons = b2,
                touch = t2,
            ),
        )
        assertEquals(
            emptyList(),
            routeTouchPointer(
                InputContext.StrategicMap,
                pressed = true,
                previousPressed = false,
                inside = true,
                uptimeMillis = 5000L,
                buttons = b2,
                touch = t2,
            ),
        )
        assertEquals(
            listOf(GameAction.PointerButton(1, true), GameAction.PointerButton(1, false)),
            routeTouchPointer(
                InputContext.StrategicMap,
                pressed = false,
                previousPressed = true,
                inside = true,
                uptimeMillis = 5100L,
                buttons = b2,
                touch = t2,
            ),
        )
    }
}
