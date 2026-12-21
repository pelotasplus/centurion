package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.archive.ArchiveFormatException

/**
 * Unpacked `BATL/TACTICS.LZW` (`ov2:BEDF`, `ov2:C525`): 37 × 17 = 629 order bytes.
 * Out-of-bounds reads (e.g. unplaced `slot = 0x80` or slot 17 on `0x264`, `Q-LAND-03`) return [NO_ORDER].
 */
class TacticsTable(val raw: ByteArray) {
    init {
        if (raw.isEmpty() || raw.size % ROW_SIZE != 0) {
            throw ArchiveFormatException("TACTICS.LZW is ${raw.size} bytes, expected non-empty multiple of $ROW_SIZE")
        }
    }

    val rowCount: Int get() = raw.size / ROW_SIZE

    fun order(offset: Int, slot: Int): Int {
        if (offset < 0 || slot < 0) return NO_ORDER
        val idx = offset + slot
        return if (idx in raw.indices) raw[idx].toInt() and 0xFF else NO_ORDER
    }

    companion object {
        const val ROW_SIZE = 17
        const val EXPECTED_SIZE = 629
        const val NO_ORDER = 0x80
    }
}
