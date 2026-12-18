package pl.pelotasplus.centurion.picture

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SpriteSheetTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    private fun header(
        width: Int, hotX: Int, hotY: Int, bpr: Int, height: Int, key: Int, pal: Int, offPlus2: Int, segment: Int = 0,
    ) = bytes(
        width and 0xFF, width shr 8, hotX and 0xFF, (hotX shr 8) and 0xFF, hotY and 0xFF, (hotY shr 8) and 0xFF,
        bpr, height, key, pal, offPlus2 and 0xFF, offPlus2 shr 8, segment and 0xFF, segment shr 8,
    )

    // Sprite 0: 3x2 at DAT 0 (bpr 2); sprite 1: 4x1 at DAT 4 (bpr 2).
    private val hdr = header(3, -5, 7, 2, 2, 1, 10, 2) + header(4, 300, -1, 2, 1, 15, 32, 6)
    private val dat = bytes(0x12, 0x3F, 0x45, 0x6E, 0xAB, 0xCD)

    @Test
    fun decodesHeadersAndUnpacksHighNibbleFirstCroppingPad() {
        val s = SpriteSheetDecoder.decode(hdr, dat)
        assertEquals(2, s.size)
        with(s[0]) {
            assertEquals(3, width); assertEquals(2, height)
            assertEquals(-5, hotX); assertEquals(7, hotY)
            assertEquals(1, key); assertEquals(10, tableIndex)
            assertTrue(usesPaletteTable)
            assertContentEquals(bytes(1, 2, 3, 4, 5, 6), pixels)
        }
        with(s[1]) {
            assertEquals(4, width); assertEquals(1, height)
            assertEquals(300, hotX); assertEquals(-1, hotY)
            assertEquals(15, key); assertEquals(32, tableIndex)
            assertContentEquals(bytes(10, 11, 12, 13), pixels)
        }
    }

    @Test
    fun wideSpriteAndSegmentIgnored() {
        val s = SpriteSheetDecoder.decode(header(300, 0, 0, 150, 1, 0, 0, 2, segment = 0x1234), ByteArray(150) { 0x12 })
        assertEquals(300, s[0].width)
        assertEquals(List(300) { (if (it % 2 == 0) 1 else 2).toByte() }, s[0].pixels.toList())
    }

    @Test
    fun emptyHdrIsEmptySheet() {
        assertEquals(emptyList(), SpriteSheetDecoder.decode(ByteArray(0), dat))
    }

    @Test
    fun rejectsBadInput() {
        assertFailsWith<ArchiveFormatException> { SpriteSheetDecoder.decode(hdr.copyOf(27), dat) }
        assertFailsWith<ArchiveFormatException> { SpriteSheetDecoder.decode(hdr, dat.copyOf(5)) }
        assertFailsWith<ArchiveFormatException> { SpriteSheetDecoder.decode(header(3, 0, 0, 1, 2, 1, 10, 2), dat) }
        assertFailsWith<ArchiveFormatException> { SpriteSheetDecoder.decode(header(3, 0, 0, 3, 2, 1, 10, 2), dat) } // oversized bpr
        assertFailsWith<ArchiveFormatException> { SpriteSheetDecoder.decode(header(3, 0, 0, 2, 2, 1, 33, 2), dat) }
        assertFailsWith<ArchiveFormatException> { SpriteSheetDecoder.decode(header(3, 0, 0, 2, 2, 16, 10, 2), dat) }
        assertFailsWith<ArchiveFormatException> { SpriteSheetDecoder.decode(header(3, 0, 0, 2, 2, 1, 10, 1), dat) }
        assertFailsWith<ArchiveFormatException> { SpriteSheetDecoder.decode(header(0, 0, 0, 0, 2, 1, 10, 2), dat) }
        assertFailsWith<ArchiveFormatException> { SpriteSheetDecoder.decode(header(3, 0, 0, 2, 0, 1, 10, 2), dat) }
    }
}
