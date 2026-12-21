package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.RecordingHooks
import pl.pelotasplus.centurion.strategic.careerText
import pl.pelotasplus.centurion.strategic.victory
import pl.pelotasplus.centurion.text.TextLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** `ov4:DF58` the victory: `DF74` career record and known-world boxes, the parade hook, `ov1:B9A1` end credits. */
class VictoryFlowTest {
    /** Career words `C0F8..C106` (C0F8, C0FA, C0FC, C0FE, C100, C102, C104, C106). */
    private fun DsImage.career(vararg w: Int) = w.forEachIndexed { i, v -> w16(0xC0F8 + 2 * i, v) }

    /** Dwords `C082..C09A` = [v]..[v]+6. */
    private fun DsImage.dwords(v: Long) = repeat(7) {
        val x = v + it
        w16(0xC082 + 4 * it, (x and 0xFFFF).toInt())
        w16(0xC084 + 4 * it, ((x shr 16) and 0xFFFF).toInt())
    }

    /** Listing THE VICTORY's poke (C082..C09A = 1001..1007, C0F8..C106 = 9,6,5,3,2,4,1,2), captures/slice12 22. */
    @Test
    fun careerSlice12() {
        val ds = mapHandoff()?.m?.ds ?: return
        ds.dwords(1001)
        ds.career(9, 6, 5, 3, 2, 4, 1, 2)
        assertEquals(
            "THE MAKING OF A CONQUEROR\n" +
                "In becoming Caesar, you successfully negotiated 2 alliances,\n" +
                "won 6 battles and lost 3 battles,\n" +
                "in which 1002 legionnaires were killed and 1001 enemy soldiers\n" +
                "were slain.  You won 3 fleet battles\n" +
                "and lost 2 fleet battles, in which 1004\n" +
                "of your ships were sunk and 1003 enemy ships were sunk.\n" +
                "\n" +
                "You sponsored 2 games, entered 4 races,\n" +
                "winning 1.\n" +
                "\n" +
                "You collected 1005 talents in tribute, 1006 talents in bets,\n" +
                "and 1007 talents in plunder.",
            careerText(ds),
        )
    }

    @Test
    fun careerBranches() {
        val ds = mapHandoff()?.m?.ds ?: return
        ds.dwords(1001)
        fun text(vararg w: Int): String { ds.career(*w); return careerText(ds) }

        assertTrue(text(9, 6, 5, 3, 2, 4, 1, 1).contains("negotiated 1 alliance,\n"))
        text(9, 6, 5, 3, 2, 4, 1, 0).let {
            assertFalse(it.contains("alliance"), it)
            assertTrue(it.startsWith("THE MAKING OF A CONQUEROR\nIn becoming Caesar, you won 6 battles"), it)
        }
        text(9, 6, 0, 0, 2, 4, 1, 2).let { assertFalse(it.contains("fleet"), it) }
        assertTrue(text(9, 6, 4, 3, 2, 4, 1, 2).contains("lost one fleet battle"))
        assertTrue(text(9, 6, 3, 3, 2, 4, 1, 2).contains("lost no fleet battles"))
        text(9, 6, 5, 3, 0, 4, 1, 2).let { assertFalse(it.contains("games"), it) }
        assertTrue(text(9, 6, 5, 3, 2, 0, 1, 2).contains("entered no races"))
        assertTrue(text(9, 6, 5, 3, 2, 4, 0, 2).contains("winning none"))
        // Signed words (cwd) and a 32-bit signed difference (E03C..E047).
        assertTrue(text(0x8000, 0x8000, 5, 3, 2, 4, 1, 2).contains("won -32768 battles and lost 0 battles"))
        assertTrue(text(0, 1, 5, 3, 2, 4, 1, 2).contains("won 1 battles and lost -1 battles"))
        // Fleet: the "one" / "no" tests are 16-bit (E125..E13B), the printed difference 32-bit (E14D..E158).
        assertTrue(text(9, 6, 0x8000, 0x7FFF, 2, 4, 1, 2).contains("lost one fleet battle"))
        assertTrue(text(9, 6, 0x8000, 1, 2, 4, 1, 2).contains("won 1 fleet battles\nand lost -32769 fleet battles"))
    }

    private fun slot1(m: GameMachine) = (m.ds.u16(0x4C).toLong() shl 16) or m.ds.u16(0x4A).toLong()

    /** [before]: the map screen as `DF58` found it. */
    private class Victory(val m: GameMachine, val hooks: RecordingHooks, val before: ByteArray, val done: () -> Boolean)

