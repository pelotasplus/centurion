package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.archive.ArchiveFormatException

data class PlaceRecord(val province: Int, val flags: Int, val name: String)

/** CENT/PLACES.LZW decoded: `u8 province, u8 flags, char[18] name` (NUL padded, latin1). */
object Places {
    const val COUNT = 66
    const val SIZE = 20

    fun parse(decoded: ByteArray): List<PlaceRecord> {
        if (decoded.size != COUNT * SIZE) throw ArchiveFormatException("PLACES must be ${COUNT * SIZE} bytes, got ${decoded.size}")
        return List(COUNT) { n ->
            val at = n * SIZE
            val name = (at + 2 until at + SIZE).map { decoded[it].toInt() and 0xFF }.takeWhile { it != 0 }
            PlaceRecord(decoded[at].toInt() and 0xFF, decoded[at + 1].toInt() and 0xFF, name.joinToString("") { it.toChar().toString() })
        }
    }
}
