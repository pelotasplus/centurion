package pl.pelotasplus.centurion.picture

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.archive.OkumuraLzss
import pl.pelotasplus.centurion.state.u16le

/**
 * .CBM: 14-byte header (u16 width, i16 x, i16 y, u8 bpr, u8 height, u8 b8, u8 palette, u32 size),
 * then an LZSS stream of exactly `size` bytes of 4bpp pixels, high nibble first, rows padded to bpr.
 */
object CbmDecoder {
    private const val HEADER = 14

    fun decode(block: ByteArray, tables: PaletteTables): Picture {
        if (block.size < HEADER) throw ArchiveFormatException("CBM is ${block.size} bytes, no header")
        fun u8(i: Int) = block[i].toInt() and 0xFF
        val width = block.u16le(0)
        val x = block.u16le(2).toShort().toInt()
        val y = block.u16le(4).toShort().toInt()
        val bpr = u8(6)
        val height = u8(7)
        val b8 = u8(8)
        val pal = u8(9)
        val size = block.u16le(10).toLong() or (block.u16le(12).toLong() shl 16)
        if (width == 0 || height == 0) throw ArchiveFormatException("CBM is empty ${width}x$height")
        if (bpr != (width + 1) / 2) throw ArchiveFormatException("CBM bpr $bpr does not fit width $width")
        if (bpr.toLong() * height != size) throw ArchiveFormatException("CBM $bpr*$height != size $size")
        if (pal >= tables.count) throw ArchiveFormatException("CBM palette $pal outside 0..${tables.count - 1}")
        if (b8 > 15) throw ArchiveFormatException("CBM key $b8 is not a nibble")

        val packed = OkumuraLzss.decode(block.copyOfRange(HEADER, block.size), size.toInt())
        val pixels = ByteArray(width * height)
        for (row in 0 until height) for (col in 0 until width) {
            val b = packed[row * bpr + col / 2].toInt()
            pixels[row * width + col] = (if (col % 2 == 0) (b shr 4) and 0xF else b and 0xF).toByte()
        }
        return Picture(width, height, x, y, b8, pal, pixels, usesPaletteTable = true)
    }
}
