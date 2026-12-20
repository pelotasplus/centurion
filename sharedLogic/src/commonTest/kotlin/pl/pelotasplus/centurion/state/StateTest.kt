package pl.pelotasplus.centurion.state

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.strategic.strcpy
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

    /** Province fields at `DS:526C + 32p` (widths: listing `3DB7`, `6DB2..6E4D`). */
    @Test
    fun provinceFieldsRoundTrip() {
        val ds = DsImage(ByteArray(0x10000))
        val s = GameState(ds)
        val b = GameState.PROVINCES + 32 * 3
        ds.w16(0x5222 + 6, 0x8000)
        ds.strcpy(0x8000, "Gallia")
        assertEquals("Gallia", s.provinceName(3))
        ds.w16(b + 0x08, 0x1234); assertEquals(0x1234, s.manpower(3))
        ds.w8(b + 0x0E, 0xC8); assertEquals(0xC8, s.courage(3))
        ds.w8(b + 0x11, 0xF6); assertEquals(-10, s.awe(3))
        ds.w8(b + 0x14, 0xE0); assertEquals(-32, s.loyalty(3))
        ds.w8(b + 0x15, 0x90); assertEquals(0x90, s.lastTax(3))
        s.setUnrest(3, -20)
        assertEquals(0xEC, ds.u8(b + 0x12))
        assertEquals(-20, s.unrest(3))
        s.setWealth(3, 0xAB); assertEquals(0xAB, ds.u8(b + 0x13)); assertEquals(0xAB, s.wealth(3))
        s.setTributeRate(3, 0x9C); assertEquals(0x9C, ds.u8(b + 0x16)); assertEquals(0x9C, s.tributeRate(3))
        s.setPlunder(3, 0xC8); assertEquals(0xC8, ds.u8(b + 0x18)); assertEquals(0xC8, s.plunder(3))
        // Neighbouring bytes untouched by the byte setters.
        assertEquals(0, ds.u8(b + 0x17))
        assertEquals(0, ds.u8(b + 0x19))
    }

    /** Legion fields at `DS:1918 + 20k` (listing `3DB7`). */
    @Test
    fun legionFieldsRoundTrip() {
        val ds = DsImage(ByteArray(0x10000))
        val s = GameState(ds)
        val b = GameState.LEGIONS + 20 * 2
        ds.strcpy(b, "Prima")
        assertEquals("Prima", s.legionName(2))
        ds.w16(b + 0x06, 0x0BB8); assertEquals(3000, s.infantry(2))
        ds.w16(b + 0x08, 0x01F4); assertEquals(500, s.cavalry(2))
        ds.w8(b + 0x0A, 7); assertEquals(7, s.legionNumber(2))
        ds.w8(b + 0x0B, 0xC8); assertEquals(0xC8, s.legionCourage(2))
        ds.w8(b + 0x0D, 0xFF); assertEquals(0xFF, s.legionType(2))
        ds.w8(b + 0x0E, 3); assertEquals(3, s.legionStatus(2))
        ds.w8(b + 0x11, 0xFF); assertEquals(0xFF, s.legionFleet(2))
    }

    /** `634A` u16; `634E` u8 (`6DF6` `D0 2E 4E 63` byte shr). */
    @Test
    fun treasuryAndPopularityWrite() {
        val ds = DsImage(ByteArray(0x10000))
        val s = GameState(ds)
        s.treasury = 0xBEEF
        assertEquals(0xBEEF, ds.u16(0x634A))
        assertEquals(0xBEEF, s.treasury)
        s.popularity = 0x7F
        assertEquals(0x7F, ds.u8(0x634E))
        assertEquals(0, ds.u8(0x634F))
        assertEquals(0x7F, s.popularity)
        assertEquals(0x5FC0, GameState.TRIBUTE_POLICY)
        assertEquals(0xC09A, GameState.PLUNDER_TOTAL)
    }
}
