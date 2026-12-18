package pl.pelotasplus.centurion.picture

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.state.DsImage
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PictureTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    private fun cmap(): ByteArray = ByteArray(750).also {
        it[0] = 63
        it[16 * 3] = 16; it[16 * 3 + 1] = 42
        it[249 * 3 + 1] = 63; it[249 * 3 + 2] = 63
    }

    @Test
    fun paletteExpandsSixBitComponents() {
        val p = Palette.parseCmap(cmap())
        assertEquals(Rgb(255, 0, 0), p.rgb(0))
        assertEquals(Rgb(65, 170, 0), p.rgb(16))
        assertEquals(0xFF00FFFF.toInt(), p.argb(249))
        assertEquals(0xFF000000.toInt(), p.argb(1))
    }

    @Test
    fun paletteRejectsBadInput() {
        assertFailsWith<ArchiveFormatException> { Palette.parseCmap(ByteArray(749)) }
        assertFailsWith<ArchiveFormatException> { Palette.parseCmap(ByteArray(751)) }
        assertFailsWith<ArchiveFormatException> { Palette.parseCmap(cmap().also { it[5] = 64 }) }
        assertFailsWith<ArchiveFormatException> { Palette.parseCmap(cmap().also { it[5] = 0x80.toByte() }) }
        assertFailsWith<ArchiveFormatException> { Palette.parseCmap(cmap().also { it[5] = 0xFF.toByte() }) }
    }

    private val table10 = intArrayOf(0, 108, 16, 109, 110, 0, 104, 106, 111, 112, 113, 114, 115, 116, 117, 105)

    private fun tablesDs() = DsImage().also { ds -> table10.forEachIndexed { i, v -> ds.w8(0x60C0 + 10 * 16 + i, v) } }

    @Test
    fun paletteTablesReadFromDs() {
        val t = PaletteTables.fromDs(tablesDs())
        assertEquals(33, t.count)
        assertEquals(108, t.map(10, 1))
        assertEquals(105, t.map(10, 15))
        assertEquals(0, t.map(32, 15))
        assertFailsWith<ArchiveFormatException> { t.map(33, 0) }
        assertFailsWith<ArchiveFormatException> { t.map(0, 16) }
    }

    @Test
    fun paletteTablesRejectIndexOutsideCmap() {
        val ds = tablesDs().also { it.w8(0x62CF, 250) }
        assertFailsWith<ArchiveFormatException> { PaletteTables.fromDs(ds) }
    }

    // width 3, x -5, y 7, bpr 2, height 2, b8 1, palette 10, size 4; 4 literals.
    private fun cbm(width: Int = 3, bpr: Int = 2, height: Int = 2, b8: Int = 1, pal: Int = 10, size: Int = 4, y: Int = 7) =
        bytes(width, 0, 0xFB, 0xFF, y and 0xFF, (y shr 8) and 0xFF, bpr, height, b8, pal, size, 0, 0, 0) +
            bytes(0x0F, 0x12, 0x34, 0x51, 0x60)

    @Test
    fun cbmUnpacksHighNibbleFirstAndCropsPad() {
        val p = CbmDecoder.decode(cbm(), PaletteTables.fromDs(tablesDs()))
        assertEquals(3, p.width)
        assertEquals(2, p.height)
        assertEquals(-5, p.hotX)
        assertEquals(7, p.hotY)
        assertEquals(1, p.key)
        assertEquals(10, p.tableIndex)
        assertTrue(p.usesPaletteTable)
        assertContentEquals(bytes(1, 2, 3, 5, 1, 6), p.pixels)
        assertEquals(p, CbmDecoder.decode(cbm(), PaletteTables.fromDs(tablesDs())))
        assertEquals(p.hashCode(), CbmDecoder.decode(cbm(), PaletteTables.fromDs(tablesDs())).hashCode())
    }

    @Test
    fun cbmNegativeHotY() = assertEquals(-10, CbmDecoder.decode(cbm(y = -10), PaletteTables.fromDs(tablesDs())).hotY)

    @Test
    fun cbmEvenWidthKeepsAllNibbles() {
        val p = CbmDecoder.decode(cbm(width = 4), PaletteTables.fromDs(tablesDs()))
        assertContentEquals(bytes(1, 2, 3, 4, 5, 1, 6, 0), p.pixels)
    }

    @Test
    fun cbmRejectsMalformedBlocks() {
        val t = PaletteTables.fromDs(tablesDs())
        assertFailsWith<ArchiveFormatException> { CbmDecoder.decode(ByteArray(13), t) }
        assertFailsWith<ArchiveFormatException> { CbmDecoder.decode(cbm(width = 5), t) } // bpr mismatch
        assertFailsWith<ArchiveFormatException> { CbmDecoder.decode(cbm(size = 3), t) } // bpr*height != size
        assertFailsWith<ArchiveFormatException> { CbmDecoder.decode(cbm(pal = 33), t) }
        assertFailsWith<ArchiveFormatException> { CbmDecoder.decode(cbm(b8 = 16), t) }
        assertFailsWith<ArchiveFormatException> { CbmDecoder.decode(cbm() + bytes(0), t) } // trailing byte
        assertFailsWith<ArchiveFormatException> { CbmDecoder.decode(cbm().copyOf(18), t) } // truncated
        assertFailsWith<ArchiveFormatException> { CbmDecoder.decode(cbm(width = 0, bpr = 0, size = 0), t) }
        assertFailsWith<ArchiveFormatException> { CbmDecoder.decode(cbm(height = 0, size = 0), t) }
    }

    @Test
    fun rawPictureKeepsBytesInOrder() {
        val raw = bytes(0, 1, 2, 3, 249, 248, 247, 246)
        val p = RawPictureDecoder.decode(raw, 4, 2)
        assertEquals(4, p.width)
        assertEquals(2, p.height)
        assertEquals(-1, p.key)
        assertFalse(p.usesPaletteTable)
        assertContentEquals(raw, p.pixels)
        assertFailsWith<ArchiveFormatException> { RawPictureDecoder.decode(raw, 3, 2) }
        assertFailsWith<ArchiveFormatException> { RawPictureDecoder.decode(raw.copyOf(7), 4, 2) }
        assertFailsWith<ArchiveFormatException> { RawPictureDecoder.decode(raw, -4, -2) }
        assertFailsWith<ArchiveFormatException> { RawPictureDecoder.decode(ByteArray(0), 65536, 65536) } // Int product overflows to 0
    }

    @Test
    fun rawPictureRejectsIndicesOutsideCmap() {
        assertFailsWith<ArchiveFormatException> { RawPictureDecoder.decode(bytes(250), 1, 1) }
    }
}
