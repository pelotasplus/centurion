package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.state.DsImage

object NewGameInit {
    /** `ov1:B397(i)` for i = 3..5 (OVL0 file 0x2B7..0x382): fleet i -> army i + 8 (Q-BOOT-10 faithful). */
    fun foreignFleets(ds: DsImage) {
        for (i in 3..5) {
            val f = 0x110E + 12 * i
            val army = i + 8
            val a = 0xC112 + 14 * army
            val owner = ds.u8(f + 7)
            ds.w8(f + 9, army)
            ds.w16(a + 2, owner)
            ds.w8(a + 1, ds.u8(f + 6))
            ds.w8(a + 0x0A, 0)
            ds.w16(a + 4, 0)
            ds.w8(a + 0x0B, ds.u8(0x527B + 32 * owner))
            ds.w8(a + 0x0C, ds.u8(0x527A + 32 * owner))
            ds.w16(a + 8, 0xFFFF)
            for (k in 0..2) {
                val ships = ds.u16(f + 2 * k)
                if (ships == 0) continue
                val v = minOf((ds.u8(0x8EDE + k) * ships) and 0xFFFF, 0x1F40)
                ds.w16(a + 6, v)
                ds.w8(f + 0x0A, v / ships)
            }
        }
    }
}
