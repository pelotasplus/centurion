package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr

/** Copy-protection question `ov1:B466` (OVL0 file 0x386..0x5B3). */
object CopyProtection {
    private const val HEAD = 0x63CA
    private const val MID = 0x63D7
    private const val TAIL = 0x63EC
    private const val DIRECTIONS = 0x642E
    private const val KINDS = 0x643C
    private const val PROVINCES = 0x5222
    private const val NAMES = 0x6420
    private const val KEY = 0x6444
    private const val LENGTHS = 0x644A
    private const val VIDEO_MODE = 0x9B26

    /** File 0x3D2: `random(0x42)`. */
    fun pick(rng: Rng): Int = rng.next(0x42)

    /** File 0x410..0x476. */
    fun prompt(ds: DsImage, r: PlaceRecord): String =
        ds.cstr(HEAD) + ds.ptrStr(DIRECTIONS, r.flags shr 4) + ds.ptrStr(KINDS, r.flags and 15) +
            ds.cstr(MID) + ds.ptrStr(PROVINCES, r.province) + ds.cstr(TAIL)

    /** File 0x51E..0x59B (Q-BOOT-03): decode key, XOR the seven archive names (no wrap), wipe key, set prefix. */
    fun ritual(ds: DsImage) {
        var i = 0
        while (ds.cstr(KEY).length > i) { ds.w8(KEY + i, ds.u8(KEY + i) xor 0x47); i++ }
        for (n in 0 until 7) {
            val p = ds.u16(NAMES + 2 * n)
            for (j in 0 until ds.u8(LENGTHS + n)) ds.w8(p + j, ds.u8(p + j) xor ds.u8(KEY + j))
        }
        repeat(ds.cstr(KEY).length) { ds.w8(KEY + it, 0xEA) }
        val prefix = if (ds.u16(VIDEO_MODE) == 2) 'm' else 'e'
        for (n in 0 until 6) ds.w8(ds.u16(NAMES + 2 * n), prefix.code)
    }
}
