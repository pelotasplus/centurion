package pl.pelotasplus.centurion.state

/** The save file: 24 DS chunks listed by the (ptr, len) table at DS:5BDE (listing "THE SAVE FILES"). */
object SaveChunks {
    const val TABLE = 0x5BDE
    const val SIZE = 1780

    /** (ptr, len) pairs up to the terminating 0/0 (or the end of DS). */
    fun table(ds: DsImage): List<Pair<Int, Int>> {
        val out = mutableListOf<Pair<Int, Int>>()
        var p = TABLE
        while (p + 3 < DsImage.SIZE) {
            val ptr = ds.u16(p)
            val len = ds.u16(p + 2)
            if (ptr == 0 && len == 0) return out
            out += ptr to len
            p += 4
        }
        return out
    }

    /** `017f:75A3`: chunks concatenated in table order. */
    fun gather(ds: DsImage): ByteArray {
        val chunks = table(ds)
        val out = ByteArray(chunks.sumOf { it.second })
        var at = 0
        for ((ptr, len) in chunks) {
            for (i in 0 until len) out[at + i] = ds.bytes[(ptr + i) and 0xFFFF]
            at += len
        }
        return out
    }

    /** `017f:75E8`: [bytes] copied back into the chunks in table order. */
    fun scatter(ds: DsImage, bytes: ByteArray) {
        val chunks = table(ds)
        require(bytes.size == chunks.sumOf { it.second }) { "save must be ${chunks.sumOf { it.second }} bytes, got ${bytes.size}" }
        var at = 0
        for ((ptr, len) in chunks) {
            for (i in 0 until len) ds.bytes[(ptr + i) and 0xFFFF] = bytes[at + i]
            at += len
        }
    }
}
