package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.redrawMap
import kotlin.test.Test
import kotlin.test.assertEquals

/** Plan 3c shipyard screens against `golden/` (provenance in golden/README.md) and the slice16 DS dumps. */
class FleetGoldenTest {
    /**
     * slice16 20-ship-types: 2.CSV (rank 7, Fleet I 64/53/37 at 32), Italia (145,117), 'b' -> `2458(0)` reinforces
     * Fleet I; `2A32(0)` rewrites `116A/1176/1182` after their first space (`9FDC` + `DS:1162`), draws `11DC` mode 1,
     * ships #9..#11 and "Fleet I"; waiting in `54C8(11DC, 0)`. Full screen.
     */
    @Test
    fun shipTypes() {
        val m = mapLoop { run ->
            run.loadSave("2.CSV")
            redrawMap(run.m, 0xFF)
        }?.m ?: return
        val s = GameState(m.ds)
        assertEquals(listOf(64, 53, 37, 32), listOf(s.ships(0, 0), s.ships(0, 1), s.ships(0, 2), s.fleetLoc(0)))
        m.click(145, 117)
        m.char('b')
        val labels = listOf(0x116A, 0x1176, 0x1182).map { m.ds.cstr(m.ds.u16(it)) }
        assertEquals(listOf("Triremes:\n 64 ships", "Quinqueremes:\n 53 ships", "Galleons:\n 37 ships"), labels)
        m.checkGolden("ship-types")
        capture("slice16/panels/ship-types.bin")?.let { cap ->
            assertEquals("Triremes:\n 64 ships", cap.cstr(cap.u16(0x116A)))
            assertEquals(listOf(2, 0), listOf(cap.u8(0x11D8), cap.u16(0x12D2)))
            assertEquals(listOf(cap.u8(0x11D8), cap.u16(0x12D2)), listOf(m.ds.u8(0x11D8), m.ds.u16(0x12D2)))
            assertEquals(List(3) { cap.u16(0x12D4 + 2 * it) }, List(3) { m.ds.u16(0x12D4 + 2 * it) })
            assertEquals(cap.u16(0x11EC), m.ds.u16(0x11EC))
        }
    }
}
