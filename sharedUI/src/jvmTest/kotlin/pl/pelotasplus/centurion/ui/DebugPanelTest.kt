package pl.pelotasplus.centurion.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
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
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The debug panel in the [Shell], over the map, a land battle and a sea duel. */
class DebugPanelTest {
    private val ShellWiringTest.Host.m get() = s.machine
    private val ShellWiringTest.Host.money get() = GameState(m.ds).treasury

    /** The last key the map took. */
    private val ShellWiringTest.Host.mapKey get() = m.ds.u8(0xC07F)

    private fun host(session: GameSession, w: Int = 640, h: Int = 360, touch: Boolean = true, test: ShellWiringTest.Host.() -> Unit) {
        val settings = MemorySettingsStore(Settings(volume = 100, touchControls = touch))
        val host = ShellWiringTest.Host(w, h, 1f, MusicPlayer.silent(), null, settings, window = false, about = null, session = session)
        try {
            host.frames()
            host.test()
        } finally {
            host.scene.close()
        }
    }

    /** The map's own loop, with [money] and no legion or fleet but those of [setup], and nothing to draw it with. */
    private fun mapHost(
        money: Int = 120, w: Int = 640, h: Int = 360, touch: Boolean = true, setup: GameState.() -> Unit = {},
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
        host(session, w, h, touch) {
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
        entry: StrategicEntry, keys: String, w: Int = 640, h: Int = 360, test: ShellWiringTest.Host.() -> Unit,
    ) {
        val ready = readyOrSkip() ?: return
        host(GameSession(ready, BootOptions(biosTicks = 4), entry = entry), w, h) {
            var n = 0
            while (m.context != InputContext.LandBattle && m.context != InputContext.SeaDuel) {
                assertTrue(n++ < 100, "no event")
                s.post(GameAction.Confirm)
                frames(20)
            }
            for (key in keys) { s.post(GameAction.Char(key.code)); frames(6) }
            while (m.debugPoint == null) { assertTrue(n++ < 900, "no debug point"); frames(1) }
            test()
        }
    }

    /** Legion 0 in Alpes. */
    private fun realBattle(w: Int = 640, h: Int = 360, test: ShellWiringTest.Host.() -> Unit) = realEvent(
        StrategicEntry { m ->
            m.context = InputContext.StrategicMap
            with(GameHooks()) { landBattle(m, 11, 0, 0xFF) }
        },
        "b1", w, h, test,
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
    private fun ShellWiringTest.Host.scrollTo(start: String, nth: Int? = null) {
        for (step in listOf(-60f, 60f)) repeat(60) {
            val node = button(start, nth)
            if (node.boundsInRoot.height >= node.size.height - 0.5f) return
            val at = Offset(w - 100f, h / 2f)
            press(5, at)
            for (i in 1..4) move(5, at + Offset(0f, step * i / 4))
            lift(5)
        }
        error("$start is out of reach")
    }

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
            "Damage the enemy: 60 → 55", "Full crew: 61 of 100 → 100 of 100",
            "Put out the fire: burning → no fire", "Repair: 23 of 60 → 33 of 60",
        )
        assertEquals(log, texts().filter { "→" in it })
        goesOn()
    }

    /** The panel closes, no key gets into the fight, and it runs on. */
    private fun ShellWiringTest.Host.goesOn() {
        val at = m.debugPoint
        val tick = m.ticks
        frames(10)
        assertEquals(tick, m.ticks, "paused")
        tap("Debug")
        assertTrue(m.inputIdle)
        frames(60)
        assertTrue(m.ticks > tick)
        assertEquals(at, m.debugPoint)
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

    private fun ShellWiringTest.Host.tapScrolled(start: String) {
        scrollTo(start)
        tapHelper(start)
    }

    private companion object {
        const val MONEY = "Money +100"

        val BATTLE = listOf("Steady the legion", "Bring back the runaways", "Reinforce", "Shake the enemy")
        val DUEL = listOf("Repair", "Put out the fire", "Full crew", "Damage the enemy")

        const val ROME_CREW = 0xC380
        const val ROME_HULL = 0xC38F
        const val ROME_FIRE = 0xC3A1

        val CHOOSER = listOf("Previous", "Next")

        /** The helpers, Previous, Next and Undo. */
        const val MAP_BUTTONS = 22
    }
}
