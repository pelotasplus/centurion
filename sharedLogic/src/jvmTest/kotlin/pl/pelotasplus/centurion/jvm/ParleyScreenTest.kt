package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.GROUND_COLOUR
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.NegoWait
import pl.pelotasplus.centurion.strategic.Parley
import pl.pelotasplus.centurion.strategic.TEXT_Y
import pl.pelotasplus.centurion.strategic.banner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `6570` and `7B56` from the slice 11 / 20 dumps: the dump's state, the panel (`banner`) drawn after it as the map did,
 * the pointer hidden (`602E`'s `1D55(0)`), then the screen to the scouts' click.
 */
class ParleyScreenTest {
    private class Run(val r: MapRun, val parley: Parley, var done: Boolean = false) {
        val m get() = r.m
    }

    private fun parley(path: String, panel: Int, p: Int): Run? {
        val before = capture(path) ?: return null
        var run: Run? = null
        val r = mapHandoff { mr ->
            val m = mr.m
            m.ds.copyState(before)
            banner(m, panel)
            m.cursor.push(false)
            val parley = Parley(m, p, 0, GameHooks())
            run = Run(mr, parley)
            with(parley) { screen() }
            run!!.done = true
        } ?: return null
        assertEquals(r, run!!.r)
        return run
    }

    private fun armenia() = parley("slice11/nego/armenia1-before.bin", 8, 20)

    private fun Run.click() {
        assertEquals(NegoWait.Click, parley.waiting)
        m.click(160, 170)
        repeat(5) { m.tick() }
        assertTrue(done)
        assertNull(parley.waiting)
    }

    @Test
    fun armeniaScreenRng() {
        val before = capture("slice11/nego/armenia1-before.bin") ?: return
        assertEquals(0x1B0F to 0xE6F9, before.u16(0xC8) to before.u16(0xCA))
        val run = armenia() ?: return
        // Pontus rand(100) 49 (no sky), Armenia rand(100) 50 >= 50 -> rand(4) 0.
        assertEquals('0'.code, run.m.ds.u8(0x58DD))
        assertEquals(0x1E54 to 0x32A4, run.m.rng.state())
    }

    @Test
    fun armeniaScouts() {
        val run = armenia() ?: return
        val ds = run.m.ds
        assertEquals(
            "The wealth of Armenia is unremarkable, the army is strong and the soldiers are known for their tenacity.",
            ds.cstr(MESSAGE),
        )
        assertEquals('T'.code, ds.u8(0x4EF4))
        assertEquals('T'.code, ds.u8(0x4EE8))
        run.click()
        assertEquals("Bertonus, the leader of Armenia, offers a greeting:", ds.cstr(MESSAGE))
        // 0x56 + 10·(5 + 1 + 3 + 2 + 2) passes 186: the panel scrolled and TEXT_Y stays at 186.
        assertEquals(186, ds.u16(TEXT_Y))
        assertTrue(run.parley.trace.isEmpty())
    }

    @Test
    fun portraitAfterClick() {
        val run = armenia() ?: return
        val m = run.m
        val ground = m.ds.u16(GROUND_COLOUR) and 0xFF
        for (y in 79..144) for (x in 8..103) assertEquals(ground, m.display.screen.get(x, y), "($x,$y)")
        run.click()
        for (y in 79..144) for (x in 8..103) {
            assertEquals(m.display.back.get(x, y), m.display.screen.get(x, y), "($x,$y)")
        }
    }

    @Test
    fun pointerConfined() {
        val run = armenia() ?: return
        run.click()
        val ds = run.m.ds
        assertEquals(88 to 171, ds.u16(0xB6) to ds.u16(0xB8))
        assertEquals(listOf(8, 151, 103, 197), listOf(0xBC, 0xBE, 0xC0, 0xC2).map { ds.u16(it) })
    }

    /** Q-NEGO-01: slice20/19, the queen's scouts; `6570` loads LOVE1 and LOVE2 at p 2 only. */
    @Test
    fun Q_NEGO_01_aegyptusOrdinary() {
        val run = parley("slice20/nego/queen1-before.bin", 6, 2) ?: return
        assertEquals(
            "The wealth of Aegyptus is ordinary, the army is strong and the soldiers are known for their tenacity.",
            run.m.ds.cstr(MESSAGE),
        )
        assertEquals(16, run.parley.love1.size)
        assertEquals(4, run.parley.love2.size)
    }

    /**
     * Q-NEGO-01: 8-bit `div` of `+18` by 40 (`7BD9`), 16-bit `3·[+06] + [+04]` unsigned `div` by 2500 (`7C0E`), 8-bit
     * `div` of `+0E` by 25 (`7C36`); index 4 runs into the next table.
     */
    @Test
    fun Q_NEGO_01_wordIndexes() {
        // (plunder, cavalry, infantry, courage) -> (wealth, army, courage) words.
        val vectors = listOf(
            listOf(159, 0, 5000, 55),
            listOf(160, 0, 5000, 55),
            listOf(40, 0, 9999, 55),
            listOf(40, 0, 10000, 55),
            listOf(40, 21846, 0, 55),
            listOf(40, 0, 5000, 99),
            listOf(40, 0, 5000, 100),
        )
        val texts = mutableListOf<String>()
        var done = false
        var parley: Parley? = null
        val r = mapHandoff { mr ->
            val m = mr.m
            val gs = GameState(m.ds)
            parley = Parley(m, 20, 0, GameHooks())
            for ((plunder, cav, inf, courage) in vectors) {
                gs.setPlunder(20, plunder)
                gs.setNativeCavalry(20, cav)
                gs.setNativeInfantry(20, inf)
                m.ds.w8(GameState.PROVINCES + 32 * 20 + 0x0E, courage)
                with(parley!!) { scouts() }
            }
            done = true
        } ?: return
        val m: GameMachine = r.m
        repeat(vectors.size) {
            assertEquals(NegoWait.Click, parley!!.waiting)
            texts += m.ds.cstr(MESSAGE)
            m.click(160, 170)
            repeat(5) { m.tick() }
        }
        assertTrue(done)
        val ds = m.ds
        fun s(wealth: String, army: String, courage: String) =
            "The wealth of Armenia is $wealth, the army is $army and the soldiers are known for their $courage"
        assertEquals(
            listOf(
                s("legendary", "strong", "tenacity."),
                s("insignificant", "strong", "tenacity."),
                s("unremarkable", "huge", "tenacity."),
                s("unremarkable", "tendency to panic.", "tenacity."),
                s("unremarkable", "insignificant", "tenacity."),
                s("unremarkable", "strong", "fierce courage."),
                s("unremarkable", "strong", ds.cstr(ds.u16(0x5F6A))),
            ),
            texts,
        )
    }
}
