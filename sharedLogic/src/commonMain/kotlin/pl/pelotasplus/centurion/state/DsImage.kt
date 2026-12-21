package pl.pelotasplus.centurion.state

/** 64 KiB data segment; offsets wrap at 16 bits, words are little endian. */
class DsImage(val bytes: ByteArray = ByteArray(SIZE)) {
    init {
        require(bytes.size == SIZE) { "DS image must be $SIZE bytes, got ${bytes.size}" }
    }

    fun u8(off: Int): Int = bytes[off and 0xFFFF].toInt() and 0xFF
    fun s8(off: Int): Int = bytes[off and 0xFFFF].toInt()
    fun u16(off: Int): Int = u8(off) or (u8(off + 1) shl 8)
    fun s16(off: Int): Int = u16(off).toShort().toInt()

    fun w8(off: Int, v: Int) {
        bytes[off and 0xFFFF] = v.toByte()
    }

    fun w16(off: Int, v: Int) {
        w8(off, v)
        w8(off + 1, v shr 8)
    }

    companion object {
        const val SIZE = 0x10000
    }
}

/** Unsigned 16-bit little-endian word at [at]. */
internal fun ByteArray.u16le(at: Int): Int = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)
