package pl.pelotasplus.centurion.archive

/** Packed archive block: u32le unpacked size, then an Okumura LZSS stream. */
object BlockCodec {
    private const val MAX_SIZE = 16 shl 20

    fun decodePacked(stored: ByteArray): ByteArray {
        if (stored.size < 4) throw ArchiveFormatException("packed block is ${stored.size} bytes, no size header")
        var size = 0L
        for (i in 3 downTo 0) size = (size shl 8) or (stored[i].toLong() and 0xFF)
        if (size > MAX_SIZE) throw ArchiveFormatException("packed block claims unreasonable size $size")
        return OkumuraLzss.decode(stored.copyOfRange(4, stored.size), size.toInt())
    }
}
