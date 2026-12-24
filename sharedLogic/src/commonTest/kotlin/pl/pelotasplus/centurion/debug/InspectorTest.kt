package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InspectorTest {
    private class Game(point: DebugPoint? = DebugPoint.Map) {
        val m = GameMachine(DsImage(), SyntheticBoot.assets())
        val menu: DebugMenu
        val inspector: Inspector

        init {
            for (i in 0 until DsImage.SIZE) m.ds.w8(i, i * 7)
            m.rng.seed(0x1234, 0xABCD)
            m.debugPoint = point
            menu = DebugMenu(m)
            inspector = Inspector(menu)
        }

        /** [action] leaves the game as it is and gives a reason. */
        fun refused(reason: String, action: Inspector.() -> String?) {
            val before = m.ds.bytes.copyOf()
            assertEquals(reason, inspector.action())
            assertContentEquals(before, m.ds.bytes)
            assertFalse(m.debugModified)
            assertEquals(emptyList(), menu.log)
        }
    }

    @Test
    fun showsWhatIsThere() = with(Game()) {
        m.ds.w16(0x526C, 0x1FE0)
        assertEquals(listOf(0xE0, 0x1F), inspector.row(0x526C).take(2))
        assertEquals(List(Inspector.ROW) { (0x100 + it) * 7 and 0xFF }, inspector.row(0x100))
        assertEquals(listOf(0xFFFE, 0xFFFF).map(m.ds::u8), inspector.row(0xFFFE), "it ends with the memory")
        assertEquals(0x1234 to 0xABCD, inspector.seed)
    }

    @Test
    fun aWriteIsLoggedMarkedAndUndone() = with(Game()) {
        val before = m.ds.bytes.copyOf()
        assertNull(inspector.setByte(0x526C, "1f"))
        assertEquals(0x1F, m.ds.u8(0x526C))
        assertEquals(listOf(0x526C), before.indices.filter { before[it] != m.ds.bytes[it] })
        assertEquals(listOf("Byte 526C: F4 → 1F"), menu.log)
        assertTrue(m.debugModified && menu.canUndo)
        menu.undo()
        assertContentEquals(before, m.ds.bytes)
        assertEquals("Undo Byte 526C: 1F → F4", menu.log.last())

        assertNull(inspector.setSeed("1 fffe"))
        assertEquals(1 to 0xFFFE, m.rng.state())
        assertEquals("Random seed: 1234 ABCD → 0001 FFFE", menu.log.last())
        menu.undo()
        assertContentEquals(before, m.ds.bytes)
    }

    @Test
    fun offTheMapThereIsNoUndo() = with(Game(DebugPoint.Race)) {
        assertNull(inspector.setByte(0, "1"))
        assertEquals(1, m.ds.u8(0))
        assertTrue(m.debugModified)
        assertFalse(menu.canUndo)
    }

    @Test
    fun noPointNoWrite() = with(Game(point = null)) {
        refused(Inspector.NOT_NOW) { setByte(0x526C, "1F") }
        refused(Inspector.NOT_NOW) { write(0x526C, 0x1F) }
        refused(Inspector.NOT_NOW) { setSeed("1 2") }
        inspector.seed = 1 to 2
        assertEquals(0x1234 to 0xABCD, m.rng.state())
        assertFalse(m.debugModified)
    }

    @Test
    fun badHexIsRefused() = with(Game()) {
        for (bad in listOf("", " ", "G", "-1", "+1", "100", "0x1", "1 2", "١", "Ａ")) {
            refused(Inspector.BAD_BYTE) { setByte(0x526C, bad) }
        }
        for (bad in listOf("", "1", "1 2 3", "10000 1", "1 G", "-1 1", "12345678")) refused(Inspector.BAD_SEED) { setSeed(bad) }
        for (bad in listOf("", "10000", "-1", "XYZ", "52 6C", "9".repeat(50))) assertNull(inspector.address(bad), bad)
        assertEquals(0xFFFF, inspector.address(" ffff "))
        assertEquals(0, inspector.address("0"))
        for (value in listOf(-1, 0x100)) refused(Inspector.BAD_BYTE) { write(0, value) }
        for (at in listOf(-1, DsImage.SIZE)) refused(Inspector.BAD_ADDRESS) { write(at, 1) }
        for (seed in listOf(-1 to 0, 0 to 0x10000)) {
            inspector.seed = seed
            assertEquals(0x1234 to 0xABCD, m.rng.state())
        }
    }

    @Test
    fun theSameValueIsNoChange() = with(Game()) {
        refused("It is F4 already.") { setByte(0x526C, "F4") }
        assertNull(inspector.setSeed("1234 ABCD"))
        assertFalse(m.debugModified)
    }

    @Test
    fun theSeedRepeats() = with(Game()) {
        fun next(): List<Int> {
            inspector.seed = 0xBEEF to 0x0042
            return List(10) { m.rng.next(1000) }
        }
        val first = next()
        assertEquals(first, next())
        assertNotEquals(first, List(10) { m.rng.next(1000) })
    }

    @Test
    fun lookingChangesNothing() {
        for (point in POINTS + null) with(Game(point)) {
            val before = m.ds.bytes.copyOf()
            for (place in inspector.places()) inspector.row(place.at)
            inspector.seed
            inspector.address("526C")
            menu.closed()
            assertContentEquals(before, m.ds.bytes)
            assertFalse(m.debugModified)
            assertTrue(m.inputIdle)
            assertEquals(0L, m.ticks)
        }
    }

    @Test
    fun thePlacesFollowTheEvent() = with(Game()) {
        m.ds.w16(0xC292, 0xDC00)
        val always = listOf(
            "Provinces" to GameState.PROVINCES, "Legions" to GameState.LEGIONS, "Fleets" to GameState.FLEETS,
            "Armies" to GameState.ARMIES, "Gladiators" to 0x7E3E,
        )
        val events = listOf(
            null, "Battle" to 0xDC00, "Sea duel" to 0xC36E, "Race" to 0xC2BE, "Bout" to 0xAA52, "Talk" to 0x4080, null,
        )
        for ((point, event) in (POINTS + null) zip events) {
            m.debugPoint = point
            assertEquals(always + listOfNotNull(event), inspector.places().map { it.name to it.at }, "$point")
        }
    }

    /** The panel reads all this from a game that a write may have broken. */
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

    private companion object {
        val POINTS = listOf(
            DebugPoint.Map, DebugPoint.Battle(0), DebugPoint.Sea(0), DebugPoint.Race, DebugPoint.Bout, DebugPoint.Talk(2, 0, 0),
        )
    }
}
