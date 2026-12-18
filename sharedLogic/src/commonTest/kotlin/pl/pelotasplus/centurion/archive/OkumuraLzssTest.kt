package pl.pelotasplus.centurion.archive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OkumuraLzssTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
    private fun ByteArray.text() = decodeToString()
    private val abc = bytes(0x07, 'A'.code, 'B'.code, 'C'.code)

    @Test
    fun decodesLiterals() = assertEquals("ABC", OkumuraLzss.decode(abc, 3).text())

    @Test
    fun decodesPackedBlock() = assertEquals("ABC", BlockCodec.decodePacked(bytes(3, 0, 0, 0) + abc).text())

    @Test
    fun decodesSelfOverlappingMatch() =
        assertEquals("AAAAAA", OkumuraLzss.decode(bytes(0x01, 'A'.code, 0xEE, 0xF2), 6).text())

    @Test
    fun ringStartsFilledWithSpaces() = assertEquals("   ", OkumuraLzss.decode(bytes(0x00, 0x00, 0x00), 3).text())

    @Test
    fun moreThanEightTokensAndRingWrap() {
        // 18 literals wrap the write pos to 0; match @4078 reads them back, match @4095 wraps the read pos.
        val src = bytes(0xFF) + "ABCDEFGH".encodeToByteArray() + bytes(0xFF) + "IJKLMNOP".encodeToByteArray() +
            bytes(0x03, 'Q'.code, 'R'.code, 0xEE, 0xF0, 0xFF, 0xF0)
        assertEquals("ABCDEFGHIJKLMNOPQRABCRAB", OkumuraLzss.decode(src, 24).text())
    }

    @Test
    fun ringTailStartsZeroed() =
        assertEquals(List(3) { 0.toByte() }, OkumuraLzss.decode(bytes(0x00, 0xFA, 0xF0), 3).toList())

    @Test
    fun expectedSizeZero() {
        assertEquals(0, OkumuraLzss.decode(ByteArray(0), 0).size)
        assertFailsWith<ArchiveFormatException> { OkumuraLzss.decode(bytes(0x01), 0) }
    }

    @Test
    fun rejectsImpossibleSizeBeforeAllocating() {
        assertFailsWith<ArchiveFormatException> { OkumuraLzss.decode(ByteArray(0), 1) }
        assertFailsWith<ArchiveFormatException> { OkumuraLzss.decode(ByteArray(1), Int.MAX_VALUE) }
        assertFailsWith<ArchiveFormatException> { BlockCodec.decodePacked(bytes(0, 0, 0, 1)) }
    }

    @Test
    fun rejectsMalformedStreams() {
        assertFailsWith<ArchiveFormatException> { OkumuraLzss.decode(abc, 2) } // output overflow
        assertFailsWith<ArchiveFormatException> { OkumuraLzss.decode(abc, 4) } // short output
        assertFailsWith<ArchiveFormatException> { OkumuraLzss.decode(abc, -1) }
        assertFailsWith<ArchiveFormatException> { OkumuraLzss.decode(bytes(0x07, 'A'.code, 'B'.code), 3) }
        assertFailsWith<ArchiveFormatException> { OkumuraLzss.decode(bytes(0x00, 0x00), 3) } // truncated match
        assertFailsWith<ArchiveFormatException> { OkumuraLzss.decode(bytes(0x00, 0x00, 0x00), 2) } // match overflow
        assertFailsWith<ArchiveFormatException> { OkumuraLzss.decode(abc + bytes(0), 3) } // trailing byte
        assertFailsWith<ArchiveFormatException> { OkumuraLzss.decode(abc + bytes(0x01), 3) } // trailing flag byte
    }

    @Test
    fun rejectsBadPackedSize() {
        assertFailsWith<ArchiveFormatException> { BlockCodec.decodePacked(bytes(3, 0, 0)) }
        assertFailsWith<ArchiveFormatException> { BlockCodec.decodePacked(bytes(0xFF, 0xFF, 0xFF, 0xFF) + abc) }
        assertFailsWith<ArchiveFormatException> { BlockCodec.decodePacked(bytes(4, 0, 0, 0) + abc) }
    }
}
