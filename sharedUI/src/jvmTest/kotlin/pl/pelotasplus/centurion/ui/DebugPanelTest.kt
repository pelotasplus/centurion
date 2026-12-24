package pl.pelotasplus.centurion.ui

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.StrategicEntry
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.SaveReadResult
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.StrategicHooks
import pl.pelotasplus.centurion.strategic.strategicLoop
import pl.pelotasplus.centurion.timing.GameScheduler
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The debug panel in the [Shell], over the map and in every event. */
class DebugPanelTest {
    private val ShellWiringTest.Host.m get() = s.machine
    private val ShellWiringTest.Host.money get() = GameState(m.ds).treasury

    /** The last key the map took. */
    private val ShellWiringTest.Host.mapKey get() = m.ds.u8(0xC07F)

    private fun host(
        session: GameSession, w: Int = 640, h: Int = 360, touch: Boolean = true, window: Boolean = false,
        test: ShellWiringTest.Host.() -> Unit,
    ) {
        val settings = MemorySettingsStore(Settings(volume = 100, touchControls = touch))
        val host = ShellWiringTest.Host(w, h, 1f, MusicPlayer.silent(), null, settings, window, about = null, session = session)
        try {
            host.frames()
            host.test()
        } finally {
            host.scene.close()
        }
    }

    /** The map's own loop, with [money] and no legion or fleet but those of [setup], and nothing to draw it with. */
    private fun mapHost(
        money: Int = 120, w: Int = 640, h: Int = 360, touch: Boolean = true, window: Boolean = false,
        setup: GameState.() -> Unit = {},
        test: ShellWiringTest.Host.() -> Unit,
    ) {
        val session = GameSession(
            LoadResult.Ready(emptyMap()), BootOptions(biosTicks = 4),
            machineFactory = { _, _ -> GameMachine(TestSessions.keypadDs(), TestSessions.assets) },
            script = { m ->
                m.context = InputContext.StrategicMap
                GameState(m.ds).treasury = money
                provinceNames(m.ds)
                GameState(m.ds).run {
                    for (k in 0 until 12) setLegionType(k, 0xFF)
                    for (f in 0 until 3) setFleetStatus(f, 0xFF)
                    setup()
                }
                strategicLoop(m, object : StrategicHooks {})
                BootOutcome.Exit(0)
            },
        )
        host(session, w, h, touch, window) {
            assertEquals(DebugPoint.Map, m.debugPoint)
            test()
        }
    }

    /** "P0" to "P26". */
    private fun provinceNames(ds: DsImage) {
        for (p in 0 until 27) {
            val at = 0xF000 + 4 * p
            ds.w16(0x5222 + 2 * p, at)
            "P$p\u0000".forEachIndexed { i, c -> ds.w8(at + i, c.code) }
        }
    }

    /** The real map; null without the game data. */
    private fun realMap(saves: MemorySaveStorage = MemorySaveStorage(), w: Int = 640, h: Int = 360, test: ShellWiringTest.Host.() -> Unit) {
        val ready = readyOrSkip() ?: return
        host(mapSession(ready, saves = saves), w, h, touch = h < 500) {
            var n = 0
            while (m.debugPoint != DebugPoint.Map) {
                assertTrue(n++ < 100, "no map")
                if (m.context != InputContext.StrategicMap) s.post(GameAction.Confirm)
                frames(20)
            }
            test()
        }
    }

    /** The fight of [entry], from its first wait with a [DebugPoint]; null without the game data. */
    private fun realEvent(
        entry: StrategicEntry, keys: String, w: Int = 640, h: Int = 360,
        contexts: Set<InputContext> = setOf(InputContext.LandBattle, InputContext.SeaDuel), test: ShellWiringTest.Host.() -> Unit,
    ) {
        val ready = readyOrSkip() ?: return
        host(GameSession(ready, BootOptions(biosTicks = 4), entry = entry), w, h) {
            var n = 0
            while (m.context !in contexts) {
                assertTrue(n++ < 100, "no event")
                s.post(GameAction.Confirm)
                frames(20)
            }
            for (key in keys) if (key in CARDS) CARDS.indexOf(key).let { click(106 * (it % 3) + 52, 100 * (it / 3) + 47) } else { s.post(GameAction.Char(key.code)); frames(6) }
            while (m.debugPoint == null) { assertTrue(n++ < 900, "no debug point"); frames(1) }
            test()
        }
    }

    private fun ShellWiringTest.Host.click(x: Int, y: Int) {
        s.hostPointer(GameAction.PointerMove(x, y))
        for (down in listOf(true, false)) { s.hostPointer(GameAction.PointerButton(1, down)); frames(6) }
    }

    private fun games(event: suspend GameScheduler.(GameMachine) -> Unit) = StrategicEntry { m ->
        m.context = InputContext.StrategicMap
        GameState(m.ds).treasury = 200
        m.cursor.push(false)
        event(m)
    }

