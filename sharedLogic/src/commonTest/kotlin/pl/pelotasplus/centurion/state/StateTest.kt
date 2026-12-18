package pl.pelotasplus.centurion.state

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StateTest {
    @Test
    fun dsImageReadsWritesLittleEndian() {
        val ds = DsImage()
        ds.w16(0x00C8, 0x1234)
        assertEquals(0x1234, ds.u16(0x00C8))
        assertEquals(0x34, ds.u8(0x00C8))
        ds.w8(0xFFFF, 0xFF)
        assertEquals(-1, ds.s8(0xFFFF))
        assertEquals(0xFF, ds.u8(0xFFFF))
        ds.w16(0x10, 0x8001)
        assertEquals(-0x7FFF, ds.s16(0x10))
    }

    @Test
    fun dsImageRejectsWrongSize() {
        assertFailsWith<IllegalArgumentException> { DsImage(ByteArray(1)) }
    }

    @Test
    fun dsImageOffsetsWrap() {
        val ds = DsImage()
        ds.w16(0x1_00C8, 0xBEEF)
        assertEquals(0xBEEF, ds.u16(0x00C8))
        ds.w16(0xFFFF, 0xABCD)
        assertEquals(0xCD, ds.u8(0xFFFF))
        assertEquals(0xAB, ds.u8(0x0000))
        assertEquals(0xABCD, ds.u16(-1))
    }

    private fun syntheticOvl(size: Int = OvlDgroup.FILE_END) = ByteArray(size).also { o ->
        intArrayOf(0x1A, 0x00, 0xB7, 0x18, 0xE3, 0xA3, 0x67, 0x0E).forEachIndexed { i, b -> o[0xB3F0 + i] = b.toByte() }
        for (off in intArrayOf(0xA55A, 0xA423)) {
            o[0xB400 + off] = 0x63
            o[0xB400 + off + 1] = 0x0E
        }
        o[0xB400] = 0x11
        o[0x1780F] = 0x22
    }

    @Test
    fun ovlDgroupCopiesAndRelocates() {
        val ds = OvlDgroup.load(syntheticOvl())
        assertEquals(0x11, ds.u8(0))
        assertEquals(0x22, ds.u8(OvlDgroup.LENGTH - 1))
        assertEquals(0x0FE2, ds.u16(0xA55A))
        assertEquals(0x0FE2, ds.u16(0xA423))
        for (i in OvlDgroup.LENGTH until 0x10000) assertEquals(0, ds.u8(i), "tail at 0x${i.toString(16)}")
    }

    @Test
    fun ovlDgroupIgnoresBytesPastDgroup() {
        val ds = OvlDgroup.load(syntheticOvl(OvlDgroup.FILE_END + 16).also { it.fill(0x7F, OvlDgroup.FILE_END) })
        assertEquals(0, ds.u8(OvlDgroup.LENGTH))
    }

    @Test
    fun shortOvlThrows() {
        assertFailsWith<ArchiveFormatException> { OvlDgroup.load(ByteArray(OvlDgroup.FILE_END - 1)) }
        assertFailsWith<ArchiveFormatException> { OvlDgroup.load(ByteArray(0)) }
    }

    @Test
    fun rngMatchesOriginalVectors() {
        val ds = DsImage()
        val rng = Rng(ds)
        rng.seed(0x1234, 0x5678)
        assertEquals(listOf(37, 53, 0, 0, 7), listOf(100, 66, 1, 0, 10).map(rng::next))
        // next(0) still advances state (017F:076B always steps both words).
        assertEquals(0x5AB7 to 0x9025, rng.state())
        assertEquals(0x5AB7, ds.u16(0x00C8))
        assertEquals(0x9025, ds.u16(0x00CA))
    }

    @Test
    fun rngFullRange() {
        val rng = Rng(DsImage())
        rng.seed(0xFFFF, 0xFFFF)
        assertEquals(65531, rng.next(0xFFFF))
        rng.seed(0x1234, 0x5678)
        assertEquals(24757, rng.next(0xFFFF))
    }

    @Test
    fun rngReadsSeedFromDs() {
        val ds = DsImage()
        ds.w16(0x00C8, 0x1234)
        ds.w16(0x00CA, 0x5678)
        assertEquals(37, Rng(ds).next(100))
    }
}
