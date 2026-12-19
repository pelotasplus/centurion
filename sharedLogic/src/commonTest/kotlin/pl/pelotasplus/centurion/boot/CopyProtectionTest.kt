package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CopyProtectionTest {
    @Test
    fun parseReadsProvinceFlagsAndNulTrimmedName() {
        val b = SyntheticBoot.placeRecords()
        "ABCDEFGHIJKLMNOPQR".forEachIndexed { j, c -> b[20 + 2 + j] = c.code.toByte() }
        b[20] = 0xFE.toByte(); b[21] = 0x9C.toByte()
        val p = Places.parse(b)
        assertEquals(Places.COUNT, p.size)
        assertEquals(PlaceRecord(0, 0x00, "Place0"), p[0])
        assertEquals(PlaceRecord(0xFE, 0x9C, "ABCDEFGHIJKLMNOPQR"), p[1])
        assertEquals(PlaceRecord(65 % 25, (65 % 7 shl 4) or 65 % 4, "Place65"), p[65])
    }

    @Test
    fun parseRejectsWrongSize() {
        assertFailsWith<ArchiveFormatException> { Places.parse(ByteArray(66 * 20 - 1)) }
        assertFailsWith<ArchiveFormatException> { Places.parse(ByteArray(2 * 20)) }
    }

    @Test
    fun pickDrawsRandom66() {
        assertEquals(65, CopyProtection.pick(Rng(DsImage()).apply { seed(0, 4) }))
        assertEquals(53, CopyProtection.pick(Rng(DsImage()).apply { seed(0, 3) }))
    }

    @Test
    fun promptConcatenatesDsStrings() {
        val ds = SyntheticBoot.ds()
        val r = Places.parse(SyntheticBoot.placeRecords())[9]
        assertEquals("Name the East Burg of\nland Terra9?", CopyProtection.prompt(ds, r))
        assertEquals("Name the Sea Fort of\nland Mare3?", CopyProtection.prompt(ds, PlaceRecord(30, 0x50, "")))
    }

    @Test
    fun qBoot03RitualDecryptsNamesWithVgaPrefix() {
        val ds = SyntheticBoot.ds().apply { w16(0x9B26, 2) }
        CopyProtection.ritual(ds)
        assertEquals(listOf("malfa", "mbeta", "mgamm", "mdel", "mepsil", "mzeta", "omeg"), names(ds))
        assertEquals(List(5) { 0xEA } + 0, (0..5).map { ds.u8(SyntheticBoot.KEY_DS + it) })
    }

    @Test
    fun qBoot03RitualUsesEPrefixWhenNotVga() {
        val ds = SyntheticBoot.ds()
        CopyProtection.ritual(ds)
        assertEquals(listOf("ealfa", "ebeta", "egamm", "edel", "eepsil", "ezeta", "omeg"), names(ds))
    }

    @Test
    fun parseKeepsLatin1HighBytes() {
        val b = SyntheticBoot.placeRecords()
        b.fill(0, 2, 20)
        b[2] = 'R'.code.toByte(); b[3] = 0xE9.toByte(); b[4] = 0xFF.toByte()
        assertEquals("R\u00E9\u00FF", Places.parse(b)[0].name)
    }

    @Test
    fun promptDirectionIndex6IsEmptyAndFieldsAreMaskedToU8() {
        val ds = SyntheticBoot.ds()
        assertEquals("Name the Fort of\nland Terra0?", CopyProtection.prompt(ds, PlaceRecord(0, 0x60, "")))
        assertEquals("Name the Sea Fort of\nland Terra1?", CopyProtection.prompt(ds, PlaceRecord(0x101, 0x150, "")))
    }

    @Test
    fun qBoot03RitualKeyStopsWhereAByteDecodesToNul() {
        val ds = SyntheticBoot.ds()
        val k = SyntheticBoot.KEY_DS
        ds.w8(k, 'q'.code xor 0x47); ds.w8(k + 1, 0x47); ds.w8(k + 2, 'e'.code xor 0x47); ds.w8(k + 3, 0)
        CopyProtection.ritual(ds)
        assertEquals(listOf(0xEA, 0, 'e'.code xor 0x47), (0..2).map { ds.u8(k + it) })
    }

    @Test
    fun ritualOnNulLessDsTerminates() {
        val ds = DsImage(ByteArray(DsImage.SIZE) { 1 })
        CopyProtection.ritual(ds)
        assertEquals(0xEA, ds.u8(SyntheticBoot.KEY_DS))
    }

    private fun names(ds: DsImage) = (0 until 7).map { ds.cstr(ds.u16(SyntheticBoot.NAMES_DS + 2 * it)) }
}