    /** A light chariot, some way on, damaged and with tired horses. */
    private fun realRace(w: Int = 640, h: Int = 360, test: ShellWiringTest.Host.() -> Unit) = realEvent(
        games { m -> with(GameHooks()) { race(m) } }, "lxry ", w, h, setOf(InputContext.ChariotRace),
    ) {
        frames(60)
        m.ds.w8(CHARIOT, 3)
        m.ds.w8(HORSES, 17)
        test()
    }

    /** A man of level 1 against one of level 3, the player's hurt. */
    private fun realBout(w: Int = 640, h: Int = 360, test: ShellWiringTest.Host.() -> Unit) = realEvent(
        games { m -> with(GameHooks()) { gladiatorShow(m) } }, "xx${CARDS[0]}2x${CARDS[4]}4x", w, h, setOf(InputContext.Arena),
    ) {
        frames(60)
        m.ds.w8(HEALTH, 4)
        m.ds.w8(OPPONENT, 20)
        test()
    }

    /** Legion 0 with Alpes, or with the queen. */
    private fun realTalk(province: Int = 11, w: Int = 640, h: Int = 360, test: ShellWiringTest.Host.() -> Unit) {
        val ready = readyOrSkip() ?: return
        val entry = games { m ->
            GameState(m.ds).run { rank = 7; popularity = 100 }
            with(GameHooks()) { parley(m, province, 0) }
        }
        host(GameSession(ready, BootOptions(biosTicks = 4), entry = entry), w, h) {
            var n = 0
            while (m.debugPoint == null) {
                assertTrue(n++ < 200, "no talk")
                // The scouts' report wants a click.
                if (m.context == InputContext.StrategicMap) click(159, 99) else s.post(GameAction.Confirm)
                frames(20)
            }
            test()
        }
    }

    /** Legion 0 in Alpes. */
    private fun realBattle(w: Int = 640, h: Int = 360, test: ShellWiringTest.Host.() -> Unit) = realEvent(
        StrategicEntry { m ->
            m.context = InputContext.StrategicMap
            with(GameHooks()) { landBattle(m, 11, 0, 0xFF) }
        },
        "b1", w, h, test = test,
    )

    /** Fleet 0 without a legion, one galleon and more, hit and burning. */
    private fun realDuel(w: Int = 640, h: Int = 360, test: ShellWiringTest.Host.() -> Unit) = realEvent(
        StrategicEntry { m ->
            m.context = InputContext.StrategicMap
            GameState(m.ds).run {
                for (f in listOf(0, 3)) {
                    setFleetLoc(f, 33)
                    setFleetStatus(f, 0)
                    setFleetLegion(f, 0xFF)
                    for (kind in 0..2) setShips(f, kind, if (kind == 2) 9 else 0)
                }
                setFleetHome(0, 0)
                setFleetHome(3, 1)
            }
            with(GameHooks()) { seaDuel(m, 0, 3) }
        },
        " ", w, h,
    ) {
        m.ds.w8(ROME_HULL, 23)
        m.ds.w8(ROME_FIRE, 40)
        m.ds.w16(ROME_CREW, 61)
        test()
    }

    /** Legions 2 and 5, and fleet 1 with nobody aboard. */
    private fun GameState.forces() {
        for ((k, number) in listOf(2 to 4, 5 to 9)) {
            setLegionType(k, 0)
            setLegionNumber(k, number)
            setLegionName(k, " Ital")
            setLegionLoc(k, k)
            setLegionFleet(k, 0xFF)
        }
        setFleetStatus(1, 1)
        setFleetLoc(1, 7)
        setFleetLegion(1, 0xFF)
        ds.w16(0x1102, 0xF200)
        "Fleet II\u0000".forEachIndexed { i, c -> ds.w8(0xF200 + i, c.code) }
    }

    /** By its first line, the label: a second one tells the value. Previous and Next stand in each chooser: the [nth]. */
    private fun ShellWiringTest.Host.button(start: String, nth: Int? = null): SemanticsNode =
        nodes().filter { SemanticsProperties.Role in it.config && text(it).let { t -> t == start || t.startsWith("$start\n") } }
            .let { if (nth == null) it.single() else it[nth] }

    private fun ShellWiringTest.Host.enabled(start: String) = SemanticsProperties.Disabled !in button(start).config

    /** Drags the panel with a finger until all of the button is in view. */
    private fun ShellWiringTest.Host.scrollTo(start: String, nth: Int? = null) = scrollTo { button(start, nth) }

    private fun ShellWiringTest.Host.scrollTo(node: () -> SemanticsNode) {
        repeat(120) {
            if (wholeInView(node())) return
            val step = if (node().positionInRoot.y > h / 2) -60f else 60f
            val at = Offset(w - 100f, h * 0.6f)
            press(5, at)
            for (i in 1..4) move(5, at + Offset(0f, step * i / 4))
            lift(5)
        }
        error("out of reach: ${text(node())}")
    }

    private fun ShellWiringTest.Host.wholeInView(node: SemanticsNode) = node.boundsInRoot.height >= node.size.height - 0.5f

    private fun ShellWiringTest.Host.tapHelper(start: String) = tap(text(button(start)))

    private fun ShellWiringTest.Host.step(start: String, chooser: Int) {
        scrollTo(start, chooser)
        val at = button(start, chooser).boundsInRoot.center
        press(6, at)
        lift(6)
    }

