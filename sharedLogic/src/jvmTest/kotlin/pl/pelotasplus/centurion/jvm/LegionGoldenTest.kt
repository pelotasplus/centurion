package pl.pelotasplus.centurion.jvm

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
}
