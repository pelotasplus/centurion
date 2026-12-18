package pl.pelotasplus.centurion.text

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.state.DsImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FontTest {
    // table 0: nibble n -> 100 + n; table 1: nibble n -> 200 + n
    private val tables = PaletteTables(listOf(IntArray(16) { 100 + it }, IntArray(16) { 200 + it }))

    private val glyphA = intArrayOf(0x60, 0x90, 0x90, 0xF0, 0x90, 0x90, 0x98, 0x00) // 0x08 lies beyond width 4

    private fun ds(rowShift: Int = 0, height: Int = 8): DsImage = DsImage().apply {
        w16(0x100, 0x200); w16(0x102, 0x300); w16(0x104, 0x400)
        w8(0x106, height); w8(0x107, 3); w8(0x108, 1); w8(0x109, rowShift)
        w8(0x200 + 33, 4); w8(0x200 + 34, 0); w8(0x200 + 35, 5)
        w8(0x300 + 35, 1)
        val rowBytes = 1 shl rowShift
        fun glyph(i: Int) = 0x400 + (i shl rowShift) * height
        if (rowShift == 0) {
            glyphA.forEachIndexed { r, b -> w8(glyph(33) + r, b) }
            repeat(8) { w8(glyph(34) + it, 0xFF) }
            w8(glyph(35), 0xF8)
        } else {
            w8(glyph(33), 0x80); w8(glyph(33) + 1, 0x01)
            w8(glyph(33) + rowBytes, 0x00); w8(glyph(33) + rowBytes + 1, 0x80)
        }
    }

    private fun font(rowShift: Int = 0, height: Int = 8) = FontLoader.load(ds(rowShift, height), 0x100)

    private fun inked(fb: Framebuffer): Map<Pair<Int, Int>, Int> = buildMap {
        for (y in 0 until fb.height) for (x in 0 until fb.width) fb.get(x, y).let { if (it != 0) put(x to y, it) }
    }

    private fun glyphAPixels(x: Int, y: Int, color: Int) = buildMap {
        for (r in 0 until 8) for (c in 0 until 4) if (glyphA[r] and (0x80 shr c) != 0) put(x + c to y + r, color)
    }

    @Test
    fun loadsDescriptorAndTables() {
        val f = font()
        assertEquals(8, f.height); assertEquals(3, f.leading); assertEquals(1, f.extra); assertEquals(0, f.rowShift)
        assertEquals(96, f.widths.size); assertEquals(96, f.yOffsets.size); assertEquals(96 * 8, f.glyphs.size)
        assertEquals(4, f.widths[33]); assertEquals(0, f.widths[34]); assertEquals(5, f.widths[35])
        assertEquals(1, f.yOffsets[35])
        assertEquals(glyphA.toList(), (0 until 8).map { f.glyphs[33 * 8 + it].toInt() and 0xFF })
        assertEquals(0x60, f.glyphs[33 * 8].toInt() and 0xFF)
        assertEquals(33, f.glyphIndex('A')); assertEquals(0, f.glyphIndex(' ')); assertEquals(95, f.glyphIndex('\u007F'))
        assertEquals(-1, f.glyphIndex('\n')); assertEquals(-1, f.glyphIndex('\u0080'))
        assertEquals(5, f.advance('A')); assertEquals(1, f.advance('B')); assertEquals(0, f.advance('\u00E9'))
    }

    @Test
    fun drawsSetBitsOnlyWithinWidth() {
        val fb = Framebuffer(20, 20)
        assertEquals(7, TextRenderer.draw(fb, font(), "A", 2, 3, 15, tables))
        assertEquals(glyphAPixels(2, 3, 115), inked(fb))
    }

    @Test
    fun zeroWidthAdvancesByExtraAndYOffsetShiftsDown() {
        val fb = Framebuffer(20, 20)
        assertEquals(14, TextRenderer.draw(fb, font(), "ABC", 2, 3, 15, tables))
        val expected = glyphAPixels(2, 3, 115) + (0 until 5).associate { (8 + it to 4) to 115 }
        assertEquals(expected, inked(fb))
    }

    @Test
    fun newlineResetsXAndStepsByHeightPlusLeading() {
        val fb = Framebuffer(20, 30)
        assertEquals(7, TextRenderer.draw(fb, font(), "A\nA", 2, 3, 15, tables))
        assertEquals(glyphAPixels(2, 3, 115) + glyphAPixels(2, 14, 115), inked(fb))
    }

    @Test
    fun ignoresControlAndHighChars() {
        val fb = Framebuffer(20, 20)
        assertEquals(7, TextRenderer.draw(fb, font(), "\u0001A\t\u00E9", 2, 3, 15, tables))
        assertEquals(glyphAPixels(2, 3, 115), inked(fb))
    }

    @Test
    fun colourComesFromSelectedTable() {
        val fb = Framebuffer(20, 20)
        TextRenderer.draw(fb, font(), "A", 0, 0, 6, tables, tableIndex = 1)
        assertEquals(glyphAPixels(0, 0, 206), inked(fb))
    }

    @Test
    fun rowShiftOneReadsTwoBigEndianBytesPerRow() {
        val ds = ds(rowShift = 1, height = 2).apply { w8(0x200 + 33, 16) }
        val f = FontLoader.load(ds, 0x100)
        assertEquals(96 * 2 * 2, f.glyphs.size)
        val fb = Framebuffer(40, 10)
        assertEquals(1 + 17, TextRenderer.draw(fb, f, "A", 1, 1, 15, tables))
        assertEquals(mapOf((1 to 1) to 115, (16 to 1) to 115, (9 to 2) to 115), inked(fb))
    }

    @Test
    fun clearBitsKeepBackground() {
        val fb = Framebuffer(20, 20).also { it.clear(7) }
        TextRenderer.draw(fb, font(), "A", 2, 3, 15, tables)
        val ink = glyphAPixels(2, 3, 115)
        for (y in 0 until 20) for (x in 0 until 20) assertEquals(ink[x to y] ?: 7, fb.get(x, y), "($x,$y)")
    }

    @Test
    fun clipsAtEdges() {
        val fb = Framebuffer(4, 4)
        TextRenderer.draw(fb, font(), "A", -2, -3, 15, tables)
        assertEquals(glyphAPixels(-2, -3, 115).filterKeys { (x, y) -> x in 0..3 && y in 0..3 }, inked(fb))
        fb.clear()
        TextRenderer.draw(fb, font(), "A", 2, 2, 15, tables)
        assertEquals(glyphAPixels(2, 2, 115).filterKeys { (x, y) -> x in 0..3 && y in 0..3 }, inked(fb))
    }

    @Test
    fun loaderWrapsDsOffsets() {
        val ds = ds().apply {
            w16(0x104, 0xFFF0) // glyphs start 16 bytes before the end of DS
            w8(0xFFF0, 0xAA); w8(0x0000, 0xBB)
        }
        val f = FontLoader.load(ds, 0x100)
        assertEquals(0xAA, f.glyphs[0].toInt() and 0xFF)
        assertEquals(0xBB, f.glyphs[16].toInt() and 0xFF)
    }

    @Test
    fun rowRejectsOutOfRange() {
        val f = font()
        assertFailsWith<IllegalArgumentException> { f.row(96, 0) }
        assertFailsWith<IllegalArgumentException> { f.row(0, 8) }
        assertFailsWith<IllegalArgumentException> { f.row(-1, 0) }
    }

    @Test
    fun rejectsUnsupportedRowShift() {
        assertFailsWith<ArchiveFormatException> { FontLoader.load(ds().apply { w8(0x109, 2) }, 0x100) }
    }
}