    @Test
    fun aFingerCanPressEveryHelper() = mapHost(setup = { forces() }) {
        tap("Debug")
        // A long log, so that the panel is higher than the window.
        repeat(25) { scrollTo(MONEY); tapHelper(MONEY) }
        assertEquals(2620, money)
        assertEquals(20, texts().count { "→" in it }, "the last lines of the log")
        val shell = setOf("Help", "Debug", "Settings", RIGHT_CLICK, MENU)
        val own = buttons().keys - shell
        assertEquals(MAP_BUTTONS, own.size, "$own")
        for (label in own) {
            val name = label.substringBefore("\n")
            for (nth in if (name in CHOOSER) 0..2 else 0..0) {
                scrollTo(name, nth)
                assertTrue(button(name, nth).size.height >= 48, "$name $nth")
            }
        }
        scrollTo("Undo")
        tapHelper("Undo")
        assertEquals(2520, money)
    }

    private fun ShellWiringTest.Host.assertHelpers(helpers: List<String>) {
        for (name in helpers) {
            scrollTo(name)
            assertTrue(button(name).size.height >= 48, name)
        }
        assertTrue(buttons().keys.none { it.startsWith("Money") || it == "Undo" || it in CHOOSER }, "${buttons().keys}")
        assertFalse(m.debugModified, "looking changes nothing")
    }

    @Test
    fun aFingerCanPressTheHelpersOfABattle() = realBattle {
        tap("Debug")
        assertTrue("Land battle" in texts(), "${texts()}")
        assertHelpers(BATTLE)
        assertFalse(enabled("Bring back the runaways"))
        assertTrue("Nobody is running." in texts())
        tapScrolled("Steady the legion")
        assertEquals("Steady the legion\nnow morale 99", text(button("Steady the legion")))
        assertTrue("99 is the most." in texts())
        tapScrolled("Shake the enemy")
        assertEquals(2, texts().count { "→" in it }, "${texts()}")
        goesOn()
    }

    @Test
    fun aFingerCanPressTheHelpersOfADuel() = realDuel {
        tap("Debug")
        assertTrue("Sea duel" in texts(), "${texts()}")
        assertHelpers(DUEL)
        for (name in DUEL) tapScrolled(name)
        val log = listOf(
            "Damage the enemy: hull 60 → hull 55", "Full crew: 61 of 100 → 100 of 100",
            "Put out the fire: burning → no fire", "Repair: hull 23 of 60 → hull 33 of 60",
        )
        assertEquals(log, texts().filter { "→" in it })
        goesOn()
    }

    private fun ShellWiringTest.Host.openInSettings() {
        tap("Settings")
        tap("Debug")
        assertTrue(state.debugOpen)
    }

    @Test
    fun aFingerCanPressTheHelpersOfARace() = realRace {
        openInSettings()
        assertTrue("Chariot race" in texts(), "${texts()}")
        assertHelpers(RACE)
        for (name in RACE) tapScrolled(name)
        assertEquals(
            listOf(
                "Slow the others: top speed 110, 110, 110 → top speed 105, 105, 105",
                "Rest the horses: 17 of 40 → 27 of 40", "Mend the chariot: 3 of 10 → 10 of 10",
            ),
            texts().filter { "→" in it },
        )
        assertFalse(enabled("Mend the chariot"))
        assertTrue("It is whole." in texts())
        goesOn { key(Key.F12) }
    }

    @Test
    fun aFingerCanPressTheHelpersOfABout() = realBout {
        openInSettings()
        assertTrue("Gladiators" in texts(), "${texts()}")
        assertHelpers(BOUT)
        for (name in BOUT) tapScrolled(name)
        assertEquals(9, m.ds.u8(HEALTH))
        assertEquals(15, m.ds.u8(OPPONENT))
        assertEquals(3, texts().count { "→" in it }, "${texts()}")
        goesOn { key(Key.F12) }
    }

    @Test
    fun theHintHasNoButton() {
        for (province in listOf(11, 2)) realTalk(province) {
            val before = buttons().keys
            tap("Debug")
            assertEquals(before + INSPECTOR, buttons().keys, "no button of its own")
            val hint = texts().single { it.startsWith("What will they say?\n") }.lines().drop(1)
            assertTrue(hint.size in 2..3 && hint.all { ": " in it }, "$hint")
        }
    }

    @Test
    fun theHintDoesNotMarkTheGame() = realTalk {
        val ds = m.ds.bytes.copyOf()
        val rng = m.rng.state()
        val tick = m.ticks
        tap("Debug")
        val at = nodes().single { text(it).startsWith("What will they say?") }.boundsInRoot.center
        press(6, at)
        lift(6)
        tap("Debug")
        assertFalse(m.debugModified || state.debugOpen)
        assertEquals(rng, m.rng.state())
        assertTrue(m.debugPoint is DebugPoint.Talk && m.ticks >= tick)
        frames(20)
        tap("Debug")
        assertFalse(GAME_CHANGED in texts())
        // The pointer, the timers and the keyboard live on; the game's own data do not change.
        for (at2 in GameState.PROVINCES until GameState.PROVINCES + 27 * 32) assertEquals(ds[at2], m.ds.bytes[at2])
    }

