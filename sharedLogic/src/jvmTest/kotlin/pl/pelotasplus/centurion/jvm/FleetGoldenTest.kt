package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.redrawMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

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

    /**
     * slice16 21-ship-count: `shipTypes`, then 't' -> `54C8` picks 0 (lit), `55FF`, `26D0(0, 0, 64)`: `2852` draws
     * `11CA` (count byte 2 for `5614`, then 4), the arrows, "Triremes", "Cost:" 5, "Available talents:"; the first
     * `271B` pass shows 0 and 723; waiting in `2900(11CA)` (`12D2` FFFF: no button), pointer shown at (145,117).
     */
    @Test
    fun shipCount() {
        val m = mapLoop { run ->
            run.loadSave("2.CSV")
            redrawMap(run.m, 0xFF)
        }?.m ?: return
        m.click(145, 117)
        m.char('b')
        m.char('t')
        assertEquals(listOf(4, 0xFFFF, 0), listOf(m.ds.u8(0x11D8), m.ds.u16(0x12D2), m.ds.u16(0x11EC)))
        m.checkGolden("ship-count")
        capture("slice16/panels/ship-count.bin")?.let { cap ->
            assertEquals(listOf(4, 0xFFFF, 0), listOf(cap.u8(0x11D8), cap.u16(0x12D2), cap.u16(0x11EC)))
            assertEquals(cap.u16(0x068A), m.ds.u16(0x068A))
            assertEquals(cap.u16(0x634A), GameState(m.ds).treasury)
        }
    }

    /**
     * slice17 22-nomouse-ship-count: no driver, treasury 1000; Italia by keys, rank poked 2 after the panel drew it
     * (`nomouse-ship-count-rank0.bin` has 0 restored), 'b' -> `2458(0)` opens slot 0, Enter -> `5901` picks 0,
     * `26D0(0, 0, 0)`: `2852` with count byte 0 (no OK/Cancel) and "Enter to Buy      ESC to Cancel"; waiting in `2983`.
     */
    @Test
    fun nomouseShipCount() {
        val m = mapLoop(noMouse = true) { run -> GameState(run.m.ds).treasury = 1000 }?.m ?: return
        val rng = m.rng.state()
        m.noMouseItalia()
        m.rank(2)
        m.char('b')
        m.key(GameAction.Confirm)
        assertEquals(rng, m.rng.state())
        assertFalse(m.cursor.visible)
        assertEquals(listOf(4, 2), listOf(m.ds.u8(0x11D8), m.ds.u16(0x068A)))
        m.checkGolden("nomouse-ship-count")
        capture("slice17/panels/nomouse-ship-count-rank0.bin")?.let { cap ->
            assertEquals(listOf(4, 2, 0, 1000), listOf(cap.u8(0x11D8), cap.u16(0x068A), cap.u16(0xBA), cap.u16(0x634A)))
            assertEquals(cap.u16(0xB6) to cap.u16(0xB8), m.ds.u16(0xB6) to m.ds.u16(0xB8))
        }
        // `2983`: one Up make (A5 0, so `A2 ^= A3` drops the bit after one step) = one '+'; Space = OK.
        m.hold(8) { ds.u8(0xA2) == 0 }
        m.key(GameAction.Char(' '.code))
        val s = GameState(m.ds)
        assertEquals(listOf(1, 995, 1), listOf(s.ships(0, 0), s.treasury, m.ds.u16(0x12D4)))
    }
}
