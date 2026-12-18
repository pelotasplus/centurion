package pl.pelotasplus.centurion.archive

data class ArchiveRecord(val offset: Int, val size: Int, val name: String, val flags: Int)

/**
 * A .DIR/.DAT pair. .DIR has no header: 20-byte records
 * (u32le offset, u16le size, u8[12] NUL-trimmed name, u16le flags).
 * .DAT starts with CA CA D0 D0; blocks tile 4..EOF with no gap or overlap.
 */
class Archive private constructor(val records: List<ArchiveRecord>, private val dat: ByteArray) {

    /** Case-insensitive lookup; null when absent. */
    fun record(name: String): ArchiveRecord? = records.firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** The block's bytes exactly as stored in the .DAT. */
    fun stored(name: String): ByteArray {
        val r = record(name) ?: throw ArchiveFormatException("no block named $name")
        return dat.copyOfRange(r.offset, r.offset + r.size)
    }

    companion object {
        private const val RECORD = 20
        private const val HEADER = 4
        private val MAGIC = byteArrayOf(0xCA.toByte(), 0xCA.toByte(), 0xD0.toByte(), 0xD0.toByte())

        fun parse(dir: ByteArray, dat: ByteArray): Archive {
            if (dat.size < HEADER || !dat.copyOfRange(0, HEADER).contentEquals(MAGIC)) {
                throw ArchiveFormatException(".DAT does not start CA CA D0 D0")
            }
            if (dir.isEmpty() || dir.size % RECORD != 0) {
                throw ArchiveFormatException(".DIR is ${dir.size} bytes, not a positive multiple of $RECORD")
            }

            val records = ArrayList<ArchiveRecord>(dir.size / RECORD)
            for (i in 0 until dir.size / RECORD) {
                val base = i * RECORD
                val offset = u32(dir, base)
                val size = u16(dir, base + 4)
                val raw = dir.copyOfRange(base + 6, base + 18)
                val end = raw.indexOf(0).let { if (it < 0) raw.size else it }
                val name = raw.copyOfRange(0, end).latin1()
                if (name.isEmpty()) throw ArchiveFormatException("record $i has an empty name")
                if (size == 0) throw ArchiveFormatException("$name has size 0")
                if (offset + size > dat.size) {
                    throw ArchiveFormatException("$name runs outside the .DAT ($offset+$size vs ${dat.size})")
                }
                if (records.any { it.name.equals(name, ignoreCase = true) }) {
                    throw ArchiveFormatException("duplicate block name $name")
                }
                records += ArchiveRecord(offset.toInt(), size, name, u16(dir, base + 18))
            }

            var pos = HEADER.toLong()
            for (r in records.sortedBy { it.offset }) {
                if (r.offset.toLong() != pos) {
                    val kind = if (r.offset > pos) "gap" else "overlap"
                    throw ArchiveFormatException("$kind at $pos, next block ${r.name} starts ${r.offset}")
                }
                pos += r.size
            }
            if (pos != dat.size.toLong()) throw ArchiveFormatException("blocks end at $pos, .DAT is ${dat.size}")

            return Archive(records, dat)
        }

        private fun u16(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)

        private fun u32(b: ByteArray, at: Int): Long = u16(b, at).toLong() or (u16(b, at + 2).toLong() shl 16)

        private fun ByteArray.latin1(): String = CharArray(size) { (this[it].toInt() and 0xFF).toChar() }.concatToString()
    }
}