    /** The panel closes, no key gets into the fight, and it runs on. */
    private fun ShellWiringTest.Host.goesOn(close: ShellWiringTest.Host.() -> Unit = { tap("Debug") }) {
        val at = m.debugPoint
        val tick = m.ticks
        frames(10)
        assertEquals(tick, m.ticks, "paused")
        close()
        assertTrue(m.inputIdle)
        frames(60)
        assertTrue(m.ticks > tick)
        var n = 0
        while (m.debugPoint != at) { assertTrue(n++ < 20, "it does not go on"); frames(1) }
        assertTrue(m.debugModified)
    }

    @Test
    fun theChooserPicksTheProvince() = mapHost {
        fun status() = (0 until 27).map { GameState(m.ds).provinceStatus(it) }
        val none = List(27) { 0 }
        tap("Debug")
        assertTrue("P0" in texts())
        scrollTo("Next")
        tapHelper("Next")
        assertTrue("P1" in texts() && "P0" !in texts(), "${texts()}")
        assertEquals(none, status(), "looking changes nothing")
        assertFalse(m.debugModified)
        tap("Debug")
        tap("Debug")
        assertTrue("P1" in texts(), "still chosen")
        assertEquals("Make Roman\nnow not Rome's", text(button("Make Roman")))
        scrollTo("Make Roman")
        tapHelper("Make Roman")
        assertEquals(none.toMutableList().also { it[1] = 1 }, status())
        assertFalse(enabled("Make Roman"))
        assertTrue("Rome's already." in texts())
        scrollTo("Previous")
        repeat(2) { tapHelper("Previous") }
        assertTrue("P26" in texts())
        assertTrue(enabled("Make Roman"))
        tapHelper("Next")
        assertTrue("P0" in texts())
    }

    @Test
    fun theChoosersOfferWhatThereIs() = mapHost(setup = { forces() }) {
        val s = GameState(m.ds)
        tap("Debug")
        assertTrue("IV Ital in P2" in texts() && "Fleet II in P7" in texts(), "${texts()}")
        step("Next", 1)
        assertTrue("IX Ital in P5" in texts(), "${texts()}")
        tapScrolled("Best courage")
        assertEquals(listOf(0, 99), listOf(2, 5).map(s::legionCourage))
        assertTrue("IX Ital, Best courage: 0 → 99" in texts(), "${texts()}")
        step("Next", 1)
        assertTrue("IV Ital in P2" in texts(), "round again")
        step("Previous", 1)
        assertTrue("IX Ital in P5" in texts())
        tapScrolled("5 ships of each")
        assertEquals(listOf(5, 5, 5), (0..2).map { s.ships(1, it) })
        assertTrue("Fleet II, 5 ships of each: 0, 0, 0 → 5, 5, 5" in texts(), "${texts()}")
        for (step in CHOOSER) {
            step(step, 2)
            assertTrue("Fleet II in P7" in texts(), "the only one")
        }
        // The chosen legion is lost; any button shows the new values.
        s.setLegionType(5, 0xFF)
        s.setLegionFleet(2, 1)
        step("Next", 0)
        assertTrue("IV Ital on Fleet II" in texts(), "${texts()}")
    }

    @Test
    fun withoutLegionsAndFleetsTheyAreNotOffered() = mapHost {
        tap("Debug")
        assertTrue("You have no legion." in texts() && "You have no fleet." in texts(), "${texts()}")
        assertTrue(buttons().keys.none { "ourage" in it || "ship" in it }, "${buttons().keys}")
        button("Next")
        scrollTo("Free all")
    }

    @Test
    fun theLogNamesTheProvince() = mapHost {
        tap("Debug")
        scrollTo("Make Roman")
        tapHelper("Make Roman")
        assertTrue(texts().any { it.startsWith("P0, Make Roman: ") }, "${texts()}")
        scrollTo("Undo")
        tapHelper("Undo")
        assertEquals(0, GameState(m.ds).provinceStatus(0))
        assertTrue(texts().any { it.startsWith("Undo P0, Make Roman: ") }, "${texts()}")
    }

    @Test
    fun theNotesShow() = mapHost {
        for (p in 0 until 27) GameState(m.ds).setProvinceStatus(p, 1)
        tap("Debug")
        assertTrue(texts().any { it.startsWith("You hold every province") }, "${texts()}")
        assertTrue(texts().any { it.startsWith("The year decides") })
    }

    @Test
    fun aGreyHelperSaysWhy() = mapHost(money = 9999) {
        tap("Debug")
        assertFalse(enabled(MONEY))
        assertTrue("9999 is the most." in texts(), "${texts()}")
        tapHelper(MONEY)
        assertFalse(m.debugModified)
        assertFalse(enabled("Undo"))
    }

