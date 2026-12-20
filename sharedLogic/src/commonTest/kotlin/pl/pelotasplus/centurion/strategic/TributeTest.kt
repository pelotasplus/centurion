package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import kotlin.test.Test
import kotlin.test.assertEquals

class TributeTest {
    /** `7D88..7DA2`: `5FC0` = r; si = `5285..55E5` step 0x20, status `[si]` != 0 -> `[si - 3]` (+0x16) = r. */
    @Test
    fun applyPolicy() {
        val s = GameState(DsImage(ByteArray(0x10000)))
        for (p in 0 until GameState.PROVINCE_COUNT) s.setTributeRate(p, 3)
        listOf(1, 0, 4).forEachIndexed { p, st -> s.ds.w8(GameState.PROVINCES + 32 * p + 0x19, st) }
        s.ds.w8(GameState.PROVINCES + 32 * 26 + 0x19, 2)
        s.applyPolicy(2)
        assertEquals(listOf(2, 3, 2), (0..2).map { s.tributeRate(it) })
        assertEquals(List(23) { 3 }, (3..25).map { s.tributeRate(it) })
        assertEquals(2, s.tributeRate(26))
        assertEquals(2, s.ds.u8(GameState.TRIBUTE_POLICY))
    }
}