    private fun start(): Victory? {
        val hooks = RecordingHooks()
        var done = false
        var before = ByteArray(0)
        val run = mapHandoff {
            before = it.m.display.screen.pixels.copyOf()
            victory(it.m, hooks)
            done = true
        } ?: return null
        return Victory(run.m, hooks, before) { done }
    }

    /** The career box rect: `8C9F(text, 0x9F, 0x63, 1 extra line, width 0)` grown by 7. */
    private fun box(m: GameMachine, text: String): IntArray {
        val r = TextLayout.rect(m.gfx.font(), text, 0x9F, 0x63, 1, 0)
        return intArrayOf(r[0] - 7, r[1] - 7, r[2] + 7, r[3] + 7)
    }

    private fun GameMachine.inside(b: IntArray) = rect(b[0], b[1], b[2], b[3])

    /** Waits on the box: nothing moves, the box rect differs from [before], the rest of the screen does not. */
    private fun Victory.assertBoxWaits(text: String) {
        val b = box(m, text)
        repeat(30) { m.tick() }
        assertFalse(done())
        assertEquals(emptyList(), hooks.calls)
        assertFalse(m.cursor.visible)
        assertEquals(text, m.ds.cstr(0xAC60))
        val now = m.display.screen.pixels
        var changed = 0
        for (y in 0 until 200) for (x in 0 until 320) {
            val inBox = x in b[0]..b[2] && y in b[1]..b[3]
            if (now[y * 320 + x] != before[y * 320 + x]) {
                assertTrue(inBox, "pixel outside the box changed at $x,$y")
                changed++
            }
        }
        assertTrue(changed > 0)
        // Border rows/columns are drawn (bevel), so the rect is exactly the grown one.
        assertNotEquals(m.inside(intArrayOf(b[0], b[1], b[2], b[1])), before.row(b[0], b[2], b[1]))
        assertNotEquals(m.inside(intArrayOf(b[0], b[3], b[2], b[3])), before.row(b[0], b[2], b[3]))
    }

    private fun ByteArray.row(x1: Int, x2: Int, y: Int) = (x1..x2).map { this[y * 320 + it].toInt() and 0xFF }

    /** Two boxes, each one click, then "parade" and the first page; returns its slot-1 mark. */
    private fun Victory.throughBoxes(): Long {
        val career = careerText(m.ds)
        assertBoxWaits(career)
        m.click(160, 100)
        val known = m.ds.cstr(m.ds.u16(0x8CCE))
        assertTrue(known.startsWith("The known world lies at your feet."), known)
        assertBoxWaits(known)
        val old = slot1(m)
        m.click(160, 100)
        assertEquals(listOf("parade"), hooks.calls)
        assertNotEquals(old, slot1(m), "first page marked slot 1")
        return slot1(m)
    }

    /** Ticks until done, the distinct slot-1 marks; [onTick] may post keys. */
    private fun Victory.pages(first: Long, onTick: (List<Long>) -> Unit = {}): List<Long> {
        val marks = mutableListOf(first)
        var n = 0
        while (!done()) {
            onTick(marks)
            m.tick()
            if (slot1(m) != marks.last()) marks += slot1(m)
            assertTrue(n++ < 10_000)
        }
        return marks
    }

    @Test
    fun sequence() {
        val v = start() ?: return
        val first = v.throughBoxes()
        val marks = v.pages(first)
        assertEquals(19, marks.size)
        assertEquals(List(18) { 0xD8L }, marks.zipWithNext { a, b -> b - a })
        assertEquals(18L * 0xD8 + 0x168, v.m.timer.now - first)
        assertEquals(listOf("parade"), v.hooks.calls)
    }

    @Test
    fun keyStopsPagesThenIdes() {
        val v = start() ?: return
        val first = v.throughBoxes()
        var keyAt = -1L
        val marks = v.pages(first) {
            if (it.size == 3 && keyAt < 0 && v.m.timer.now - it.last() == 10L) {
                v.m.post(GameAction.Char('x'.code))
                keyAt = v.m.timer.now + 1
            }
        }
        assertEquals(4, marks.size)
        assertEquals(keyAt, marks[3], "the ides page starts on the key's tick")
        assertEquals(0x168L, v.m.timer.now - marks[3])
    }

    @Test
    fun keyEndsIdes() {
        val v = start() ?: return
        val first = v.throughBoxes()
        var keyAt = -1L
        val marks = v.pages(first) {
            if (it.size == 19 && keyAt < 0 && v.m.timer.now - it.last() == 20L) {
                v.m.post(GameAction.Char('x'.code))
                keyAt = v.m.timer.now + 1
            }
        }
        assertEquals(19, marks.size)
        assertEquals(keyAt, v.m.timer.now)
    }
}
