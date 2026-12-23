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
import pl.pelotasplus.centurion.input.InputRules
import pl.pelotasplus.centurion.input.ScanCodes
import pl.pelotasplus.centurion.input.Steering
import pl.pelotasplus.centurion.input.rules
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.MapOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OverlayStateTest {
    private val noData = object : DataSource {
        override fun read(name: String): ByteArray? = null
        override fun list(): List<String> = emptyList()
    }

    private fun shell(touch: Boolean = false) = ShellState(noData, "x", MemorySettingsStore(Settings(touchControls = touch))) { LoadResult.Ready(emptyMap()) }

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
        for (context in InputContext.entries) {
            assertEquals(1, helpBindings(context).count { it == Binding("Ctrl+S", "sound on / off") }, "$context")
        }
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

    @Test
    fun seaDuelTouchActionsAndBindings() {
        assertEquals("Sea duel", contextLabel(InputContext.SeaDuel))
        val bindings = helpBindings(InputContext.SeaDuel)
        assertTrue(Binding("F1", "help") in bindings)
        assertTrue(Binding("Up / Down (W / S)", "increase / decrease oars") in bindings)
        assertTrue(Binding("Left / Right (A / D)", "turn port / starboard") in bindings)
        assertTrue(Binding("Space, Insert", "fire pot") in bindings)
        assertTrue(Binding("Enter, +", "grapple & board") in bindings)
        assertTrue(Binding("r (lowercase)", "retreat") in bindings)
        assertTrue(Binding("T, Q, G / Y, N / Esc", "flagship menu / tides / cancel") in bindings)
        assertTrue(Binding("click or any key", "skip intro / dismiss boxes") in bindings)

        assertEquals(
            listOf(OAR_UP, OAR_DOWN, TURN_LEFT, TURN_RIGHT, FIRE_POT, GRAPPLE, RETREAT),
            overlayActions(InputContext.SeaDuel, touch = true),
        )
        assertEquals(emptyList(), overlayActions(InputContext.SeaDuel, touch = false))
        assertFalse(touchUsesDirectDrag(InputContext.SeaDuel))

        assertEquals(8, seaDuelDirectionBits(OAR_UP))
        assertEquals(4, seaDuelDirectionBits(OAR_DOWN))
        assertEquals(2, seaDuelDirectionBits(TURN_LEFT))
        assertEquals(1, seaDuelDirectionBits(TURN_RIGHT))
        assertNull(seaDuelDirectionBits(FIRE_POT))
        assertNull(seaDuelDirectionBits(GRAPPLE))
        assertNull(seaDuelDirectionBits(RETREAT))

        // Context-scoped RETREAT: LandBattle stays Hotkey('R'), SeaDuel emits lowercase Char('r'.code) (Q-NAVAL-08).
        assertEquals(GameAction.Hotkey('R'), landBattleTouchAction(RETREAT))
        assertEquals(GameAction.Char(' '.code), seaDuelTapAction(FIRE_POT))
        assertEquals(GameAction.Confirm, seaDuelTapAction(GRAPPLE))
        assertEquals(GameAction.Char('r'.code), seaDuelTapAction(RETREAT))
        assertNull(seaDuelTapAction(OAR_UP))
        assertNull(seaDuelTapAction(COMMAND))
    }

    @Test
    fun seaDuelTouchButtonsFlowThroughPostTick() {
        val s = TestSessions.session(TestSessions::keypadDs)
        s.machine.context = InputContext.SeaDuel
        var nowMs = 0L
        s.onFrame(nowMs)
        fun tickOnce() {
            nowMs += 14L
            s.onFrame(nowMs)
        }

        // Holdable steering/oar buttons drive DS:00A2 strictly via post -> onFrame.
        for ((label, expectedBit) in listOf(OAR_UP to 8, OAR_DOWN to 4, TURN_LEFT to 2, TURN_RIGHT to 1)) {
            val bits = requireNotNull(seaDuelDirectionBits(label))
            assertEquals(expectedBit, bits, label)
            s.post(GameAction.Direction(bits, pressed = true))
            assertEquals(0, s.machine.ds.u8(0xA2), "$label must not mutate DS:00A2 before tick")
            tickOnce()
            assertEquals(expectedBit, s.machine.ds.u8(0xA2), "$label press sets DS:00A2")
            s.post(GameAction.Direction(bits, pressed = false))
            tickOnce()
            assertEquals(0, s.machine.ds.u8(0xA2), "$label release clears DS:00A2")
        }

        // Pausing drains heldDirections directly to machine.post even though post() ignores actions while paused.
        s.post(GameAction.Direction(8, pressed = true))
        s.post(GameAction.Direction(1, pressed = true))
        tickOnce()
        tickOnce()
        assertEquals(9, s.machine.ds.u8(0xA2))
        s.setPaused(GameSession.Pause.UserPaused, true)
        // Ignored while paused:
        s.post(GameAction.Direction(8, pressed = false))
        s.post(GameAction.Char(' '.code))
        s.setPaused(GameSession.Pause.UserPaused, false)
        // Two held directions drain one event per tick on resume.
        nowMs += 14L
        s.onFrame(nowMs) // first unpaused frame resets lastMillis
        tickOnce()
        tickOnce()
        assertEquals(0, s.machine.ds.u8(0xA2), "pause drained heldDirections and cleared DS:00A2")
        assertEquals(0, s.machine.keyboard.read(), "action posted while paused was dropped")

        // Context exit away from SeaDuel also drains heldDirections in onFrame.
        s.post(GameAction.Direction(4, pressed = true))
        tickOnce()
        assertEquals(4, s.machine.ds.u8(0xA2))
        s.machine.context = InputContext.StrategicMap
        tickOnce()
        assertEquals(0, s.machine.ds.u8(0xA2), "leaving SeaDuel drained heldDirections")

        // Tap actions: Fire -> ' ', Grapple -> 0x0D, Retreat -> lowercase 'r' (0x72, NOT 0x52).
        s.machine.keyboard.flush()
        s.machine.context = InputContext.SeaDuel
        val tapActions = listOf(FIRE_POT, GRAPPLE, RETREAT).map { requireNotNull(seaDuelTapAction(it)) }
        tapActions.forEach(s::post)
        assertEquals(0, s.machine.keyboard.pending(), "tap actions queued until tick")
        repeat(tapActions.size) { tickOnce() }
        assertEquals(' '.code, s.machine.keyboard.read())
        assertEquals(0x0D, s.machine.keyboard.read())
        val retreatKey = s.machine.keyboard.read()
        assertEquals(0x72, retreatKey, "SeaDuel Retreat must queue lowercase 'r' (0x72)")
        assertNotEquals(0x52, retreatKey, "SeaDuel Retreat must NOT queue uppercase 'R' (0x52)")
        assertEquals(0, s.machine.keyboard.read())
    }

    @Test
    fun seaDuelWasdRemapAndPauseAndContextExitRelease() {
        val wScan = ScanCodes.of('w')!!
        val sScan = ScanCodes.of('s')!!
        val aScan = ScanCodes.of('a')!!
        val dScan = ScanCodes.of('d')!!

        // Pure helper checks: W/S/A/D map only in SeaDuel without Ctrl/Alt.
        val wDown = GameAction.Key(wScan, 'w'.code, pressed = true)
        val sDown = GameAction.Key(sScan, 's'.code, pressed = true)
        val aDown = GameAction.Key(aScan, 'a'.code, pressed = true)
        val dDown = GameAction.Key(dScan, 'd'.code, pressed = true)
        assertEquals(GameAction.Key(ScanCodes.KP8_UP, 0, pressed = true), wasdDirectionRemap(InputContext.SeaDuel, false, wDown))
        assertEquals(GameAction.Key(ScanCodes.KP2_DOWN, 0, pressed = true), wasdDirectionRemap(InputContext.SeaDuel, false, sDown))
        assertEquals(GameAction.Key(ScanCodes.KP4_LEFT, 0, pressed = true), wasdDirectionRemap(InputContext.SeaDuel, false, aDown))
        assertEquals(GameAction.Key(ScanCodes.KP6_RIGHT, 0, pressed = true), wasdDirectionRemap(InputContext.SeaDuel, false, dDown))

        // Do NOT remap in StrategicMap or LandBattle.
        for (ctx in listOf(InputContext.StrategicMap, InputContext.LandBattle)) {
            assertEquals(wDown, wasdDirectionRemap(ctx, false, wDown), "$ctx W")
            assertEquals(sDown, wasdDirectionRemap(ctx, false, sDown), "$ctx S")
            assertEquals(aDown, wasdDirectionRemap(ctx, false, aDown), "$ctx A")
            assertEquals(dDown, wasdDirectionRemap(ctx, false, dDown), "$ctx D")
        }

        // Do NOT intercept Ctrl+S / Alt+S or T/Q/G/Y/N/r.
        val ctrlS = GameAction.Key(sScan, 0x13, pressed = true, biosFlags = HostKeys.FLAG_CTRL)
        val altS = GameAction.Key(sScan, 0, pressed = true, biosFlags = HostKeys.FLAG_ALT)
        assertEquals(ctrlS, wasdDirectionRemap(InputContext.SeaDuel, false, ctrlS))
        assertEquals(altS, wasdDirectionRemap(InputContext.SeaDuel, false, altS))
        for (ch in listOf('t', 'q', 'g', 'y', 'n', 'r')) {
            val k = GameAction.Key(ScanCodes.of(ch)!!, ch.code, pressed = true)
            assertEquals(k, wasdDirectionRemap(InputContext.SeaDuel, false, k), "SeaDuel must not remap '$ch'")
        }

        // Held physical key reuses its first-press mapping on repeats and key-up regardless of context or Ctrl/Alt.
        val wUp = GameAction.Key(wScan, 0, pressed = false)
        assertEquals(
            GameAction.Key(ScanCodes.KP8_UP, 0, pressed = false),
            wasdDirectionRemap(InputContext.StrategicMap, false, wUp, heldKeys = mapOf(wScan to ScanCodes.KP8_UP)),
        )
        assertEquals(
            wUp,
            wasdDirectionRemap(InputContext.StrategicMap, false, wUp, heldKeys = mapOf(wScan to wScan)),
        )
        assertEquals(
            GameAction.Key(ScanCodes.KP2_DOWN, 0, pressed = true, biosFlags = HostKeys.FLAG_CTRL),
            wasdDirectionRemap(InputContext.SeaDuel, false, ctrlS, heldKeys = mapOf(sScan to ScanCodes.KP2_DOWN)),
        )
        assertEquals(
            sDown,
            wasdDirectionRemap(InputContext.SeaDuel, false, sDown, heldKeys = mapOf(sScan to sScan)),
        )

        // End-to-end GameSession checks.
        val session = TestSessions.session(TestSessions::keypadDs)
        var nowMs = 0L
        session.onFrame(nowMs)
        fun tickOnce() {
            nowMs += 14L
            session.onFrame(nowMs)
        }
        fun hostKey(key: Key, cp: Int, pressed: Boolean, ctrl: Boolean = false, alt: Boolean = false) {
            val mapped = HostKeys.map(key, cp, pressed, ctrl = ctrl, alt = alt) as HostInput.Game
            session.hostKey(mapped.key)
        }

        // 1. In SeaDuel, W/S/A/D drive DS:00A2 bits 8/4/2/1 and leave no ASCII keys.
        session.machine.context = InputContext.SeaDuel
        for ((k, ch, bit) in listOf(
            Triple(Key.W, 'w', 8),
            Triple(Key.S, 's', 4),
            Triple(Key.A, 'a', 2),
            Triple(Key.D, 'd', 1),
        )) {
            hostKey(k, ch.code, pressed = true)
            tickOnce()
            assertEquals(bit, session.machine.ds.u8(0xA2), "SeaDuel $ch press -> bit $bit")
            assertEquals(0, session.machine.keyboard.read(), "SeaDuel $ch has ascii=0")
            hostKey(k, 0, pressed = false)
            tickOnce()
            assertEquals(0, session.machine.ds.u8(0xA2), "SeaDuel $ch release -> 0")
        }

        // 2. Ctrl+S toggles sound (DS:3EE9) and Alt+S does not set DS:00A2; T/Q/G/Y/N/r pass through intact.
        val soundBefore = session.machine.ds.u8(0x3EE9)
        hostKey(Key.S, 's'.code, pressed = true, ctrl = true)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "Ctrl+S must not steer")
        assertEquals(soundBefore xor 0xFF, session.machine.ds.u8(0x3EE9), "Ctrl+S toggled sound")
        hostKey(Key.S, 0, pressed = false, ctrl = true)
        tickOnce()

        hostKey(Key.S, 's'.code, pressed = true, alt = true)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "Alt+S must not steer")
        hostKey(Key.S, 0, pressed = false, alt = true)
        tickOnce()

        for ((k, ch) in listOf(
            Key.T to 't',
            Key.Q to 'q',
            Key.G to 'g',
            Key.Y to 'y',
            Key.N to 'n',
            Key.R to 'r',
        )) {
            hostKey(k, ch.code, pressed = true)
            tickOnce()
            assertEquals(ch.code, session.machine.keyboard.read(), "SeaDuel $ch passes through")
            hostKey(k, 0, pressed = false)
            tickOnce()
        }

        // 3. In StrategicMap and LandBattle, W/A/S/D do NOT drive DS:00A2 and deliver ASCII.
        for (ctx in listOf(InputContext.StrategicMap, InputContext.LandBattle)) {
            session.machine.context = ctx
            hostKey(Key.W, 'w'.code, pressed = true)
            tickOnce()
            assertEquals(0, session.machine.ds.u8(0xA2), "$ctx W must not set DS:00A2")
            assertEquals('w'.code, session.machine.keyboard.read(), "$ctx W delivers ASCII")
            hostKey(Key.W, 0, pressed = false)
            tickOnce()
        }

        // 4. Pause releases remapped W cleanly.
        session.machine.context = InputContext.SeaDuel
        tickOnce()
        hostKey(Key.W, 'w'.code, pressed = true)
        tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2))
        session.setPaused(GameSession.Pause.FocusLost, true)
        session.setPaused(GameSession.Pause.FocusLost, false)
        nowMs += 14L
        session.onFrame(nowMs)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "pause released remapped W")

        // 5a. Key-up after context changes to StrategicMap (before onFrame) releases KP8_UP directly from hostKey,
        // without relying on checkContextExit() masking a missing release.
        hostKey(Key.W, 'w'.code, pressed = true)
        tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2))
        session.machine.keyboard.flush()
        assertTrue(session.machine.inputIdle)
        session.machine.context = InputContext.StrategicMap
        hostKey(Key.W, 0, pressed = false)
        assertFalse(session.machine.inputIdle, "hostKey(W up) itself must queue KP8_UP release before onFrame")
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "W release after leaving SeaDuel cleared DS:00A2 in 1 tick")
        assertTrue(session.machine.inputIdle, "no duplicate release queued by checkContextExit")

        // 5b. Context exit from SeaDuel to StrategicMap while key is still held: onFrame drains releaseHeld().
        session.machine.context = InputContext.SeaDuel
        tickOnce()
        hostKey(Key.A, 'a'.code, pressed = true)
        tickOnce()
        assertEquals(2, session.machine.ds.u8(0xA2))
        session.machine.context = InputContext.StrategicMap
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "onFrame context exit cleared remapped A before key-up")
        hostKey(Key.A, 0, pressed = false)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2))
    }

    @Test
    fun seaDuelHeldKeyAutoRepeatAndMultiHolderConsistency() {
        val session = TestSessions.session(TestSessions::keypadDs)
        var nowMs = 0L
        session.onFrame(nowMs)
        fun tickOnce() {
            nowMs += 14L
            session.onFrame(nowMs)
        }
        fun hostKey(key: Key, cp: Int, pressed: Boolean, ctrl: Boolean = false, alt: Boolean = false) {
            val mapped = HostKeys.map(key, cp, pressed, ctrl = ctrl, alt = alt) as HostInput.Game
            session.hostKey(mapped.key)
        }

        session.machine.context = InputContext.SeaDuel
        tickOnce()

        // 1. Hold S in SeaDuel, press Ctrl mid-hold while S auto-repeats, release S -> DS:00A2 clears; fresh Ctrl+S toggles sound.
        val soundBefore = session.machine.ds.u8(0x3EE9)
        hostKey(Key.S, 's'.code, pressed = true)
        tickOnce()
        assertEquals(4, session.machine.ds.u8(0xA2))
        hostKey(Key.CtrlLeft, 0, pressed = true, ctrl = true)
        tickOnce()
        hostKey(Key.S, 's'.code, pressed = true, ctrl = true) // OS auto-repeat with Ctrl held
        tickOnce()
        assertEquals(4, session.machine.ds.u8(0xA2), "S repeat with Ctrl keeps KP2_DOWN")
        assertEquals(soundBefore, session.machine.ds.u8(0x3EE9), "S repeat with Ctrl must not toggle sound")
        hostKey(Key.S, 0, pressed = false, ctrl = true)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "releasing S after Ctrl mid-hold must not stick DS:00A2")
        // Fresh Ctrl+S still toggles sound and does not steer.
        hostKey(Key.S, 's'.code, pressed = true, ctrl = true)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "fresh Ctrl+S must not steer")
        assertEquals(soundBefore xor 0xFF, session.machine.ds.u8(0x3EE9), "fresh Ctrl+S toggled sound")
        hostKey(Key.S, 0, pressed = false, ctrl = true)
        hostKey(Key.CtrlLeft, 0, pressed = false)
        tickOnce(); tickOnce()

        // 2. Hold S in SeaDuel, press Alt mid-hold while S auto-repeats, release S -> DS:00A2 clears.
        hostKey(Key.S, 's'.code, pressed = true)
        tickOnce()
        assertEquals(4, session.machine.ds.u8(0xA2))
        hostKey(Key.AltLeft, 0, pressed = true, alt = true)
        tickOnce()
        hostKey(Key.S, 's'.code, pressed = true, alt = true)
        tickOnce()
        assertEquals(4, session.machine.ds.u8(0xA2))
        hostKey(Key.S, 0, pressed = false, alt = true)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "releasing S after Alt mid-hold must not stick DS:00A2")
        hostKey(Key.AltLeft, 0, pressed = false)
        tickOnce()

        // 3. Hold Ctrl+S in SeaDuel, release Ctrl slightly before S with auto-repeat -> DS:00A2 stays 0.
        val soundBefore3 = session.machine.ds.u8(0x3EE9)
        hostKey(Key.CtrlLeft, 0, pressed = true, ctrl = true)
        hostKey(Key.S, 's'.code, pressed = true, ctrl = true)
        tickOnce(); tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2))
        assertEquals(soundBefore3 xor 0xFF, session.machine.ds.u8(0x3EE9))
        hostKey(Key.CtrlLeft, 0, pressed = false)
        tickOnce()
        hostKey(Key.S, 's'.code, pressed = true, ctrl = false) // OS auto-repeat after Ctrl lifts
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "Ctrl+S repeat after Ctrl lifts must keep unremapped S")
        hostKey(Key.S, 0, pressed = false)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "releasing S after Ctrl+S must leave DS:00A2 = 0")

        // 4. Hold W in StrategicMap, enter SeaDuel, auto-repeat fires, then release W -> DS:00A2 stays 0.
        session.machine.context = InputContext.StrategicMap
        tickOnce()
        hostKey(Key.W, 'w'.code, pressed = true)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2))
        session.machine.context = InputContext.SeaDuel
        tickOnce()
        hostKey(Key.W, 'w'.code, pressed = true) // OS auto-repeat after entering SeaDuel
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "W held from StrategicMap keeps unremapped W on repeat")
        hostKey(Key.W, 0, pressed = false)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "releasing W held from StrategicMap must not stick DS:00A2")

        // 5. Two keys held for same direction: W + ArrowUp and W + NumPad8 (both release orders).
        hostKey(Key.W, 'w'.code, pressed = true)
        hostKey(Key.DirectionUp, 0, pressed = true)
        tickOnce(); tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2))
        hostKey(Key.W, 'w'.code, pressed = true) // auto-repeat must not over-count
        tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2))
        hostKey(Key.W, 0, pressed = false)
        tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2), "releasing W while ArrowUp is held must keep bit 8")
        hostKey(Key.DirectionUp, 0, pressed = false)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "releasing last holder (ArrowUp) clears bit 8")

        hostKey(Key.W, 'w'.code, pressed = true)
        hostKey(Key.NumPad8, '8'.code, pressed = true)
        tickOnce(); tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2))
        hostKey(Key.NumPad8, 0, pressed = false)
        tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2), "releasing NumPad8 while W is held must keep bit 8")
        hostKey(Key.W, 0, pressed = false)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "releasing last holder (W) clears bit 8")

        // 6. Keyboard + touch held for same direction: W + Oar + (Direction(8)), both release orders.
        val oarUp = requireNotNull(seaDuelDirectionBits(OAR_UP))
        hostKey(Key.W, 'w'.code, pressed = true)
        session.post(GameAction.Direction(oarUp, pressed = true))
        tickOnce(); tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2))
        hostKey(Key.W, 0, pressed = false)
        tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2), "releasing W while touch Oar + is held must keep bit 8")
        session.post(GameAction.Direction(oarUp, pressed = false))
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "releasing last holder (touch Oar +) clears bit 8")

        hostKey(Key.W, 'w'.code, pressed = true)
        session.post(GameAction.Direction(oarUp, pressed = true))
        tickOnce(); tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2))
        session.post(GameAction.Direction(oarUp, pressed = false))
        tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2), "releasing touch Oar + while W is held must keep bit 8")
        hostKey(Key.W, 0, pressed = false)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "releasing last holder (W) clears bit 8")

        // 7. Pause releases multi-holder direction ONCE, not once per holder.
        session.machine.keyboard.flush()
        hostKey(Key.W, 'w'.code, pressed = true)
        hostKey(Key.DirectionUp, 0, pressed = true)
        session.post(GameAction.Direction(oarUp, pressed = true))
        tickOnce(); tickOnce(); tickOnce()
        session.machine.keyboard.flush()
        assertEquals(8, session.machine.ds.u8(0xA2))
        session.setPaused(GameSession.Pause.UserPaused, true)
        session.setPaused(GameSession.Pause.UserPaused, false)
        nowMs += 14L
        session.onFrame(nowMs) // first unpaused frame resets lastMillis
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "pause released KP8_UP in 1 tick")
        assertTrue(session.machine.inputIdle, "KP8_UP was released once, not per holder")
        // Stale key-ups/touch-up after pause are ignored cleanly.
        hostKey(Key.W, 0, pressed = false)
        hostKey(Key.DirectionUp, 0, pressed = false)
        session.post(GameAction.Direction(oarUp, pressed = false))
        assertTrue(session.machine.inputIdle)

        // 8. Repeats-after-release (pause/focus loss and leaving SeaDuel) must not leave anything stuck.
        // 8a. FocusLoss while W held -> repeats after resume (including with Ctrl) -> W up clears DS:00A2.
        hostKey(Key.W, 'w'.code, pressed = true)
        tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2))
        session.setPaused(GameSession.Pause.FocusLost, true)
        hostKey(Key.W, 'w'.code, pressed = true) // dropped while paused
        session.setPaused(GameSession.Pause.FocusLost, false)
        nowMs += 14L
        session.onFrame(nowMs)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2))
        hostKey(Key.W, 'w'.code, pressed = true) // repeat while still physically held after resume
        tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2))
        hostKey(Key.W, 'w'.code, pressed = true, ctrl = true) // repeat with Ctrl
        tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2))
        hostKey(Key.W, 0, pressed = false, ctrl = true)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "W up after post-focus-loss repeats must not stick DS:00A2")

        // 8b. Leaving SeaDuel while W held -> repeats in StrategicMap -> W up leaves DS:00A2 == 0.
        hostKey(Key.W, 'w'.code, pressed = true)
        tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2))
        session.machine.context = InputContext.StrategicMap
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2))
        hostKey(Key.W, 'w'.code, pressed = true) // repeat in StrategicMap
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2))
        hostKey(Key.W, 0, pressed = false)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "W up after post-exit repeats must leave DS:00A2 == 0")

        // 8c. Leaving SeaDuel while ArrowUp held -> repeat in StrategicMap -> ArrowUp up clears DS:00A2.
        session.machine.context = InputContext.SeaDuel
        tickOnce()
        hostKey(Key.DirectionUp, 0, pressed = true)
        tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2))
        session.machine.context = InputContext.StrategicMap
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2))
        hostKey(Key.DirectionUp, 0, pressed = true) // repeat still held after exit
        tickOnce()
        assertEquals(8, session.machine.ds.u8(0xA2))
        hostKey(Key.DirectionUp, 0, pressed = false)
        tickOnce()
        assertEquals(0, session.machine.ds.u8(0xA2), "ArrowUp up after post-exit repeat must clear DS:00A2")
    }

    @Test
    fun seaDuelContextExitInsideTickTriggersPostTickRelease() {
        val session = GameSession(
            LoadResult.Ready(emptyMap()),
            BootOptions(biosTicks = 4),
            machineFactory = { _, _ -> GameMachine(TestSessions.keypadDs(), TestSessions.assets) },
            script = { m ->
                m.context = InputContext.SeaDuel
                nextTick() // tick 1: stay in SeaDuel while input is pressed
                nextTick() // tick 2: exit SeaDuel inside machine.tick()
                m.context = InputContext.StrategicMap
                repeat(100) { nextTick() }
                BootOutcome.GameOver(MapOutcome.Quit)
            },
        )
        var nowMs = 0L
        session.onFrame(nowMs)

        // Tick 1: press W in SeaDuel.
        val wDown = HostKeys.map(Key.W, 'w'.code, pressed = true) as HostInput.Game
        session.hostKey(wDown.key)
        nowMs += 14L
        session.onFrame(nowMs)
        assertEquals(InputContext.SeaDuel, session.machine.context)
        assertEquals(8, session.machine.ds.u8(0xA2))
        session.machine.keyboard.flush()
        assertTrue(session.machine.inputIdle)

        // Single multi-tick frame (2 ticks): tick 2 exits SeaDuel inside machine.tick(),
        // post-tick checkContextExit() queues the release immediately, and tick 3 drains it in the same frame.
        nowMs += 28L
        session.onFrame(nowMs)
        assertEquals(InputContext.StrategicMap, session.machine.context)
        assertEquals(0, session.machine.ds.u8(0xA2), "post-tick checkContextExit must release held direction before next tick")
        assertTrue(session.machine.inputIdle)

        // Also verify single-tick frame queues the release immediately right after the transition tick.
        val session2 = GameSession(
            LoadResult.Ready(emptyMap()),
            BootOptions(biosTicks = 4),
            machineFactory = { _, _ -> GameMachine(TestSessions.keypadDs(), TestSessions.assets) },
            script = { m ->
                m.context = InputContext.SeaDuel
                nextTick() // tick 1
                nextTick() // tick 2: exit SeaDuel inside machine.tick()
                m.context = InputContext.StrategicMap
                repeat(100) { nextTick() }
                BootOutcome.GameOver(MapOutcome.Quit)
            },
        )
        var nowMs2 = 0L
        session2.onFrame(nowMs2)
        session2.post(GameAction.Direction(4, pressed = true))
        nowMs2 += 14L
        session2.onFrame(nowMs2)
        assertEquals(4, session2.machine.ds.u8(0xA2))
        session2.machine.keyboard.flush()
        assertTrue(session2.machine.inputIdle)

        nowMs2 += 14L
        session2.onFrame(nowMs2) // tick 2 transitions m.context inside machine.tick()
        assertEquals(InputContext.StrategicMap, session2.machine.context)
        assertFalse(session2.machine.inputIdle, "post-tick checkContextExit must queue release immediately on transition tick")
        nowMs2 += 14L
        session2.onFrame(nowMs2) // tick 3 drains the queued release
        assertEquals(0, session2.machine.ds.u8(0xA2))
    }

    // ------------------------------------------------------------------ Q-RACE-06, the chariot race

    private fun delta(x: Int, y: Int) = GameAction.PointerDelta(x, y)
    private fun button(b: Int, down: Boolean) = GameAction.PointerButton(b, down)
    private val race = InputContext.ChariotRace

    /** The race turns `relative` and `live` on and off together. */
    private fun CanvasPointer.update(relative: Boolean, context: InputContext, e: CanvasEvent) = update(relative, context, e, live = relative)
    private fun CanvasPointer.timeout(relative: Boolean, context: InputContext, due: Long) = timeout(relative, context, due, live = relative)

    /** Host pixels are game pixels here: a 320x240 canvas shows the image 1:1 across and 1.2:1 down. */
    private fun mouse(
        x: Float, y: Float = 120f, down: Int = 0, kind: CanvasEvent.Kind = CanvasEvent.Kind.Other, w: Float = 320f,
    ) = CanvasEvent(kind, mouse = true, buttons = down, uptime = 0, w, 240f, listOf(CanvasEvent.Pointer(0, x, y, down != 0, down != 0)))

    private fun finger(id: Long, x: Float, down: Boolean, was: Boolean, y: Float = 120f) = CanvasEvent.Pointer(id, x, y, down, was)

    private fun touch(vararg p: CanvasEvent.Pointer, at: Long = 0, w: Float = 320f) =
        CanvasEvent(CanvasEvent.Kind.Other, mouse = false, buttons = 0, uptime = at, w, 240f, p.toList())

    @Test
    fun Q_RACE_06_toGameFloatCoversTheWholeCanvas() {
        // 640x240: the image is 320 wide, with 160 on each side.
        assertEquals(0f to 0f, CanvasMapping.toGameFloat(160f, 0f, 640f, 240f))
        assertEquals(-160f to 100f, CanvasMapping.toGameFloat(0f, 120f, 640f, 240f))
        assertEquals(480f to 200f, CanvasMapping.toGameFloat(640f, 240f, 640f, 240f))
        assertEquals(10.5f to 50f, CanvasMapping.toGameFloat(10.5f, 60f, 320f, 240f))
        assertNull(CanvasMapping.toGameFloat(0f, 0f, 0f, 0f))
    }

    @Test
    fun Q_RACE_06_pointerDeltaTrackerMouseAndTouchDragAndReset() {
        val t = PointerDeltaTracker()
        assertNull(t.move(100f, 50f), "the first position is the anchor")
        assertEquals(delta(-4, 3), t.move(96f, 53f))
        assertNull(t.move(96f, 53f))
        // Fractions add up, either way.
        assertEquals(listOf(null, null, delta(1, 0), null), listOf(96.4f, 96.8f, 97.2f, 97.6f).map { t.move(it, 53f) })
        t.anchor(200f, 50f)
        assertNull(t.move(200.7f, 50f), "the anchor drops the fraction")
        assertEquals(delta(-1, 0), t.move(199f, 50f))
        t.clear()
        assertNull(t.move(10f, 10f))
        assertEquals(delta(1, 0), t.move(11f, 10f))
    }

    @Test
    fun Q_RACE_06_mouseIsRelativeOnTheTrack() {
        val p = CanvasPointer()
        assertEquals(listOf<GameAction>(GameAction.PointerMove(100, 100)), p.update(false, race, mouse(100f)))
        assertEquals(emptyList(), p.update(true, race, mouse(130f)), "no jump when the track starts")
        assertEquals(listOf<GameAction>(delta(5, 0)), p.update(true, race, mouse(135f)))
        assertEquals(listOf(delta(1, 0), button(1, true)), p.update(true, race, mouse(136f, down = 1)))
        assertEquals(listOf<GameAction>(button(2, true)), p.update(true, race, mouse(136f, down = 3)))
        assertEquals(listOf<GameAction>(button(1, false), button(2, false)), p.update(true, race, mouse(136f)))

        // Leaving and coming back elsewhere is no move.
        assertEquals(emptyList(), p.update(true, race, mouse(320f, kind = CanvasEvent.Kind.Exit)))
        assertEquals(emptyList(), p.update(true, race, mouse(0f, kind = CanvasEvent.Kind.Enter)))
        assertEquals(listOf<GameAction>(delta(2, 0)), p.update(true, race, mouse(2f)))

        // The bars beside the image steer and take clicks too.
        p.clear()
        assertEquals(emptyList(), p.update(true, race, mouse(20f, w = 640f)))
        assertEquals(listOf(delta(-10, 0), button(1, true)), p.update(true, race, mouse(10f, down = 1, w = 640f)))

        // Back in a menu, the pointer goes to where the mouse is, even if that is where it was before the race.
        assertEquals(listOf<GameAction>(GameAction.PointerMove(100, 100)), p.update(false, race, mouse(100f, down = 1)))
        assertEquals(listOf<GameAction>(button(1, false)), p.update(false, race, mouse(100f)))
    }

    /** `relativePointer` changes between two events with a mouse button down. */
    @Test
    fun Q_RACE_06_aHeldMouseButtonIsNotPressedAgainWhenTheTrackStartsOrEnds() {
        for (start in listOf(false, true)) {
            val p = CanvasPointer()
            p.update(start, race, mouse(100f))
            assertTrue(button(1, true) in p.update(start, race, mouse(100f, down = 1, kind = CanvasEvent.Kind.Press)))
            assertFalse(button(1, true) in p.update(!start, race, mouse(101f, down = 1)), "$start: held")
            assertEquals(listOf<GameAction>(button(1, false)), p.update(!start, race, mouse(101f)).filter { it is GameAction.PointerButton })
            assertTrue(button(1, true) in p.update(!start, race, mouse(101f, down = 1, kind = CanvasEvent.Kind.Press)))
        }
        // The release is the first event after the change.
        for (start in listOf(false, true)) {
            val p = CanvasPointer()
            p.update(start, race, mouse(100f))
            p.update(start, race, mouse(100f, down = 3, kind = CanvasEvent.Kind.Press))
            assertEquals(
                listOf<GameAction>(button(1, false)),
                p.update(!start, race, mouse(100f, down = 2)).filter { it is GameAction.PointerButton }, "$start: let go",
            )
            assertEquals(listOf<GameAction>(button(2, false)), p.update(!start, race, mouse(100f)))
        }
        // Held through a pause, which forgets the buttons, and then the end of the track.
        val p = CanvasPointer()
        p.update(true, race, mouse(100f, down = 1, kind = CanvasEvent.Kind.Press))
        p.clear()
        assertEquals(listOf<GameAction>(GameAction.PointerMove(100, 100)), p.update(false, race, mouse(100f, down = 1)))
        // A new press may be the first event after the change.
        p.update(true, race, mouse(100f))
        assertTrue(button(1, true) in p.update(false, race, mouse(100f, down = 1, kind = CanvasEvent.Kind.Press)))
    }

    @Test
    fun Q_RACE_06_touchDragSteersWithoutClicks() {
        val p = CanvasPointer()
        assertEquals(emptyList(), p.update(true, race, touch(finger(1, 100f, down = true, was = false))))
        assertNull(p.touch.dueAt, "no long press on the track")
        assertEquals(listOf<GameAction>(delta(-6, 0)), p.update(true, race, touch(finger(1, 94f, down = true, was = true))))
        assertEquals(emptyList(), p.update(true, race, touch(finger(1, 80f, down = false, was = true), at = 900)))
        assertEquals(emptyList(), p.update(true, race, touch(finger(2, 300f, down = true, was = false))), "each stroke anchors")
        assertEquals(listOf<GameAction>(delta(3, 0)), p.update(true, race, touch(finger(2, 303f, down = true, was = true))))
    }

    @Test
    fun Q_RACE_06_aSecondFingerOnTheCanvasMakesNoJump() {
        val p = CanvasPointer()
        fun a(x: Float, down: Boolean = true) = finger(1, x, down, was = true)
        fun b(x: Float, down: Boolean = true) = finger(2, x, down, was = true)
        p.update(true, race, touch(finger(1, 100f, down = true, was = false)))
        assertEquals(emptyList(), p.update(true, race, touch(a(100f), finger(2, 250f, down = true, was = false))))
        assertEquals(listOf<GameAction>(delta(4, 0)), p.update(true, race, touch(b(200f), a(104f))), "the first finger steers, in any order")
        assertEquals(emptyList(), p.update(true, race, touch(a(104f, down = false), b(200f))), "the second takes over where it is")
        assertEquals(listOf<GameAction>(delta(-5, 0)), p.update(true, race, touch(b(195f))))
    }

    @Test
    fun Q_RACE_06_mouseAndFingerDoNotMixTheirMoves() {
        val p = CanvasPointer()
        p.update(true, race, touch(finger(1, 100f, down = true, was = false)))
        assertEquals(emptyList(), p.update(true, race, mouse(300f)))
        assertEquals(emptyList(), p.update(true, race, touch(finger(1, 100f, down = true, was = true))))
        assertEquals(listOf<GameAction>(delta(-1, 0)), p.update(true, race, mouse(299f)))
        assertEquals(listOf<GameAction>(delta(2, 0)), p.update(true, race, touch(finger(1, 102f, down = true, was = true))))
    }

    @Test
    fun Q_RACE_06_aResizedCanvasIsNoMove() {
        val p = CanvasPointer()
        p.update(true, race, mouse(100f))
        assertEquals(emptyList(), p.update(true, race, mouse(100f, w = 640f)))
        assertEquals(listOf<GameAction>(delta(3, 0)), p.update(true, race, mouse(103f, w = 640f)))
        p.update(true, race, touch(finger(1, 50f, down = true, was = false)))
        assertEquals(emptyList(), p.update(true, race, touch(finger(1, 50f, down = true, was = true), w = 640f)))
        assertEquals(listOf<GameAction>(delta(4, 0)), p.update(true, race, touch(finger(1, 54f, down = true, was = true), w = 640f)))
    }

    /** Q-INPUT-01: the game may have moved the pointer before the pause, and the click belongs there. */
    @Test
    fun aClickAfterAPauseLeavesThePointerWhereTheGamePutIt() {
        for (context in listOf(InputContext.StrategicMap, race)) {
            val p = CanvasPointer()
            assertEquals(listOf<GameAction>(GameAction.PointerMove(100, 100)), p.update(false, context, mouse(100f)))
            p.clear()
            assertEquals(listOf<GameAction>(button(1, true)), p.update(false, context, mouse(100f, down = 1, kind = CanvasEvent.Kind.Press)), "$context")
        }
    }

    @Test
    fun Q_RACE_06_aFingerDownWhenTheTrackStartsOrEndsDoesNotClick() {
        // Starts: the tap held back since the start wait is dropped, by the next event or by its own deadline.
        for (timeout in listOf(false, true)) {
            val p = CanvasPointer()
            p.update(false, race, touch(finger(1, 100f, down = true, was = false)))
            val due = requireNotNull(p.touch.dueAt)
            if (timeout) assertEquals(emptyList(), p.timeout(true, race, due))
            assertEquals(emptyList(), p.update(true, race, touch(finger(1, 110f, down = true, was = true), at = due + 1)))
            assertNull(p.touch.dueAt)
            assertEquals(listOf<GameAction>(delta(1, 0)), p.update(true, race, touch(finger(1, 111f, down = true, was = true), at = due + 2)))
            assertEquals(emptyList(), p.update(true, race, touch(finger(1, 111f, down = false, was = true), at = due + 3)))
        }
        // Ends: however long the finger stays, no click.
        val p = CanvasPointer()
        p.update(true, race, touch(finger(1, 100f, down = true, was = false)))
        val after = p.update(false, race, touch(finger(1, 101f, down = true, was = true), at = 5_000)) +
            p.update(false, race, touch(finger(1, 101f, down = false, was = true), at = 6_000))
        assertEquals(emptyList(), after.filterIsInstance<GameAction.PointerButton>())
        // The next tap works.
        p.update(false, race, touch(finger(2, 101f, down = true, was = false), at = 7_000))
        assertEquals(
            listOf<GameAction>(button(1, true), button(1, false)),
            p.update(false, race, touch(finger(2, 101f, down = false, was = true), at = 7_050)),
        )
    }

    @Test
    fun Q_RACE_06_wasdRemapOnlyActiveDuringLiveTrackNotPrepMenus() {
        val steer = mapOf('w' to ScanCodes.KP8_UP, 'a' to ScanCodes.KP4_LEFT, 's' to ScanCodes.KP2_DOWN, 'd' to ScanCodes.KP6_RIGHT)
        for ((ch, scan) in steer) {
            val key = GameAction.Key(ScanCodes.of(ch)!!, ch.code, pressed = true)
            assertEquals(key, wasdDirectionRemap(race, false, key), "prep '$ch'")
            assertEquals(GameAction.Key(scan, 0, pressed = true), wasdDirectionRemap(race, true, key), "track '$ch'")
            assertEquals(key, wasdDirectionRemap(InputContext.StrategicMap, true, key), "map '$ch'")
        }
        val ctrlS = GameAction.Key(ScanCodes.of('s')!!, 0x13, pressed = true, biosFlags = HostKeys.FLAG_CTRL)
        assertEquals(ctrlS, wasdDirectionRemap(race, true, ctrlS))
    }

    /** A session in the race whose track the test turns on and off. */
    private inner class RaceSession {
        var relative = false
        val s = TestSessions.session(TestSessions::keypadDs).also {
            it.machine.context = race
            it.liveProvider = { relative }
        }
        private var now = 0L
        val held get() = s.machine.ds.u8(0xA2)
        init { s.onFrame(0) }
        fun ticks(n: Int) = repeat(n) { now += 14; s.onFrame(now) }
        fun key(ch: Char, down: Boolean) = s.hostKey(GameAction.Key(ScanCodes.of(ch)!!, if (down) ch.code else 0, down))
        fun key(key: Key, ch: Char, down: Boolean) = s.hostKey((HostKeys.map(key, ch.code, down) as HostInput.Game).key)
    }

    @Test
    fun Q_RACE_06_focusLossPauseAndRelativeExitReleaseHeldAndClearDelta() {
        val ways = mapOf<String, RaceSession.() -> Unit>(
            "pause" to { s.setPaused(GameSession.Pause.UserPaused, true); s.setPaused(GameSession.Pause.UserPaused, false); ticks(1) },
            "focus" to { s.setPaused(GameSession.Pause.FocusLost, true); s.setPaused(GameSession.Pause.FocusLost, false); ticks(1) },
            "track over" to { relative = false },
            "race left" to { s.machine.context = InputContext.StrategicMap },
        )
        for ((label, leave) in ways) {
            val r = RaceSession()
            r.relative = true
            r.ticks(1)
            r.key('a', true)
            r.s.hostPointer(button(1, true))
            r.s.hostPointer(button(2, true))
            r.s.post(GameAction.Direction(8, pressed = true))
            r.ticks(4)
            assertEquals(listOf(10, 3), listOf(r.held, r.s.machine.mouse.buttons), label)
            r.leave()
            r.ticks(6)
            assertEquals(listOf(0, 0), listOf(r.held, r.s.machine.mouse.buttons), label)
            // The real releases come later and do nothing.
            r.s.machine.keyboard.flush()
            r.key('a', false)
            r.s.hostPointer(button(1, false))
            r.s.post(GameAction.Direction(8, pressed = false))
            assertTrue(r.s.machine.inputIdle, label)
        }
    }

    /** The key repeats while D is held over the finish; as a letter it would close the result box. */
    @Test
    fun Q_RACE_06_aSteeringLetterHeldOverTheFinishTypesNothing() {
        val r = RaceSession()
        r.relative = true
        r.ticks(1)
        r.key('d', true)
        r.ticks(1)
        r.s.machine.keyboard.flush()
        r.relative = false
        r.ticks(2)
        r.key('d', true)
        r.ticks(2)
        assertEquals(listOf(0, 0), listOf(r.held, r.s.machine.keyboard.read()))
        r.key('d', false)
        r.key('d', true)
        r.ticks(2)
        assertEquals('d'.code, r.s.machine.keyboard.read(), "pressed anew it is a letter")
    }

    /** NumLock digits, and letters pressed before the start, are held under their own scan code. */
    @Test
    fun Q_RACE_06_noKeyHeldOverTheFinishTypes() {
        for ((key, ch) in listOf(Key.NumPad4 to '4', Key.D to 'd', Key.X to 'x', Key.Spacebar to ' ', Key.Enter to '\r')) {
            val r = RaceSession()
            r.key(key, ch, true)
            r.ticks(1)
            r.relative = true
            r.ticks(1)
            r.key(key, ch, true)
            r.ticks(1)
            r.s.machine.keyboard.flush()
            r.relative = false
            r.ticks(2)
            repeat(3) { r.key(key, ch, true); r.ticks(1) }
            assertEquals(listOf(0, 0), listOf(r.held, r.s.machine.keyboard.pending()), "$key")
            r.key(key, ch, false)
            r.key(key, ch, true)
            r.ticks(2)
            assertEquals(ch.code, r.s.machine.keyboard.read(), "$key pressed anew")
        }
    }

    /** Help or Pause over the result box: the key goes on repeating after it, or comes up meanwhile. */
    @Test
    fun Q_RACE_06_aKeyHeldOverTheFinishAndAPauseTypesNothing() {
        for (letGo in listOf(false, true)) {
            val r = RaceSession()
            r.relative = true
            r.ticks(1)
            r.key('d', true)
            r.ticks(1)
            r.relative = false
            r.ticks(2)
            r.s.machine.keyboard.flush()
            r.s.setPaused(GameSession.Pause.HelpOpen, true)
            if (letGo) r.key('d', false)
            r.s.setPaused(GameSession.Pause.HelpOpen, false)
            r.ticks(1)
            r.key('d', true)
            r.ticks(2)
            assertEquals(if (letGo) 'd'.code else 0, r.s.machine.keyboard.read(), "let go: $letGo")
        }
    }

    /** Keys and buttons that are down when the track starts stay down until they are let go. */
    @Test
    fun Q_RACE_06_whatIsHeldAtTheStartStaysHeld() {
        val r = RaceSession()
        r.s.post(GameAction.Direction(2, pressed = true))
        r.s.hostPointer(button(1, true))
        r.ticks(2)
        r.relative = true
        r.ticks(2)
        assertEquals(listOf(2, 1), listOf(r.held, r.s.machine.mouse.buttons))
        r.s.post(GameAction.Direction(2, pressed = false))
        r.s.hostPointer(button(1, false))
        r.ticks(2)
        assertEquals(listOf(0, 0), listOf(r.held, r.s.machine.mouse.buttons))
    }

    @Test
    fun Q_RACE_06_chariotTouchButtonsEmitDirectionAndCancel() {
        assertEquals("Chariot race", contextLabel(race))
        val actions = listOf(TURN_LEFT, TURN_RIGHT, BRAKE, WHIP, LASH_LEFT, LASH_RIGHT, CANCEL)
        assertEquals(actions, overlayActions(race, touch = true, actionStarted = true))
        assertEquals(listOf(CANCEL), overlayActions(race, touch = true, actionStarted = false))
        for (actionStarted in listOf(false, true)) assertEquals(emptyList(), overlayActions(race, touch = false, actionStarted))
        assertEquals(listOf(2, 1, 4, 8, 10, 9, null), actions.map(::chariotRaceDirectionBits))

        val r = RaceSession()
        val scans = listOf(ScanCodes.KP4_LEFT, ScanCodes.KP6_RIGHT, ScanCodes.KP2_DOWN, ScanCodes.KP8_UP, ScanCodes.KP7_HOME, ScanCodes.KP9_PGUP)
        for ((label, scan) in actions.dropLast(1) zip scans) {
            val bits = requireNotNull(chariotRaceDirectionBits(label))
            assertEquals(scan, r.s.machine.keyboard.keypadScanFor(bits), label)
            r.s.post(GameAction.Direction(bits, pressed = true))
            r.ticks(1)
            assertEquals(bits, r.held, label)
            r.s.post(GameAction.Direction(bits, pressed = false))
            r.ticks(1)
            assertEquals(0, r.held, label)
        }
    }

    /** Home clears the bits of Up and Left when it comes up; a finger still on Left must keep steering. */
    @Test
    fun Q_RACE_06_aLashButtonLetGoKeepsTheSteeringButtonHeld() {
        val r = RaceSession()
        r.s.post(GameAction.Direction(2, pressed = true))
        r.s.post(GameAction.Direction(10, pressed = true))
        r.ticks(2)
        assertEquals(10, r.held)
        r.s.post(GameAction.Direction(10, pressed = false))
        r.ticks(2)
        assertEquals(2, r.held)
        r.s.post(GameAction.Direction(2, pressed = false))
        r.ticks(2)
        assertEquals(0, r.held)
    }

    /** As above with the keyboard on the steering: the arrow, the letter or the keypad is still down. */
    @Test
    fun Q_RACE_06_aLashButtonLetGoKeepsTheSteeringKeyHeld() {
        for ((key, ch) in listOf(Key.DirectionLeft to '\u0000', Key.A to 'a', Key.NumPad4 to '4')) {
            val r = RaceSession()
            r.relative = true
            r.ticks(1)
            r.key(key, ch, true)
            r.s.post(GameAction.Direction(10, pressed = true))
            r.ticks(2)
            assertEquals(10, r.held, "$key")
            r.s.post(GameAction.Direction(10, pressed = false))
            r.ticks(2)
            assertEquals(2, r.held, "$key")
            r.key(key, ch, false)
            r.ticks(1)
            assertEquals(0, r.held, "$key up")
        }
    }

    /** The reverse: a steering or whip key let go must leave the bits of a button still down, not even for one tick. */
    @Test
    fun Q_RACE_06_aKeyLetGoKeepsTheButtonHeld() {
        val left = listOf(Key.DirectionLeft to '\u0000', Key.A to 'a', Key.NumPad4 to '4')
        val right = listOf(Key.DirectionRight to '\u0000', Key.D to 'd', Key.NumPad6 to '6')
        val up = listOf(Key.DirectionUp to '\u0000', Key.W to 'w', Key.NumPad8 to '8')
        for ((bits, keys) in listOf(10 to left + up, 9 to right + up)) for ((key, ch) in keys) for (keyFirst in listOf(true, false)) {
            val r = RaceSession()
            r.relative = true
            r.ticks(1)
            if (keyFirst) r.key(key, ch, true)
            r.s.post(GameAction.Direction(bits, pressed = true))
            if (!keyFirst) r.key(key, ch, true)
            r.ticks(2)
            assertEquals(bits, r.held, "$key with $bits")
            r.key(key, ch, false)
            repeat(3) { r.ticks(1); assertEquals(bits, r.held, "$key up, tick $it: $bits is still down") }
            r.s.post(GameAction.Direction(bits, pressed = false))
            r.ticks(2)
            assertEquals(0, r.held, "$key and $bits up")
        }
    }

    /** A lash key let go over a held button of one of its bits. */
    @Test
    fun Q_RACE_06_aLashKeyLetGoKeepsTheButtonHeld() {
        for ((key, ch, buttons) in listOf(Triple(Key.NumPad7, '7', listOf(2, 8)), Triple(Key.NumPad9, '9', listOf(1, 8)))) for (bits in buttons) {
            val r = RaceSession()
            r.relative = true
            r.ticks(1)
            r.s.post(GameAction.Direction(bits, pressed = true))
            r.key(key, ch, true)
            r.ticks(2)
            r.key(key, ch, false)
            r.ticks(2)
            assertEquals(bits, r.held, "$key up, $bits is still down")
            r.s.post(GameAction.Direction(bits, pressed = false))
            r.ticks(2)
            assertEquals(0, r.held, "$key and $bits up")
        }
    }

    /** Two buttons: the lash stays a lash on every tick. */
    @Test
    fun Q_RACE_06_aSteeringButtonLetGoKeepsTheLashButtonHeld() {
        for ((lash, others) in listOf(10 to listOf(2, 8), 9 to listOf(1, 8))) for (bits in others) {
            val r = RaceSession()
            r.relative = true
            r.ticks(1)
            r.s.post(GameAction.Direction(bits, pressed = true))
            r.s.post(GameAction.Direction(lash, pressed = true))
            r.ticks(2)
            r.s.post(GameAction.Direction(bits, pressed = false))
            repeat(3) { r.ticks(1); assertEquals(lash, r.held, "$bits up, tick $it: $lash is still down") }
            r.s.post(GameAction.Direction(lash, pressed = false))
            r.ticks(2)
            assertEquals(0, r.held)
        }
    }

    /** Between two keys the original's own handler decides (`017f:0400`): the lash turns into a whip. */
    @Test
    fun Q_RACE_06_twoKeysStayAsTheOriginalHasThem() {
        val r = RaceSession()
        r.relative = true
        r.ticks(1)
        r.key(Key.NumPad7, '7', true)
        r.key(Key.DirectionLeft, '\u0000', true)
        r.ticks(2)
        r.key(Key.DirectionLeft, '\u0000', false)
        r.ticks(2)
        assertEquals(8, r.held)
    }

    /** The sea duel keeps its behaviour: the key's release clears the shared bit, the button's presses the key again. */
    @Test
    fun seaDuelSharedBitsAreLeftAsTheyWere() {
        fun held(vararg actions: (GameSession) -> Unit): List<Int> {
            val s = TestSessions.session(TestSessions::keypadDs)
            s.machine.context = InputContext.SeaDuel
            var now = 0L
            s.onFrame(0)
            return actions.flatMap { a -> a(s); List(2) { now += 14; s.onFrame(now); s.machine.ds.u8(0xA2) } }
        }
        fun key(down: Boolean) = { s: GameSession -> s.hostKey(GameAction.Key(ScanCodes.KP7_HOME, 0, down)) }
        fun left(down: Boolean) = { s: GameSession -> s.post(GameAction.Direction(2, down)) }
        assertEquals(listOf(2, 2, 10, 10, 0, 0), held(left(true), key(true), key(false)))
        assertEquals(listOf(10, 10, 10, 10, 8, 10), held(key(true), left(true), left(false)))
    }

    // ------------------------------------------------------------------ the rules per context, and the arena

    private val arena = InputContext.Arena

    @Test
    fun inputRulesTable() {
        val plain = InputRules(Steering.Never, touchDrags = false, keepsSharedBits = false, sideColumns = false)
        val expected = mapOf(
            InputContext.CopyProtection to plain,
            InputContext.Attract to plain,
            InputContext.StrategicMap to plain,
            InputContext.SaveDescription to plain,
            InputContext.LandBattle to InputRules(Steering.Never, touchDrags = true, keepsSharedBits = false, sideColumns = false),
            InputContext.SeaDuel to InputRules(Steering.Always, touchDrags = false, keepsSharedBits = false, sideColumns = false),
            InputContext.ChariotRace to InputRules(Steering.WhileLive, touchDrags = false, keepsSharedBits = true, sideColumns = true),
            InputContext.Arena to InputRules(Steering.WhileLive, touchDrags = false, keepsSharedBits = true, sideColumns = true),
        )
        assertEquals(expected, InputContext.entries.associateWith { it.rules })
    }

    @Test
    fun arenaBindingsAndTouchButtons() {
        assertEquals("Arena", contextLabel(arena))
        val rows = Bindings.forContext(arena)
        assertTrue(Binding("Left / Right (A / D)", "advance / step back") in rows)
        assertTrue(Binding("Up / Down (W / S)", "high / low guard") in rows)
        assertTrue(Binding("Left+Up / Left+Down (Home / End)", "long / short attack") in rows)
        assertEquals(listOf(CANCEL), overlayActions(arena, touch = true, actionStarted = false))
        val buttons = listOf(ADVANCE, BACK, LONG, SHORT, HIGH, LOW, CANCEL)
        assertEquals(buttons, overlayActions(arena, touch = true, actionStarted = true))
        assertEquals(listOf("Advance", "Back", "Long", "Short", "High", "Low", "Cancel"), buttons)
        assertEquals(listOf(2, 1, 0x0A, 6, 8, 4, null), buttons.map(::arenaDirectionBits))
        for (started in listOf(false, true)) assertEquals(emptyList(), overlayActions(arena, touch = false, actionStarted = started))
    }

    /** A session in the arena whose bout the test turns on and off. */
    private inner class ArenaSession(var live: Boolean = true) {
        val s = TestSessions.session(TestSessions::keypadDs).also {
            it.machine.context = arena
            it.liveProvider = { live }
        }
        private var now = 0L
        val held get() = s.machine.ds.u8(0xA2)
        val typed get() = s.machine.keyboard.read()
        val buttons get() = s.machine.mouse.buttons
        init { s.onFrame(0); ticks(1) }
        fun ticks(n: Int) = repeat(n) { now += 14; s.onFrame(now) }
        fun key(key: Key, ch: Char, down: Boolean) = s.hostKey((HostKeys.map(key, ch.code, down) as HostInput.Game).key)
        fun direction(bits: Int, down: Boolean) = s.post(GameAction.Direction(bits, down))
    }

    /** Key, its character, and what it holds in the bout and as a plain key. */
    private class Guard(val key: Key, val ch: Char, val bout: Int, val menu: Int)

    private val guards = listOf(
        Guard(Key.W, 'w', 8, 0), Guard(Key.S, 's', 4, 0), Guard(Key.A, 'a', 2, 0), Guard(Key.D, 'd', 1, 0),
        Guard(Key.DirectionUp, '\u0000', 8, 8), Guard(Key.DirectionDown, '\u0000', 4, 4), Guard(Key.NumPad8, '8', 8, 8),
        Guard(Key.MoveHome, '\u0000', 10, 10), Guard(Key.MoveEnd, '\u0000', 6, 6),
    )

    @Test
    fun aKeyHeldOverTheEndOfTheBoutDoesNotVote() {
        for (g in guards) for (backOn in listOf(false, true)) {
            val label = "${g.key}, live again: $backOn"
            val r = ArenaSession()
            r.key(g.key, g.ch, true)
            r.ticks(1)
            assertEquals(g.bout, r.held, label)
            r.s.machine.keyboard.flush()
            r.live = false
            r.ticks(2)
            repeat(100) {
                r.key(g.key, g.ch, true)
                r.ticks(1)
                assertEquals(0 to 0, r.held to r.s.machine.keyboard.pending(), "$label, tick $it")
            }
            if (backOn) {
                r.live = true
                repeat(100) {
                    r.key(g.key, g.ch, true)
                    r.ticks(1)
                    assertEquals(0 to 0, r.held to r.s.machine.keyboard.pending(), "$label, tick $it of the next bout")
                }
            }
            r.key(g.key, g.ch, false)
            r.key(g.key, g.ch, true)
            r.ticks(2)
            assertEquals(if (backOn) g.bout else g.menu, r.held, "$label, pressed anew")
        }
    }

    @Test
    fun focusLossInTheBoutLetsTheAttackGo() {
        for (byKey in listOf(false, true)) {
            val r = ArenaSession()
            fun attack(down: Boolean) = if (byKey) r.key(Key.MoveEnd, '\u0000', down) else r.direction(6, down)
            attack(true)
            r.ticks(1)
            assertEquals(6, r.held)
            r.s.setPaused(GameSession.Pause.FocusLost, true)
            r.s.setPaused(GameSession.Pause.FocusLost, false)
            r.ticks(3)
            assertEquals(0, r.held, "by key: $byKey")
            assertTrue(r.s.actionStarted, "the bout goes on")
            attack(false)
            attack(true)
            r.ticks(1)
            assertEquals(6, r.held, "by key: $byKey, pressed anew")
        }
    }

    @Test
    fun wasdIsPlainTypingInTheTrainingMenu() {
        val r = ArenaSession(live = false)
        for (g in guards.take(4)) {
            r.key(g.key, g.ch, true)
            r.ticks(1)
            assertEquals(0 to g.ch.code, r.held to r.typed)
            r.key(g.key, g.ch, false)
            r.ticks(1)
        }
        assertFalse(r.s.actionStarted)
        r.live = true
        r.ticks(1)
        for (g in guards.take(4)) {
            r.key(g.key, g.ch, true)
            r.ticks(1)
            assertEquals(g.bout to 0, r.held to r.typed)
            r.key(g.key, g.ch, false)
            r.ticks(1)
            assertEquals(0, r.held)
        }
    }

    /** Low guard is a bit of the short attack; either may be a key or a button. */
    @Test
    fun lowGuardStaysWhenShortIsLetGo() {
        for (lowByKey in listOf(false, true)) for (shortByKey in listOf(false, true)) {
            if (lowByKey && shortByKey) continue // two keys: the original's handler decides
            val r = ArenaSession()
            fun low(down: Boolean) = if (lowByKey) r.key(Key.S, 's', down) else r.direction(4, down)
            fun short(down: Boolean) = if (shortByKey) r.key(Key.MoveEnd, '\u0000', down) else r.direction(6, down)
            low(true)
            short(true)
            r.ticks(2)
            assertEquals(6, r.held)
            short(false)
            r.ticks(2)
            assertEquals(4, r.held, "low by key: $lowByKey, short by key: $shortByKey")
            low(false)
            r.ticks(2)
            assertEquals(0, r.held)
        }
    }

    /** In the menus before the bout and the boxes after it: the map starts with nothing held. */
    @Test
    fun leavingTheArenaWhileNotLiveLetsGo() {
        for (afterABout in listOf(false, true)) {
            val r = ArenaSession(live = afterABout)
            r.live = false
            r.ticks(2)
            assertEquals(afterABout, r.s.actionStarted)
            r.key(Key.DirectionLeft, '\u0000', true)
            r.direction(8, true)
            for (b in 1..2) r.s.hostPointer(button(b, true))
            r.ticks(4)
            assertEquals(10 to 3, r.held to r.buttons)
            r.s.machine.context = InputContext.StrategicMap
            r.ticks(6)
            assertEquals(0 to 0, r.held to r.buttons, "after a bout: $afterABout")
            // The real releases come later and do nothing.
            r.s.machine.keyboard.flush()
            r.key(Key.DirectionLeft, '\u0000', false)
            r.direction(8, false)
            for (b in 1..2) r.s.hostPointer(button(b, false))
            assertTrue(r.s.machine.inputIdle)
        }
    }

    /** From the first bout to the end of the context, and not into another one that steers too. */
    @Test
    fun actionStartedLastsUntilTheContextEnds() {
        val r = ArenaSession(live = false)
        assertFalse(r.s.actionStarted)
        r.live = true
        r.ticks(1)
        r.live = false
        r.ticks(5)
        assertTrue(r.s.actionStarted)
        r.s.machine.context = race
        r.ticks(1)
        assertFalse(r.s.actionStarted)
    }

    @Test
    fun aFingerDownOverTheEndOfTheBoutIsNoClick() {
        for (first in listOf("up", "move", "timeout")) {
            val p = CanvasPointer()
            p.update(false, arena, touch(finger(1, 100f, down = true, was = false)), live = true)
            val due = requireNotNull(p.touch.dueAt)
            val out = when (first) {
                "move" -> p.update(false, arena, touch(finger(1, 101f, down = true, was = true), at = due + 1), live = false)
                "timeout" -> p.timeout(false, arena, due, live = false)
                else -> emptyList()
            } + p.update(false, arena, touch(finger(1, 101f, down = false, was = true), at = due + 2), live = false)
            assertEquals(emptyList(), out.filterIsInstance<GameAction.PointerButton>(), first)
            p.update(false, arena, touch(finger(2, 101f, down = true, was = false), at = due + 10), live = false)
            assertEquals(
                listOf<GameAction>(button(1, true), button(1, false)),
                p.update(false, arena, touch(finger(2, 101f, down = false, was = true), at = due + 20), live = false), "$first, the next tap",
            )
        }
    }

    @Test
    fun aMouseButtonHeldOverTheEndOfTheBoutIsNoClick() {
        for (pausedBefore in listOf(false, true)) {
            val r = ArenaSession()
            val p = CanvasPointer()
            fun mouse(x: Float, down: Int, kind: CanvasEvent.Kind = CanvasEvent.Kind.Other) =
                p.update(false, arena, this.mouse(x, down = down, kind = kind), r.live).onEach(r.s::hostPointer)
            mouse(100f, 0)
            assertTrue(button(1, true) in mouse(100f, 1, CanvasEvent.Kind.Press))
            r.ticks(2)
            assertEquals(1, r.buttons)
            if (pausedBefore) {
                p.clear()
                r.s.setPaused(GameSession.Pause.UserPaused, true)
                r.s.setPaused(GameSession.Pause.UserPaused, false)
            }
            r.live = false
            r.ticks(2)
            assertEquals(0, r.buttons)
            assertEquals(listOf<GameAction>(GameAction.PointerMove(101, 100)), mouse(101f, 1), "paused before: $pausedBefore")
            r.ticks(2)
            assertEquals(0, r.buttons)
            mouse(101f, 0)
            assertTrue(button(1, true) in mouse(101f, 1, CanvasEvent.Kind.Press))
            r.ticks(2)
            assertEquals(1, r.buttons)
        }
    }

    /** Q-INPUT-01: the end of the bout is no reason to move a pointer the game has placed. */
    @Test
    fun theEndOfTheBoutLeavesThePointerWhereTheGamePutIt() {
        val p = CanvasPointer()
        p.update(false, arena, mouse(100f), live = true)
        assertEquals(emptyList(), p.update(false, arena, mouse(100f), live = false))
    }
}
