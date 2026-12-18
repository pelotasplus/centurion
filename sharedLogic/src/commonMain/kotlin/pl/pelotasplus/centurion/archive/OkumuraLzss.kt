package pl.pelotasplus.centurion.archive

/**
 * Okumura LZSS: 4096-byte ring (4078 spaces, 18 zeros), write pos 4078, LSB-first flags
 * (1 = literal, 0 = match), match = absolute ring offset (12 bits) + length 3..18.
 * Input must be consumed exactly; no end marker.
 */
object OkumuraLzss {
    private const val N = 4096
    private const val F = 18

    fun decode(src: ByteArray, expectedSize: Int): ByteArray {
        if (expectedSize < 0) throw ArchiveFormatException("negative LZSS size $expectedSize")
        // Best case: 1 flag byte + 8 two-byte matches (17 bytes) yield 8 * 18 = 144 bytes.
        if (expectedSize > src.size.toLong() * 144 / 17 + 144) {
            throw ArchiveFormatException("LZSS size $expectedSize impossible from ${src.size} bytes")
        }
        val ring = ByteArray(N).also { it.fill(0x20, 0, N - F) }
        var r = N - F
        val out = ByteArray(expectedSize)
        var o = 0
        var pos = 0
        var flags = 0
        var bits = 0

        fun next(): Int {
            if (pos >= src.size) throw ArchiveFormatException("LZSS stream truncated at $pos, output $o/$expectedSize")
            return src[pos++].toInt() and 0xFF
        }

        while (o < expectedSize) {
            if (bits == 0) { flags = next(); bits = 8 }
            val literal = flags and 1 != 0
            flags = flags shr 1; bits--
            if (literal) {
                val b = next().toByte()
                out[o++] = b; ring[r] = b; r = (r + 1) and (N - 1)
            } else {
                val lo = next()
                val hi = next()
                var off = lo or ((hi and 0xF0) shl 4)
                val len = (hi and 0x0F) + 3
                if (len > expectedSize - o) {
                    throw ArchiveFormatException("LZSS match overruns output (${o + len} > $expectedSize)")
                }
                repeat(len) {
                    val b = ring[off]
                    out[o++] = b; ring[r] = b
                    r = (r + 1) and (N - 1); off = (off + 1) and (N - 1)
                }
            }
        }
        if (pos != src.size) throw ArchiveFormatException("LZSS left ${src.size - pos} trailing bytes")
        return out
    }
}