    @Test
    fun aNewValueShowsAtOnce() = mapHost {
        tap("Debug")
        assertEquals("Money +100\nnow 120", text(button(MONEY)))
        assertFalse(GAME_CHANGED in texts())
        for (now in listOf(220, 320)) {
            tapHelper(MONEY)
            assertEquals("Money +100\nnow $now", text(button(MONEY)))
        }
        assertEquals(listOf("Money +100: 220 → 320", "Money +100: 120 → 220"), texts().filter { "→" in it })
        assertTrue(GAME_CHANGED in texts())
        tapHelper("Undo")
        assertEquals("Money +100\nnow 220", text(button(MONEY)))
        assertFalse(enabled("Undo"))
        assertTrue("Undo Money +100: 320 → 220" in texts())
    }

    @Test
    fun keysWorkThePanelNotTheGame() = mapHost(touch = false) {
        key(Key.F12)
        tabTo { button(MONEY) }
        key(Key.Enter)
        assertEquals(220, money)
        key(Key.Enter)
        assertEquals(320, money, "the focus stays")
        tabTo { button("Undo") }
        for (key in listOf(Key.DirectionUp, Key.DirectionDown, Key.Escape, Key.E, Key.Q)) key(key)
        assertEquals(0, mapKey)
        assertTrue(m.inputIdle)
        assertEquals(DebugPoint.Map, m.debugPoint)
    }

    /** A button that greys under the focus would take the keys with it. */
    @Test
    fun theKeysWorkOnAfterAButtonGreys() {
        for (last in listOf(MONEY, "Undo")) mapHost(money = 9850, touch = false) {
            key(Key.F12)
            tabTo { button(MONEY) }
            key(Key.Enter)
            tabTo { button(last) }
            key(Key.Enter)
            assertFalse(enabled(last), last)
            key(Key.F1)
            assertTrue(state.helpOpen, last)
            tabTo { button(if (last == MONEY) "Undo" else MONEY) }
        }
    }

    /** Down since the panel, its repeats would count on the map. */
    @Test
    fun aKeyHeldInThePanelIsSilentUntilLetGo() = mapHost(touch = false) {
        fun x(down: Boolean) = keyEvent(Key.X, down, 'x'.code)
        key(Key.F12)
        x(true)
        key(Key.F12)
        assertFalse(s.paused)
        repeat(3) { x(true) }
        assertEquals(0, mapKey)
        x(false)
        x(true)
        assertEquals('x'.code, mapKey, "pressed anew")
    }

    @Test
    fun closingDrawsTheMapAgain() {
        val ways = mapOf<String, ShellWiringTest.Host.() -> Unit>(
            "F12" to { key(Key.F12) },
            "the button" to { tap("Debug") },
            "Settings" to { state.debugFromSettings(); frames() },
        )
        for ((way, close) in ways) realMap {
            tap("Debug")
            close()
            assertFalse(s.paused, way)
            assertEquals(0, mapKey, "$way: nothing changed")
            tap("Debug")
            tapHelper(MONEY)
            assertEquals(300, money)
            assertEquals(0, mapKey)
            close()
            assertEquals('M'.code, mapKey, way)
            frames(20)
            assertEquals(DebugPoint.Map, m.debugPoint, way)
            assertTrue(m.inputIdle, way)
        }
    }

    @Test
    fun savedAndLoadedGamesStayMarked() {
        val saves = MemorySaveStorage()
        realMap(saves) {
            fun type(keys: String) = keys.forEach { s.post(GameAction.Char(it.code)); frames(6) }
            fun menu(keys: String) { s.post(GameAction.Cancel); frames(6); type(keys) }
            tap("Debug")
            tapHelper(MONEY)
            tap("Debug")
            frames(10)
            menu("s5Rich")
            s.post(GameAction.Confirm)
            frames(20)
            assertEquals(SaveChunks.SIZE, assertIs<SaveReadResult.Ok>(saves.read(4)).bytes.size)
            assertTrue(saves.readMeta(4)!!.debugModified)

            menu("n")
            frames(20)
            tap("Debug")
            assertFalse(m.debugModified || GAME_CHANGED in texts(), "New Game")
            assertFalse(enabled("Undo"))
            tap("Debug")
            menu("l5")
            frames(20)
            assertEquals(300, money)
            tap("Debug")
            assertTrue(m.debugModified && GAME_CHANGED in texts(), "loaded")
            assertFalse(enabled("Undo"))
        }
    }

    private fun ShellWiringTest.Host.openInspector() {
        tap("Debug")
        tapScrolled(INSPECTOR)
        assertTrue(WARNING in texts(), "${texts()}")
    }

