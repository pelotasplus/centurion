package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.strategic.RecordingHooks
import pl.pelotasplus.centurion.strategic.anchor
import pl.pelotasplus.centurion.strategic.italiaPanel
import pl.pelotasplus.centurion.strategic.provincePanel
import pl.pelotasplus.centurion.strategic.redrawMap
import pl.pelotasplus.centurion.strategic.waitInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Panel loops `7366` / `6CB8` driven by keys, without goldens. */
class PanelFlowTest {
    private class Flow(val r: MapRun, val hooks: RecordingHooks, val done: () -> Boolean)

    private fun italia(hooks: RecordingHooks = RecordingHooks()): Flow? {
        var done = false
        val r = mapHandoff { run ->
            waitInput(run.m)
            italiaPanel(run.m, hooks)
            done = true
            waitInput(run.m)
        } ?: return null
        r.m.char('x')
        return Flow(r, hooks) { done }
    }

    private fun province(p: Int, hooks: RecordingHooks = RecordingHooks()): Flow? {
        var done = false
        val r = mapHandoff { run ->
            run.loadSave("0.CSV")
            redrawMap(run.m, 0xFF)
            waitInput(run.m)
            provincePanel(run.m, p, hooks)
            done = true
            waitInput(run.m)
        } ?: return null
        r.m.char('x')
        return Flow(r, hooks) { done }
    }

    /** `73CD`: 4065 returns 0 -> back to `73FF`, `5614` again. */
    @Test
    fun italiaLegionsReturnsToMenu() {
        val f = italia() ?: return
        f.r.m.char('l')
        assertEquals(listOf("legionCommand"), f.hooks.calls)
        assertFalse(f.done())
        f.r.m.char('b')
        assertEquals(listOf("legionCommand", "buildFleet(0)"), f.hooks.calls)
        assertFalse(f.done())
    }

    /** `73F7..7409`: Continue -> `494A(0)` (pointer to `anchor(0)`, song 1), `1D8A`. */
    @Test
    fun italiaContinueExits() {
        val f = italia() ?: return
        val m = f.r.m
        f.r.songs.clear()
        m.char('c')
        assertTrue(f.done())
        assertEquals(anchor(m.ds, 0), m.ds.u16(0xB6) to m.ds.u16(0xB8))
        assertEquals(listOf(1), f.r.songs)
        assertEquals(emptyList(), f.hooks.calls)
    }

    @Test
    fun italiaEscExits() {
        val f = italia() ?: return
        f.r.m.esc()
        assertTrue(f.done())
    }

    /** `73D0`: a non-zero 4065 result in DI ends the loop. */
    @Test
    fun italiaLegionCommandTrueExits() {
        val f = italia(RecordingHooks(legionCommandResult = true)) ?: return
        f.r.m.char('l')
        assertTrue(f.done())
        assertEquals(listOf("legionCommand"), f.hooks.calls)
    }

    /** `6DA4..6DA7`: 4065 into `[bp-6]`, tested at `6EF2`. */
    @Test
    fun provinceLegionCommandTrueExits() {
        val f = province(4, RecordingHooks(legionCommandResult = true)) ?: return
        f.r.m.char('l')
        assertTrue(f.done())
        assertEquals(listOf("legionCommand"), f.hooks.calls)
    }

    /** `6EED..6EFF`: Continue -> `494A(4)`, pointer at `anchor(4)`. */
    @Test
    fun provinceContinueExits() {
        val f = province(4) ?: return
        val m = f.r.m
        m.char('c')
        assertTrue(f.done())
        assertEquals(anchor(m.ds, 4), m.ds.u16(0xB6) to m.ds.u16(0xB8))
        assertEquals(emptyList(), f.hooks.calls)
    }

    /** `54C8` keeps waiting on keys that match no hotkey. */
    @Test
    fun unknownKeysKeepWaiting() {
        for (f in listOf(italia(), province(4))) {
            f ?: return
            repeat(10) { f.r.m.char('z') }
            assertFalse(f.done())
            assertEquals(emptyList(), f.hooks.calls)
        }
    }
}
