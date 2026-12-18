package pl.pelotasplus.centurion.text

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.state.DsImage

/** Proportional 1 bpp font for chars 32..127; rows MSB = leftmost, rowShift 1 rows are 2 bytes big-endian. */
class Font(
    val widths: IntArray,
    val yOffsets: IntArray,
    val glyphs: ByteArray,
    val height: Int,
    val leading: Int,
    val extra: Int,
    val rowShift: Int,
) {
    init {
        require(rowShift in 0..1) { "rowShift $rowShift unsupported" }
        require(height >= 0) { "negative height $height" }
        require(widths.size == COUNT && yOffsets.size == COUNT) { "font tables must have $COUNT entries" }
        require(glyphs.size == COUNT * (height shl rowShift)) { "glyphs size ${glyphs.size} != ${COUNT * (height shl rowShift)}" }
    }

    val rowBits: Int get() = 8 shl rowShift

    fun glyphIndex(ch: Char): Int = if (ch.code in FIRST until FIRST + COUNT) ch.code - FIRST else -1

    fun advance(ch: Char): Int = glyphIndex(ch).let { if (it < 0) 0 else widths[it] + extra }

    /** Row [row] of glyph [index], left-aligned in [rowBits] bits. */
    fun row(index: Int, row: Int): Int {
        require(index in 0 until COUNT && row in 0 until height) { "glyph $index row $row out of range" }
        val base = (index shl rowShift) * height + (row shl rowShift)
        val hi = glyphs[base].toInt() and 0xFF
        return if (rowShift == 0) hi else (hi shl 8) or (glyphs[base + 1].toInt() and 0xFF)
    }

    companion object {
        const val FIRST = 32
        const val COUNT = 96
    }
}

object FontLoader {
    const val FONT0_DESCRIPTOR_DS = 0xA05C
    const val FONT1_DESCRIPTOR_DS = 0xA3B4

    /** Descriptor: u16 widths, u16 yOffsets, u16 glyphs, u8 height, u8 leading, u8 extra, u8 rowShift. */
    fun load(ds: DsImage, descriptorOffset: Int): Font {
        val d = descriptorOffset
        val widths = ds.u16(d)
        val yOffsets = ds.u16(d + 2)
        val glyphs = ds.u16(d + 4)
        val height = ds.u8(d + 6)
        val rowShift = ds.u8(d + 9)
        if (rowShift !in 0..1) throw ArchiveFormatException("font at 0x${d.toString(16)}: rowShift $rowShift unsupported")
        return Font(
            widths = IntArray(Font.COUNT) { ds.u8(widths + it) },
            yOffsets = IntArray(Font.COUNT) { ds.u8(yOffsets + it) },
            glyphs = ByteArray(Font.COUNT * (height shl rowShift)) { ds.bytes[(glyphs + it) and 0xFFFF] },
            height = height,
            leading = ds.u8(d + 7),
            extra = ds.u8(d + 8),
            rowShift = rowShift,
        )
    }
}
