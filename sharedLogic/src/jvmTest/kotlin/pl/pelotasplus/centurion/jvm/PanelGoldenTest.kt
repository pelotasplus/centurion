package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.showLegionList
import pl.pelotasplus.centurion.strategic.waitInput
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Plan 3b panels against `golden/` (provenance in golden/README.md) and the slice15 DS dumps. */
class PanelGoldenTest {
    /** `4295..429C`: no legion with a type (`[1925 + 20k] == 0xFF`) -> pop and return, no box. */
    @Test
    fun legionListEmpty() {
        var before: ByteArray? = null
        var after: ByteArray? = null
        var ticks = -1L
        val r = mapHandoff { run ->
            val m = run.m
            for (k in 0 until 12) m.ds.w8(GameState.LEGIONS + 20 * k + 0x0D, 0xFF)
            m.ds.w8(0xA6AE, 5)
            before = m.display.screen.pixels.copyOf()
            val t0 = m.ticks
            showLegionList(m)
            ticks = m.ticks - t0
            after = m.display.screen.pixels.copyOf()
        } ?: return
        assertEquals(0L, ticks)
        assertContentEquals(assertNotNull(before), after)
        assertEquals(0, r.m.ds.u8(0xA6AE))
    }

    /**
     * slice15 05-legions-L: map-new, pointer at (155,92), 'L'. Box (2,76)-(317,123). The next `359B` read draws the
     * pointer where the click left it.
     */
    @Test
    fun legionsL() {
        val r = mapHandoff { run ->
            waitInput(run.m)
            showLegionList(run.m)
            waitInput(run.m)
        } ?: return
        val m = r.m
        m.moveTo(155, 92)
        m.char('l')
        assertFalse(m.cursor.visible)
        m.checkGolden("legions-L")
        assertEquals(listOf(1, 1, 0), listOf(m.ds.u8(0xA6AE), m.ds.u8(0xA6AF), m.ds.u8(0xA6A2)))
        capture("slice15/panels/legions-L.bin")?.let { cap ->
            assertEquals(
                listOf(cap.u8(0xA6AE), cap.u8(0xA6AF), cap.u8(0xA6A2)),
                listOf(m.ds.u8(0xA6AE), m.ds.u8(0xA6AF), m.ds.u8(0xA6A2)),
            )
        }
        m.click(125, 114)
        assertTrue(m.cursor.visible)
        m.checkGolden("map-new")
    }

    /** Kit check: [assertBox] accepts the `59D4` box on screen and rejects another text's. */
    @Test
    fun assertBoxMatchesMessageBox() {
        var text = ""
        val r = mapHandoff { run ->
            waitInput(run.m)
            text = run.m.ds.cstr(0x672)
            messageBox(run.m, text)
        } ?: return
        r.m.char('x')
        assertEquals("Really Quit?", text)
        r.m.assertBox(text)
        assertFails { r.m.assertBox("Really Quit") }
    }
}
