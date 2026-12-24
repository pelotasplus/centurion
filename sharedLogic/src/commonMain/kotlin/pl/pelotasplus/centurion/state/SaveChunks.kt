package pl.pelotasplus.centurion.state

/** The save file: 24 DS chunks listed by the (ptr, len) table at DS:5BDE (listing "THE SAVE FILES"). */
object SaveChunks {
    const val TABLE = 0x5BDE
    const val SIZE = 1780

    /** End of the table walk: `cmp dx, 5C44h` at 017f:75D9 (dx = slot + 2), i.e. 25 slots incl. the final 0/0. */
    const val TABLE_END = 0x5C44

    /**
     * The (ptr, len) slots walked by address like 017f:75A3/75E8 (listing L786-788: bounded by DS:5C44, not by 0/0).
     * Zero-length slots copy nothing, so they are left out.
     */
    fun table(ds: DsImage): List<Pair<Int, Int>> =
        (TABLE until TABLE_END - 2 step 4).map { ds.u16(it) to ds.u16(it + 2) }.filter { it.second != 0 }

    /** Whether a save holds the byte [at]. */
    fun holds(ds: DsImage, at: Int): Boolean = table(ds).any { (ptr, len) -> ((at - ptr) and 0xFFFF) < len }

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
        val total = chunks.sumOf { it.second }
        require(bytes.size == total) { "save must be $total bytes, got ${bytes.size}" }
        var at = 0
        for ((ptr, len) in chunks) {
            for (i in 0 until len) ds.bytes[(ptr + i) and 0xFFFF] = bytes[at + i]
            at += len
        }
    }
}
