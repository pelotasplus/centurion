package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.machine.PcTimer
import pl.pelotasplus.centurion.machine.VgaDac
import pl.pelotasplus.centurion.state.DsImage

/** Attract water shimmer over DAC `DS:6AD8[0..4]` with RGBs `DS:6ABA` (VGA only). */
object PaletteCycle {
    private const val RGB = 0x6ABA
    private const val INDICES = 0x6AD8
    private const val LAST = 0x6AE2
    private const val PHASE = 0x6AE6

    /** `ov1:B8FE`: steps when `now > last + 4` (32-bit); indexes `mod 4` over 5 entries (Q-BOOT-01 faithful). Retrace wait 84BB is a no-op. */
    fun step(ds: DsImage, timer: PcTimer, dac: VgaDac) {
        val last = (ds.u16(LAST + 2).toLong() shl 16) or ds.u16(LAST).toLong()
        val now = timer.now
        if (now <= ((last + 4) and 0xFFFFFFFFL)) return
        val p = ((ds.u8(PHASE) + 1) and 0xFF).let { if (it > 4) 0 else it }
        ds.w8(PHASE, p)
        for (i in 0..4) set(ds, dac, ds.u16(INDICES + 2 * ((p + i) % 4)), i)
        ds.w16(LAST, ds.u16(0x42))
        ds.w16(LAST + 2, ds.u16(0x44))
    }

    /** `ov1:B8CF`: VGA only (`DS:9B26 == 2`). */
    fun restore(ds: DsImage, dac: VgaDac) {
        if (ds.u16(0x9B26) != 2) return
        for (i in 0..4) set(ds, dac, ds.u16(INDICES + 2 * i), i)
    }

    private fun set(ds: DsImage, dac: VgaDac, index: Int, i: Int) =
        dac.set(index, ds.u16(RGB + 6 * i), ds.u16(RGB + 6 * i + 2), ds.u16(RGB + 6 * i + 4))
}
