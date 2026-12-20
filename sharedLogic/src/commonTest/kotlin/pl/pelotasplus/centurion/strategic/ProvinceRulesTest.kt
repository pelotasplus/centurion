package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import kotlin.test.Test
import kotlin.test.assertEquals

class ProvinceRulesTest {
    private fun state() = GameState(DsImage(ByteArray(0x10000)))

    /** `6C26`: clamp((loyalty - unrest + awe) idiv 25, 0, 3) on signed bytes. */
    @Test
    fun mood() {
        val s = state()
        fun mood(loyalty: Int, unrest: Int, awe: Int): Int {
            val b = GameState.PROVINCES + 32 * 5
            s.ds.w8(b + 0x14, loyalty)
            s.setUnrest(5, unrest)
            s.ds.w8(b + 0x11, awe)
            return s.mood(5)
        }
        assertEquals(2, mood(50, 0, 0))
        assertEquals(0, mood(0, 30, 0))
        assertEquals(3, mood(100, 0, 0))
        assertEquals(0, mood(24, 0, 0))
        assertEquals(0, mood(0, -24, 0))
        assertEquals(1, mood(0, -20, 10))
    }

    /** `2A07`: first neighbour `DS:50EC[8p]` if it is a sea (0x1B..0xFE), else 0xFF. */
    @Test
    fun coast() {
        val s = state()
        listOf(32, 0, 0xFF, 27, 26).forEachIndexed { p, n -> s.ds.w8(0x50EC + 8 * p, n) }
        assertEquals(listOf(32, 0xFF, 0xFF, 27, 0xFF), (0..4).map { s.coast(it) })
    }

    /** `3F44`: counts active legions (`A6AE`), those at loc (return, slots `A6A2`), at loc with status 0 (`A6AF`). */
    @Test
    fun countLegions() {
        val s = state()
        val ds = s.ds
        fun legion(k: Int, type: Int, loc: Int, status: Int) {
            val b = GameState.LEGIONS + 20 * k
            ds.w8(b + 0x0D, type)
            ds.w8(b + 0x0C, loc)
            ds.w8(b + 0x0E, status)
        }
        legion(0, 0, 4, 0)
        legion(1, 1, 4, 1)
        legion(2, 0xFF, 4, 0)
        for (k in 3..11) legion(k, 0xFF, 0, 0)
        assertEquals(2, s.countLegions(4))
        assertEquals(2, ds.u8(0xA6AE))
        assertEquals(1, ds.u8(0xA6AF))
        assertEquals(listOf(0, 1), (0..1).map { ds.u8(0xA6A2 + it) })
    }

    /** Active legions elsewhere count in `A6AE` only. */
    @Test
    fun countLegionsElsewhere() {
        val s = state()
        // Blank DS: all 12 legions type 0 at loc 0.
        assertEquals(0, s.countLegions(4))
        assertEquals(12, s.ds.u8(0xA6AE))
        assertEquals(0, s.ds.u8(0xA6AF))
    }
}
