package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.SaveMeta
import pl.pelotasplus.centurion.strategic.SaveLoadTest.Companion.saveLoadDs
import pl.pelotasplus.centurion.strategic.StrategicAssets
import pl.pelotasplus.centurion.strategic.loadFile
import pl.pelotasplus.centurion.strategic.newGame
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DebugMenuTest {
    /** Waits at [point] with [money]. Slots 0 (clean) and 1 (marked) and New Game hold the same game with 220. */
    private class Game(money: Int = 120, point: DebugPoint? = DebugPoint.Map) {
        val m: GameMachine
        val menu: DebugMenu

        init {
            val ds = saveLoadDs()
            GameState(ds).treasury = 220
            val save = SaveChunks.gather(ds)
            val saves = MemorySaveStorage(mapOf(0 to save, 1 to save))
            saves.writeMeta(1, SaveMeta(debugModified = true))
            val assets = object : StrategicAssets {
                override val mapCbm = ByteArray(0)
                override val newGame = save
            }
            m = GameMachine(ds, SyntheticBoot.assets(), strategic = assets, saves = saves)
            GameState(ds).treasury = money
            m.debugPoint = point
            menu = DebugMenu(m)
        }

        val money get() = GameState(m.ds).treasury
        fun give() = menu.run(MONEY)

        /** The next [n] keys the game reads. */
        fun keys(n: Int = 20): String = buildString {
            repeat(n) { m.tick(); m.keyboard.read().let { if (it != 0) append(it.toChar()) } }
        }
    }

    @Test
    fun moneyIsLoggedAndMarked() = with(Game()) {
        assertEquals(MAP_HELPERS, menu.helpers())
        val before = m.ds.bytes.copyOf()
        val rng = m.rng.state()
        give()
        assertEquals(220, money)
        assertEquals(listOf("Money +100: 120 → 220"), menu.log)
        assertTrue(m.debugModified)
        assertEquals(rng to 0L, m.rng.state() to m.ticks)
        assertEquals(setOf(0x634A), before.indices.filter { before[it] != m.ds.bytes[it] }.toSet())
    }

    @Test
    fun moneyStopsAtItsLimit() = with(Game(9950)) {
        give()
        assertEquals(9999, money)
        assertEquals("9999 is the most.", MONEY.why(m.ds, DebugPoint.Map, 0))
    }

    @Test
    fun aValueBeyondTheLimitStays() = with(Game(12000)) {
        give()
        assertEquals(12000, money)
        assertFalse(m.debugModified)
    }

    @Test
    fun nothingChangedLeavesNoMark() = with(Game(9999)) {
        give()
        menu.edit("Nothing", { "" }) { it.w16(0x634A, 9999) }
        assertUntouched()
    }

    @Test
    fun aReadOnlyLineDoesNothing() = with(Game()) {
        menu.run(helper(apply = null))
        assertUntouched()
    }

    @Test
    fun aHelperWithAReasonDoesNothing() = with(Game()) {
        menu.run(helper(why = "Not now.") { ds, _, _ -> ds.w8(0, 7) })
        assertUntouched()
    }

    @Test
    fun aHelperGetsItsPointAndRecord() = with(Game(point = DebugPoint.Battle(3))) {
        menu.run(helper { ds, point, i -> ds.w8(0x634A, (point as DebugPoint.Battle).legion * 10 + i) }, index = 5)
        assertEquals(35, money)
        assertEquals(listOf("Test: 120 → 35"), menu.log)
    }

    @Test
    fun undoRestoresTheBytes() = with(Game()) {
        val before = m.ds.bytes.copyOf()
        assertFalse(menu.canUndo)
        give()
        assertTrue(menu.canUndo)
        menu.undo()
        assertContentEquals(before, m.ds.bytes)
        assertEquals("Undo Money +100: 220 → 120", menu.log.last())
        assertFalse(menu.canUndo)
        menu.undo()
        assertEquals(120 to 2, money to menu.log.size)
    }

    @Test
    fun undoMarksTheGame() = with(Game()) {
        give()
        m.debugModified = false
        menu.undo()
        assertTrue(m.debugModified)
        menu.closed()
        assertEquals("M", keys())
    }

    /** The game goes on then: a legion may stand in a province made Roman, and would be stuck there. */
    @Test
    fun undoIsGoneOnceThePanelCloses() = with(Game()) {
        give()
        menu.closed()
        assertFalse(menu.canUndo)
        menu.undo()
        assertEquals(220, money)
        assertEquals(1, menu.log.size, "the log stays")
        give()
        assertTrue(menu.canUndo, "the next edit has its own")
    }

    @Test
    fun undoWorksOnTheMapOnly() = with(Game()) {
        give()
        m.debugPoint = DebugPoint.Race
        assertFalse(menu.canUndo)
        menu.undo()
        assertEquals(220, money)
        // The last edit is no longer the one on the map.
        menu.edit("Other", { "" }) { it.w8(0, 7) }
        m.debugPoint = DebugPoint.Map
        assertFalse(menu.canUndo)
    }

    @Test
    fun undoIsGoneAfterLoadAndNewGame() {
        val ways = mapOf<String, (GameMachine) -> Unit>(
            "load" to { m -> m.start { loadFile(m, 0) } },
            "new game" to { m -> newGame(m) },
        )
        for ((way, replace) in ways) with(Game()) {
            give()
            replace(m)
            assertEquals(1, m.gamesReplaced, way)
            m.debugPoint = DebugPoint.Map
            assertEquals(220, money, "$way: the same bytes")
            assertFalse(menu.canUndo, way)
            menu.undo()
            assertEquals(220, money, way)
            assertFalse(m.debugModified, way)
            assertEquals(emptyList(), menu.log, way)
            menu.closed()
            assertEquals("", keys(), "$way: no redraw")
        }
    }

    @Test
    fun aMarkedSaveStaysMarked() = with(Game()) {
        m.start { loadFile(m, 1) }
        assertTrue(m.debugModified)
    }

    @Test
    fun noPointNoHelper() = with(Game(point = null)) {
        assertEquals(emptyList(), menu.helpers())
        give()
        menu.edit("Money", { "" }) { it.w16(0x634A, 1) }
        assertUntouched()
    }

    @Test
    fun everyPointHasItsHelpers() = with(Game()) {
        val groups = POINTS.map { m.debugPoint = it; menu.helpers().map(Helper::group).distinct() }
        assertEquals(listOf("Land battle", "Sea duel", "Chariot race", "Gladiators", "Talk"), groups.drop(1).map { it.single() })
        assertTrue(groups.first().size > 1)
    }

    /** The panel reads all this from a game that a damaged save may have broken. */
    @Test
    fun theHelpersCanBeReadFromAnyMemory() {
        val random = Random(9)
        val fills = listOf<(ByteArray) -> Unit>({ it.fill(0) }, { it.fill(-1) }) + List(40) { { bytes: ByteArray -> random.nextBytes(bytes); Unit } }
        for (fill in fills) with(Game()) {
            fill(m.ds.bytes)
            // Else a random count of units makes the test slow.
            m.ds.w16(0xC294, 40)
            for (point in POINTS) {
                m.debugPoint = point
                for (h in menu.helpers()) {
                    val index = menu.chosen(h.pick) ?: continue
                    GameState(m.ds).recordTitle(h.pick, index)
                    h.value(m.ds, point, index)
                    h.why(m.ds, point, index)
                    h.note(m.ds)
                }
            }
        }
    }

    @Test
    fun tenClicksOneRedraw() = with(Game()) {
        repeat(10) { give() }
        assertEquals(1120, money)
        assertTrue(m.inputIdle)
        menu.closed()
        assertEquals("M", keys())
        menu.closed()
        assertEquals("", keys())
    }

    /** What the player pressed just before the panel opened may open a menu, and `M` must not get into that. */
    @Test
    fun theRedrawComesBeforeWhatWaits() = with(Game()) {
        m.post(GameAction.Char('E'.code))
        give()
        menu.closed()
        assertEquals("ME", keys())
    }

    @Test
    fun noRedrawOffTheMap() = with(Game(point = DebugPoint.Race)) {
        give()
        assertEquals(220, money)
        menu.closed()
        assertTrue(m.inputIdle)
    }

    private fun Game.assertUntouched() {
        assertFalse(m.debugModified)
        assertEquals(emptyList(), menu.log)
        assertFalse(menu.canUndo)
        menu.closed()
        assertTrue(m.inputIdle)
    }

    private fun helper(why: String? = null, apply: ((DsImage, DebugPoint, Int) -> Unit)?) =
        Helper("test", "Test", "Tests", Pick.None, { ds, _, _ -> "${GameState(ds).treasury}" }, { _, _, _ -> why }, apply)

    private companion object {
        val MONEY = MAP_HELPERS.single { it.id == "money" }
        val POINTS = listOf(
            DebugPoint.Map, DebugPoint.Battle(0), DebugPoint.Sea(0), DebugPoint.Race, DebugPoint.Bout, DebugPoint.Talk(2, 0, 0),
        )
    }
}
