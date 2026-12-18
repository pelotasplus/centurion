package pl.pelotasplus.centurion.picture

import pl.pelotasplus.centurion.archive.ArchiveFormatException

/** Already-unpacked 8bpp CMAP-index picture (e.g. `BlockCodec.decodePacked` of WORLD.LZW). */
object RawPictureDecoder {
    fun decode(block: ByteArray, width: Int = 320, height: Int = 200): Picture {
        if (width < 0 || height < 0 || block.size.toLong() != width.toLong() * height) throw ArchiveFormatException("raw picture is ${block.size} bytes, expected ${width}x$height")
        block.forEachIndexed { i, b ->
            if ((b.toInt() and 0xFF) >= Palette.SIZE) throw ArchiveFormatException("raw pixel $i = ${b.toInt() and 0xFF}, outside CMAP")
        }
        return Picture(width, height, 0, 0, -1, 0, block.copyOf(), usesPaletteTable = false)
    }
}
