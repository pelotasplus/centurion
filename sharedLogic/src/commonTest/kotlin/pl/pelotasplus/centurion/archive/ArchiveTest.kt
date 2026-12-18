package pl.pelotasplus.centurion.archive

import pl.pelotasplus.centurion.util.findCaseInsensitive
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ArchiveTest {
    private val magic = byteArrayOf(0xCA.toByte(), 0xCA.toByte(), 0xD0.toByte(), 0xD0.toByte())
    private val dat = magic + byteArrayOf(0xAA.toByte(), 0xAA.toByte(), 0xAA.toByte(), 0xAA.toByte(), 1, 2, 3)

    private fun rec(offset: Long, size: Int, name: String, flags: Int): ByteArray {
        val out = ByteArray(20)
        for (i in 0 until 4) out[i] = (offset shr (8 * i)).toByte()
        out[4] = size.toByte(); out[5] = (size shr 8).toByte()
        name.encodeToByteArray().copyInto(out, 6)
        out[18] = flags.toByte(); out[19] = (flags shr 8).toByte()
        return out
    }

    // Reverse order on purpose: parse must not trust record order.
    private val dir = rec(8, 3, "B.BIN", 0x8000) + rec(4, 4, "A.BIN", 0xC000)

    @Test
    fun parsesRecordsInDirOrder() {
        val archive = Archive.parse(dir, dat)
        assertEquals(
            listOf(ArchiveRecord(8, 3, "B.BIN", 0x8000), ArchiveRecord(4, 4, "A.BIN", 0xC000)),
            archive.records,
        )
    }

    @Test
    fun lookupIsCaseInsensitive() {
        val archive = Archive.parse(dir, dat)
        assertEquals("A.BIN", archive.record("a.bin")?.name)
        assertNull(archive.record("C.BIN"))
    }

    @Test
    fun storedReturnsBlockBytes() {
        val archive = Archive.parse(dir, dat)
        assertContentEquals(byteArrayOf(0xAA.toByte(), 0xAA.toByte(), 0xAA.toByte(), 0xAA.toByte()), archive.stored("A.BIN"))
        assertContentEquals(byteArrayOf(1, 2, 3), archive.stored("b.bin"))
    }

    @Test
    fun storedMissingNameThrows() {
        assertFailsWith<ArchiveFormatException> { Archive.parse(dir, dat).stored("C.BIN") }
    }

    @Test
    fun rejectsWrongMagic() {
        val bad = dat.copyOf().also { it[0] = 0 }
        assertFailsWith<ArchiveFormatException> { Archive.parse(dir, bad) }
    }

    @Test
    fun rejectsShortDat() {
        assertFailsWith<ArchiveFormatException> { Archive.parse(dir, magic.copyOf(3)) }
    }

    @Test
    fun rejectsDirNotMultipleOf20() {
        assertFailsWith<ArchiveFormatException> { Archive.parse(dir + byteArrayOf(0), dat) }
    }

    @Test
    fun rejectsEmptyDir() {
        assertFailsWith<ArchiveFormatException> { Archive.parse(ByteArray(0), magic) }
    }

    @Test
    fun rejectsEmptyName() {
        assertFailsWith<ArchiveFormatException> {
            Archive.parse(rec(8, 3, "B.BIN", 0) + rec(4, 4, "", 0), dat)
        }
    }

    @Test
    fun rejectsZeroSize() {
        val d = magic + byteArrayOf(1)
        assertFailsWith<ArchiveFormatException> {
            Archive.parse(rec(4, 1, "A.BIN", 0) + rec(5, 0, "Z.BIN", 0), d)
        }
    }

    @Test
    fun rejectsDuplicateName() {
        assertFailsWith<ArchiveFormatException> {
            Archive.parse(rec(8, 3, "a.bin", 0) + rec(4, 4, "A.BIN", 0), dat)
        }
    }

    @Test
    fun rejectsFirstOffsetNot4() {
        assertFailsWith<ArchiveFormatException> {
            Archive.parse(rec(5, 3, "A.BIN", 0) + rec(8, 3, "B.BIN", 0), dat)
        }
    }

    @Test
    fun rejectsGap() {
        assertFailsWith<ArchiveFormatException> {
            Archive.parse(rec(4, 3, "A.BIN", 0) + rec(8, 3, "B.BIN", 0), dat)
        }
    }

    @Test
    fun rejectsOverlap() {
        assertFailsWith<ArchiveFormatException> {
            Archive.parse(rec(4, 5, "A.BIN", 0) + rec(8, 3, "B.BIN", 0), dat)
        }
    }

    @Test
    fun rejectsBlockPastEof() {
        assertFailsWith<ArchiveFormatException> {
            Archive.parse(rec(4, 4, "A.BIN", 0) + rec(8, 4, "B.BIN", 0), dat)
        }
    }

    @Test
    fun rejectsBlocksEndingBeforeEof() {
        assertFailsWith<ArchiveFormatException> {
            Archive.parse(rec(4, 4, "A.BIN", 0) + rec(8, 2, "B.BIN", 0), dat)
        }
    }

    @Test
    fun highBitOffsetDoesNotWrapNegative() {
        assertFailsWith<ArchiveFormatException> {
            Archive.parse(rec(4, 4, "A.BIN", 0) + rec(0xFFFF_FFF8L, 3, "B.BIN", 0), dat)
        }
    }

    @Test
    fun findCaseInsensitiveMatchesAndMisses() {
        val names = listOf("CENT.DIR", "OVL0.OVL")
        assertEquals("CENT.DIR", findCaseInsensitive(names, "cent.dir"))
        assertNull(findCaseInsensitive(names, "cent.dat"))
    }
}