    /** A key as the desktop sends it: pressed, typed, let go. */
    private fun ShellWiringTest.Host.type(text: String) {
        for (c in text) {
            val key = Key(java.awt.event.KeyEvent.getExtendedKeyCodeForChar(c.code))
            keyEvent(key, down = true, c.code)
            typed(c)
            keyEvent(key, down = false, c.code)
        }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun ShellWiringTest.Host.typed(c: Char) {
        val awt = java.awt.event.KeyEvent(java.awt.Canvas(), java.awt.event.KeyEvent.KEY_TYPED, 0, 0, java.awt.event.KeyEvent.VK_UNDEFINED, c)
        scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, c.code, nativeEvent = awt))
        frames()
    }

    private fun ShellWiringTest.Host.field() = nodes().single { SemanticsProperties.EditableText in it.config }

    private fun ShellWiringTest.Host.fieldText() = field().config[SemanticsProperties.EditableText].text

    private fun ShellWiringTest.Host.tapNode(node: () -> SemanticsNode) {
        scrollTo(node)
        press(7, node().boundsInRoot.center)
        lift(7)
    }

    private fun name(at: Int) = at.toString(16).uppercase().padStart(4, '0')

    private fun ShellWiringTest.Host.address(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription)?.single()

    /** The bytes that show, by address. */
    private fun ShellWiringTest.Host.bytes(): Map<String, String> =
        nodes().filter { SemanticsProperties.Selected in it.config }.associate { address(it)!! to text(it) }

    private fun ShellWiringTest.Host.chosenByte() =
        address(nodes().single { it.config.getOrNull(SemanticsProperties.Selected) == true })

    private fun ShellWiringTest.Host.enter(text: String, button: String) {
        tapNode { field() }
        type(text)
        tapScrolled(button)
    }

    @Test
    fun theInspectorAlwaysWarnsAndLeadsBack() {
        for ((w, h) in listOf(960 to 720, 640 to 360, 360 to 640)) for (touch in listOf(true, false)) mapHost(w = w, h = h, touch = touch) {
            fun check(where: String) {
                for (node in listOf(nodes().single { text(it) == WARNING }, button(BACK))) assertTrue(wholeInView(node), "${w}x$h $touch $where")
            }
            tap("Debug")
            assertFalse(WARNING in texts())
            tapScrolled(INSPECTOR)
            check("at the top")
            scrollTo("Set seed")
            check("at the end")
            tap("Help")
            check("below the help")
            tap("Help")
            tapHelper(BACK)
            assertFalse(WARNING in texts())
            button(MONEY)
            tapScrolled(INSPECTOR)
            tap("Debug")
            assertFalse(WARNING in texts() || s.paused)
            tap("Debug")
            button(MONEY)
        }
    }

    @Test
    fun aFingerCanUseTheInspector() = mapHost {
        openInspector()
        val shell = setOf("Help", "Debug", "Settings", RIGHT_CLICK, MENU)
        assertEquals((0 until 16).map { name(PROVINCES + it) }, bytes().keys.toList())
        for (cell in nodes().filter { SemanticsProperties.Selected in it.config }) assertTrue(cell.size.height >= 48 && cell.size.width >= 48)
        val own = nodes().filter { SemanticsProperties.Role in it.config && SemanticsProperties.Selected !in it.config }.map { text(it).lines().first() } - shell
        assertTrue(own.containsAll(listOf(BACK, "Undo", "Previous", "Next", "Go to", "Set 526C", "Set seed", "Provinces", "Gladiators")), "$own")
        for (label in own) {
            scrollTo(label)
            assertTrue(button(label).size.let { it.height >= 48 && it.width >= 48 }, label)
        }
        assertFalse(m.debugModified, "looking changes nothing")

        tapScrolled("Legions")
        assertEquals(name(LEGIONS), chosenByte())
        tapNode { nodes().single { address(it) == name(LEGIONS + 6) } }
        assertEquals(name(LEGIONS + 6), chosenByte())
        enter("1f", "Set 191E")
        assertEquals(0x1F, m.ds.u8(LEGIONS + 6))
        assertEquals("1F", bytes()["191E"])
        assertEquals("", fieldText())
        assertTrue("Byte 191E: 00 → 1F" in texts() && GAME_CHANGED in texts(), "${texts()}")
        tapScrolled("Undo")
        assertEquals(0, m.ds.u8(LEGIONS + 6))
        assertFalse(enabled("Undo"))

        tapScrolled("Next")
        assertEquals(name(LEGIONS + 16), chosenByte())
        tapScrolled("Previous")
        assertEquals(name(LEGIONS), bytes().keys.first())
        enter("fffe", "Go to")
        assertEquals("FFFE", chosenByte())
        assertEquals("FFFF", bytes().keys.last())
        tapScrolled("Next")
        assertEquals("FFFF", bytes().keys.last())
        enter("0", "Go to")
        tapScrolled("Previous")
        assertEquals("0000", chosenByte())

        enter("12 abcd", "Set seed")
        assertEquals(0x12 to 0xABCD, m.rng.state())
        assertEquals("Set seed\nnow 0012 ABCD", text(button("Set seed")))
        assertEquals(DebugPoint.Map, m.debugPoint)
    }

    @Test
    fun badHexSaysWhy() = mapHost {
        openInspector()
        val before = m.ds.bytes.copyOf()
        for ((typed, button, why) in listOf(
            Triple("xyz", "Set 526C", "A byte is 00 to FF."), Triple("12345", "Go to", "An address is 0000 to FFFF."),
            Triple("12", "Set seed", "A seed is two words, like 1234 ABCD."), Triple("0", "Set 526C", "It is 00 already."),
        )) {
            while (fieldText().isNotEmpty()) { tapNode { field() }; key(Key.MoveEnd); key(Key.Backspace) }
            enter(typed, button)
            assertTrue(wholeInView(nodes().single { text(it) == why }), "$typed: ${texts()}")
            assertEquals(typed, fieldText(), "it stays, to be put right")
        }
        assertTrue(before.contentEquals(m.ds.bytes))
        assertFalse(m.debugModified)
    }

    @Test
    fun theInspectorOnlyLooksWithoutAPoint() = host(
        TestSessions.session(TestSessions::keypadDs, MusicPlayer.silent()).also { it.machine.context = InputContext.StrategicMap },
    ) {
        assertEquals(null, m.debugPoint)
        openInspector()
        assertEquals(16, bytes().size)
        enter("1", "Set 526C")
        assertTrue("Not now: only on the map and in events." in texts(), "${texts()}")
        assertEquals(0, m.ds.u8(PROVINCES))
        assertFalse(m.debugModified)
    }

    @Test
    fun typedKeysStayInTheField() = mapHost(touch = false) {
        key(Key.F12)
        tabTo { button(INSPECTOR) }
        key(Key.Enter)
        tabTo { field() }
        type("eqmswf d1")
        assertEquals("eqmswf d1", fieldText())
        for (key in listOf(Key.DirectionUp, Key.DirectionDown, Key.Escape)) key(key)
        tabTo { field() }
        key(Key.MoveEnd)
        repeat(9) { key(Key.Backspace) }
        assertEquals("", fieldText())
        type("2a")
        key(Key.Enter)
        assertEquals(0x2A, m.ds.u8(PROVINCES))
        key(Key.Enter)
        assertEquals("Byte 526C: 00 → 2A", texts().single { "→" in it })
        assertFalse(texts().any { it.startsWith("A byte is") }, "Enter in an empty field does nothing")
        assertTrue(state.debugOpen && !state.helpOpen && !state.settingsOpen)
        assertTrue(m.inputIdle)
        assertEquals(0, mapKey)
    }

    @Test
    fun theShellsKeysWorkFromTheField() = mapHost(touch = false, window = true) {
        openInspector()
        tapNode { field() }
        type("1")
        for (open in listOf(true, false)) { key(Key.F1); assertEquals(open, state.helpOpen) }
        key(Key.F11)
        assertEquals(1, toggled)
        keyEvent(Key.F, down = true, codePoint = 6, ctrl = true, meta = true)
        keyEvent(Key.F, down = false, codePoint = 6, ctrl = true, meta = true)
        assertEquals(2, toggled)
        type("2")
        assertEquals("12", fieldText(), "typing goes on")
        key(Key.F2)
        assertTrue(state.settingsOpen)
        assertEquals(0, mapKey)
    }

    /** Down in the field, its repeats would count on the map. */
    @Test
    fun aKeyHeldInTheFieldIsSilentUntilLetGo() = mapHost(touch = false) {
        fun x(down: Boolean) = keyEvent(Key.X, down, 'x'.code)
        openInspector()
        tapNode { field() }
        x(true)
        typed('x')
        assertEquals("x", fieldText())
        key(Key.F12)
        assertFalse(s.paused)
        repeat(3) { x(true); typed('x') }
        assertEquals(0, mapKey)
        x(false)
        x(true)
        assertEquals('x'.code, mapKey, "pressed anew")
    }

    /** The buttons between the pages leave with the focus on them. */
    @Test
    fun theKeysWorkOnBetweenThePages() = mapHost(touch = false) {
        key(Key.F12)
        for (way in listOf(INSPECTOR, BACK, INSPECTOR)) {
            tabTo { button(way) }
            key(Key.Enter)
            for (open in listOf(true, false)) { key(Key.F1); assertEquals(open, state.helpOpen, way) }
        }
        tabTo { field() }
        type("1")
        key(Key.F12)
        assertFalse(state.debugOpen)
        key(Key.F12)
        assertTrue(state.debugOpen)
    }

    @Test
    fun lookingWithTheInspectorChangesNothing() = realMap {
        openInspector()
        val before = m.ds.bytes.copyOf()
        val tick = m.ticks
        for (place in listOf("Provinces", "Legions", "Fleets", "Armies", "Gladiators", "Next", "Previous")) tapScrolled(place)
        enter("c8", "Go to")
        assertEquals("00C8", chosenByte())
        tapHelper(BACK)
        tapScrolled(INSPECTOR)
        assertEquals("00C8", chosenByte(), "still there")
        assertTrue(before.contentEquals(m.ds.bytes))
        assertEquals(tick, m.ticks)
        tap("Debug")
        assertFalse(m.debugModified)
        assertTrue(m.inputIdle)
        assertEquals(0, mapKey)
    }

    @Test
    fun theInspectorKnowsTheEvent() = realRace {
        openInSettings()
        tapScrolled(INSPECTOR)
        tapScrolled("Race")
        assertEquals("C2BE", chosenByte())
        tapNode { nodes().single { address(it) == "C2C7" } }
        enter("60", "Set C2C7")
        assertEquals(0x60, m.ds.u8(0xC2C7))
        assertFalse("Undo" in buttons().keys)
        goesOn { key(Key.F12) }
    }

    /** Names without an end are 64 KB long. */
    @Test
    fun brokenMemoryStillShows() = mapHost(setup = { forces() }) {
        openInspector()
        for (byte in listOf(0x41, 0xFF, 0x0A)) {
            m.ds.bytes.fill(byte.toByte())
            tapHelper(BACK)
            button(MONEY)
            tapScrolled(INSPECTOR)
            enter("1", "Set 526C")
            tapNode { field() }
        }
    }

    /** For the eye: `task9-inspector-<size>.png`. */
    @Test
    fun inspectorPictures() {
        val dir = System.getenv("CENTURION_EVIDENCE_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        for ((w, h) in listOf(960 to 720, 640 to 360)) realMap(w = w, h = h) {
            openInspector()
            enter("2a", "Set 526C")
            tapNode { field() }
            type("zz")
            tapScrolled("Set 526C")
            frames(40)
            File(dir, "task9-inspector-${w}x$h.png").writeBytes(picture())
            scrollTo("Set seed")
            frames(40)
            File(dir, "task9-inspector-end-${w}x$h.png").writeBytes(picture())
        }
    }

    /** For the eye: `task7b-debug-<what>-<size>.png`, scrolled to the helpers for legions, fleets and gladiators. */
    @Test
    fun debugPictures() {
        val dir = System.getenv("CENTURION_EVIDENCE_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        for ((w, h) in listOf(960 to 720, 640 to 360)) realMap(w = w, h = h) {
            fun picture(what: String) {
                frames(40)
                File(dir, "task7b-debug-$what-${w}x$h.png").writeBytes(picture())
            }
            tap("Debug")
            scrollTo("Free all")
            picture("none")
            tap("Debug")
            GameState(m.ds).run {
                for ((kind, n) in listOf(64, 53, 37).withIndex()) setShips(0, kind, n)
                setFleetLoc(0, 32)
                setFleetStatus(0, 1)
                setFleetLegion(0, 0xFF)
                setLegionStatus(0, 1)
                for (man in listOf(2, 5)) ds.w8(0x7E43 + 10 * man, 1)
            }
            tap("Debug")
            for ((what, button) in listOf("legion" to "Legion acts again", "fleet" to "Fleet acts again", "gladiators" to "Free all")) {
                tapScrolled(button)
                picture(what)
            }
        }
    }

    /** For the eye: `task8a-debug-<battle|sea>-<size>.png`. */
    @Test
    fun eventPictures() {
        val dir = System.getenv("CENTURION_EVIDENCE_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        for ((w, h) in listOf(960 to 720, 640 to 360)) {
            fun ShellWiringTest.Host.picture(what: String) {
                frames(40)
                File(dir, "task8a-debug-$what-${w}x$h.png").writeBytes(picture())
            }
            realBattle(w, h) {
                frames(450)
                tap("Debug")
                tapScrolled("Shake the enemy")
                picture("battle")
            }
            realDuel(w, h) {
                tap("Debug")
                tapScrolled("Damage the enemy")
                picture("sea")
            }
        }
    }

    /** For the eye: `task8b-debug-<race|bout|talk>-<size>.png`. */
    @Test
    fun gamesAndTalkPictures() {
        val dir = System.getenv("CENTURION_EVIDENCE_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        for ((w, h) in listOf(960 to 720, 640 to 360)) {
            fun ShellWiringTest.Host.picture(what: String) {
                frames(40)
                File(dir, "task8b-debug-$what-${w}x$h.png").writeBytes(picture())
            }
            realRace(w, h) {
                openInSettings()
                tapScrolled("Mend the chariot")
                picture("race")
            }
            realBout(w, h) {
                openInSettings()
                tapScrolled("Heal")
                picture("bout")
            }
            realTalk(w = w, h = h) {
                tap("Debug")
                picture("talk")
            }
        }
    }

    private fun ShellWiringTest.Host.tapScrolled(start: String) {
        scrollTo(start)
        tapHelper(start)
    }

    private companion object {
        const val MONEY = "Money +100"

        val BATTLE = listOf("Steady the legion", "Bring back the runaways", "Reinforce", "Shake the enemy")
        val DUEL = listOf("Repair", "Put out the fire", "Full crew", "Damage the enemy")

        val RACE = listOf("Mend the chariot", "Rest the horses", "Slow the others")
        val BOUT = listOf("Heal", "Weaken the opponent", "Please the crowd")

        /** In the keys of an event: a click on one of the six gladiators. */
        const val CARDS = "ABCDEF"

        const val CHARIOT = 0xC303
        const val HORSES = 0xC304
        const val HEALTH = 0xAA5C
        const val OPPONENT = 0xAA74
        const val ROME_CREW = 0xC380
        const val ROME_HULL = 0xC38F
        const val ROME_FIRE = 0xC3A1

        val CHOOSER = listOf("Previous", "Next")

        /** The helpers, Previous, Next, Undo and Inspector…. */
        const val MAP_BUTTONS = 23

        const val INSPECTOR = "Inspector…"
        const val WARNING = "This can break the game."
        const val BACK = "Helpers"
        const val PROVINCES = 0x526C
        const val LEGIONS = 0x1918
    }
}
