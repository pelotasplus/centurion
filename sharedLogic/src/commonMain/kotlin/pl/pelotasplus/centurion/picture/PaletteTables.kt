package pl.pelotasplus.centurion.picture

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.state.DsImage

/** OVL0 nibble -> CMAP index tables: 33 x 16 bytes at DS 0x60C0 (OVL file 0x114C0). */
class PaletteTables(private val tables: List<IntArray>) {
    val count: Int get() = tables.size

    fun map(table: Int, nibble: Int): Int {
        if (table !in tables.indices) throw ArchiveFormatException("palette table $table outside 0..${tables.size - 1}")
        if (nibble !in 0..15) throw ArchiveFormatException("nibble $nibble outside 0..15")
        return tables[table][nibble]
    }

    companion object {
        const val DS_OFFSET = 0x60C0
        const val COUNT = 33

        fun fromDs(ds: DsImage): PaletteTables = PaletteTables(List(COUNT) { t ->
            IntArray(16) { i ->
                ds.u8(DS_OFFSET + t * 16 + i).also {
                    if (it >= Palette.SIZE) throw ArchiveFormatException("palette table $t[$i] = $it, outside CMAP")
                }
            }
        })
    }
}
