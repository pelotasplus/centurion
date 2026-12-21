package pl.pelotasplus.centurion.picture

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.state.u16le

/**
 * *HDR.LZW + *DAT.LZW (both already unpacked). HDR is 14-byte records: u16 width, i16 hotX, i16 hotY,
 * u8 bpr, u8 height, u8 key, u8 palette, u16 DAT offset + 2, u16 segment (0 on disk, ignored).
 * DAT holds 4bpp pixels, high nibble first, rows padded to bpr.
 */
object SpriteSheetDecoder {
    private const val RECORD = 14

    fun decode(hdr: ByteArray, dat: ByteArray): List<Picture> {
        if (hdr.size % RECORD != 0) throw ArchiveFormatException("sprite HDR is ${hdr.size} bytes, not a multiple of $RECORD")
        fun u8(i: Int) = hdr[i].toInt() and 0xFF
        return List(hdr.size / RECORD) { n ->
            val h = n * RECORD
            val width = hdr.u16le(h)
            val bpr = u8(h + 6)
            val height = u8(h + 7)
            val key = u8(h + 8)
            val pal = u8(h + 9)
            val base = hdr.u16le(h + 10) - 2
            fun fail(why: String): Nothing = throw ArchiveFormatException("sprite #$n: $why")
            if (width == 0 || height == 0) fail("empty ${width}x$height")
            if (bpr != (width + 1) / 2) fail("bpr $bpr does not fit width $width")
            if (pal >= PaletteTables.COUNT) fail("palette $pal outside 0..${PaletteTables.COUNT - 1}")
            if (key > 15) fail("key $key is not a nibble")
            if (base < 0) fail("DAT offset+2 is ${base + 2}")
            if (base + bpr * height > dat.size) fail("$base+$bpr*$height overruns DAT of ${dat.size}")
            val pixels = ByteArray(width * height)
            for (row in 0 until height) for (col in 0 until width) {
                val b = dat[base + row * bpr + col / 2].toInt()
                pixels[row * width + col] = (if (col % 2 == 0) (b shr 4) and 0xF else b and 0xF).toByte()
            }
            Picture(width, height, hdr.u16le(h + 2).toShort().toInt(), hdr.u16le(h + 4).toShort().toInt(), key, pal, pixels, usesPaletteTable = true)
        }
    }
}
