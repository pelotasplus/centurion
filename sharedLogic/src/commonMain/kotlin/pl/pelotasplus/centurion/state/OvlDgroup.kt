package pl.pelotasplus.centurion.state

import pl.pelotasplus.centurion.archive.ArchiveFormatException

/** Builds the initial DS from OVL0.OVL's DGROUP image plus its two PLINK segment relocations. */
object OvlDgroup {
    const val FILE_OFFSET = 0xB400
    const val FILE_END = 0x17810
    const val LENGTH = 0xC410
    const val LOAD_SEGMENT = 0x017F
    const val DGROUP_FILE_SEGMENT = 0x0E63
    private const val RELOC_TABLE = 0xB3F0
    private const val RELOC_COUNT = 2

    fun load(ovl: ByteArray): DsImage {
        if (ovl.size < FILE_END) {
            throw ArchiveFormatException("OVL too short for DGROUP: ${ovl.size} < $FILE_END")
        }
        val ds = DsImage()
        ovl.copyInto(ds.bytes, 0, FILE_OFFSET, FILE_END)
        repeat(RELOC_COUNT) { i ->
            val p = RELOC_TABLE + 4 * i
            val off = u16(ovl, p)
            val seg = u16(ovl, p + 2)
            val target = ((seg shl 4) + off - (DGROUP_FILE_SEGMENT shl 4)) and 0xFFFF
            ds.w16(target, ds.u16(target) + LOAD_SEGMENT)
        }
        return ds
    }

    private fun u16(b: ByteArray, p: Int) = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8)
}
