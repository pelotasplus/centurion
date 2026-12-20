package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.strategic.redrawMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Plan 3c legion command screens against `golden/` (provenance in golden/README.md) and the slice15 DS dumps. */
class LegionGoldenTest {
    /** Map-new, Italia (145,117), 'l' -> `4065`: `4710` draws `1C0A` and `3CB0(0, 1D58)`; waiting in `54C8(1C0A, 0)`. */
    private fun openCommand(): MapRun? {
        val r = mapLoop() ?: return null
        r.m.click(145, 117)
        r.m.char('l')
        return r
    }

    /** slice15 13-legion-command: full screen; `1B52`/`1B84` 42, `1B8C` 1, push depth `068A` 3 as legion-command.bin. */
    @Test
    fun legionCommand() {
        val m = (openCommand() ?: return).m
        m.checkGolden("legion-command")
        assertEquals(listOf(42, 42, 1, 3), listOf(m.ds.u16(0x1B52), m.ds.u16(0x1B84), m.ds.u8(0x1B8C), m.ds.u8(0x068A)))
        capture("slice15/panels/legion-command.bin")?.let { cap ->
            assertEquals(
                listOf(cap.u16(0x1B52), cap.u16(0x1B84), cap.u8(0x1B8C), cap.u8(0x068A)),
                listOf(m.ds.u16(0x1B52), m.ds.u16(0x1B84), m.ds.u8(0x1B8C), m.ds.u8(0x068A)),
            )
        }
    }

    /**
     * slice15 14-legion-rank-cap: then 'r' -> `40DB`: `595E[0]` 1 ≤ `A6AE` 1 -> `59D4(1CBA)`; Raise Legion stays lit
     * (`54C8`), pointer hidden (`068A` 3, `0686` 0 as legion-rank-cap.bin).
     */
    @Test
    fun legionRankCap() {
        val m = (openCommand() ?: return).m
        m.char('r')
        assertFalse(m.cursor.visible)
        m.checkGolden("legion-rank-cap")
        capture("slice15/panels/legion-rank-cap.bin")?.let { cap ->
            assertEquals(listOf(cap.u16(0x0686), cap.u8(0x068A)), listOf(m.ds.u16(0x0686), m.ds.u8(0x068A)))
        }
    }

    /**
     * slice15 18-move-legion: 0.CSV, army 0 to Asia (`C113` = 9), the map redrawn, seed `F729/75A9`; Pontus (234,90),
     * 'l', 'm' -> `4065` Move: `3F23`, `494A(8)`, `3EA3(0)`, `1CCE`, `382A(0)` waits with the marks at 7, 9 and 20
     * (36 is sea, no free fleet). RNG `1E54/32A4`, `1B52` 31, `1B90` 0, `C080` 8, pointer (234,90) as move-legion.bin.
     */
    @Test
    fun moveLegion() {
        val r = mapLoop { run ->
            run.loadSave("0.CSV")
            run.m.ds.w8(0xC113, 9)
            redrawMap(run.m, 0xFF)
            run.m.rng.seed(0xF729, 0x75A9)
        } ?: return
        val m = r.m
        m.click(234, 90)
        m.char('l')
        m.char('m')
        m.checkGolden("move-legion")
        assertEquals(0x1E54 to 0x32A4, m.rng.state())
        val probe = listOf(0x1B52, 0x1B90, 0xB6, 0xB8)
        assertEquals(listOf(31, 0, 234, 90), probe.map { m.ds.u16(it) })
        assertEquals(8, m.ds.u8(0xC080))
        capture("slice15/panels/move-legion.bin")?.let { cap ->
            assertEquals(probe.map { cap.u16(it) } + cap.u8(0xC080), probe.map { m.ds.u16(it) } + m.ds.u8(0xC080))
            assertEquals(cap.u16(0xC8) to cap.u16(0xCA), m.rng.state())
        }
    }
}
