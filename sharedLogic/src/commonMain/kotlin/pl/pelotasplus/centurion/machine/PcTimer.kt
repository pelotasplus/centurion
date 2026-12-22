package pl.pelotasplus.centurion.machine

import pl.pelotasplus.centurion.state.DsImage

/** PIT tick counter `DS:0042` and the 16 mark slots at `DS:0046+4k`; all state lives in DS. */
open class PcTimer(protected val ds: DsImage) {
    val now: Long get() = (ds.u16(NOW_HI).toLong() shl 16) or ds.u16(NOW_LO).toLong()

    /** int 8 handler `017f:0001`; the sound driver tick is not modelled here. */
    fun tick() {
        val lo = (ds.u16(NOW_LO) + 1) and 0xFFFF
        ds.w16(NOW_LO, lo)
        if (lo == 0) ds.w16(NOW_HI, ds.u16(NOW_HI) + 1)
        val div = (ds.u8(BIOS_DIV) - 1) and 0xFF
        ds.w8(BIOS_DIV, if (div == 0) 4 else div)
    }

    /** `017f:00D7`. */
    open fun mark(slot: Int) {
        val off = SLOTS + 4 * (slot and 0x0F)
        ds.w16(off, ds.u16(NOW_LO))
        ds.w16(off + 2, ds.u16(NOW_HI))
    }

    /** `017f:00F8`. */
    fun mark0() = mark(0)

    /** `017f:00FF`. */
    fun markAll() = repeat(16) { mark(it) }

    /** `017f:0183`: `0xFFFF` when the high words differ (Q-BOOT-07). */
    open fun elapsed(slot: Int): Int {
        val off = SLOTS + 4 * (slot and 0x0F)
        if (ds.u16(NOW_HI) != ds.u16(off + 2)) return 0xFFFF
        return (ds.u16(NOW_LO) - ds.u16(off)) and 0xFFFF
    }

    /** `017f:01AE`. */
    fun elapsed0() = elapsed(0)

    private companion object {
        const val NOW_LO = 0x42
        const val NOW_HI = 0x44
        const val SLOTS = 0x46
        const val BIOS_DIV = 0x8A
    }
}
