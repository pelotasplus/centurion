package pl.pelotasplus.centurion.naval

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CollideTableTest {
    @Test
    fun rejectsWrongSize() {
        assertFailsWith<IllegalArgumentException> { CollideTable(ByteArray(0)) }
        assertFailsWith<IllegalArgumentException> { CollideTable(ByteArray(815)) }
        assertFailsWith<IllegalArgumentException> { CollideTable(ByteArray(817)) }
    }

    @Test
    fun signedBytesStrideAndBowIndexing() {
        // Fill every byte with a distinct sentinel pattern, then place specific signed values at exact offsets
        // to separate signed s8 from unsigned u8, 240-byte vs 272-byte array stride, and 16*kind + heading bow indexing.
        val raw = ByteArray(CollideTable.EXPECTED_SIZE) { 0x7F.toByte() }

        // Put distinct negative and positive signed bytes in each of the five sub-arrays:
        // circleDx[0..239], circleDy[240..479], circleR[480..719], bowDx[720..767], bowDy[768..815].
        // At kind=0, heading=0, c=0 -> idx = 0:
        raw[0 + 0] = (-128).toByte()   // 0x80 -> -128 (not 128)
        raw[240 + 0] = (-10).toByte()  // 0xF6 -> -10 (not 246)
        raw[480 + 0] = (-1).toByte()   // 0xFF -> -1 (not 255)
        // Put decoy values at 272-byte stride positions (272, 544) so a wrong 272-byte stride fails immediately.
        raw[272] = 42.toByte()
        raw[544] = 43.toByte()

        // Non-trivial index separating kind*80 + heading*5 + c from transposed layouts:
        // kind=1, heading=4, c=3 -> 80 + 20 + 3 = 103
        val idx1 = 1 * 80 + 4 * 5 + 3
        raw[0 + idx1] = (-15).toByte()
        raw[240 + idx1] = 14.toByte()
        raw[480 + idx1] = 7.toByte()

        // Last circle slot: kind=2, heading=15, c=4 -> 160 + 75 + 4 = 239 (boundary right before circleDy[0] at 240)
        val lastCircle = 2 * 80 + 15 * 5 + 4
        assertEquals(239, lastCircle)
        raw[0 + lastCircle] = (-12).toByte()
        raw[240 + lastCircle] = (-13).toByte()
        raw[480 + lastCircle] = 8.toByte()

        // Bow indexing: 16 * kind + heading (separates from 3 * heading + kind and wrong table base)
        // kind=0, heading=0 -> bowIndex = 0
        raw[720 + 0] = 0.toByte()
        raw[768 + 0] = (-20).toByte()
        // kind=1, heading=4 -> bowIndex = 20 (transposed 3*4+1 = 13)
        raw[720 + 20] = 24.toByte()
        raw[768 + 20] = (-25).toByte()
        raw[720 + 13] = 99.toByte()
        raw[768 + 13] = 98.toByte()
        // Last bow slot: kind=2, heading=15 -> bowIndex = 47 (boundary right before 768 / 816)
        raw[720 + 47] = (-25).toByte()
        raw[768 + 47] = (-128).toByte()

        val table = CollideTable(raw)

        assertEquals(-128, table.circleDx(0, 0, 0))
        assertEquals(-10, table.circleDy(0, 0, 0))
        assertEquals(-1, table.circleR(0, 0, 0))

        assertEquals(-15, table.circleDx(1, 4, 3))
        assertEquals(14, table.circleDy(1, 4, 3))
        assertEquals(7, table.circleR(1, 4, 3))

        assertEquals(-12, table.circleDx(2, 15, 4))
        assertEquals(-13, table.circleDy(2, 15, 4))
        assertEquals(8, table.circleR(2, 15, 4))

        assertEquals(0, table.bowDx(0, 0))
        assertEquals(-20, table.bowDy(0, 0))
        assertEquals(24, table.bowDx(1, 4))
        assertEquals(-25, table.bowDy(1, 4))
        assertEquals(-25, table.bowDx(2, 15))
        assertEquals(-128, table.bowDy(2, 15))
    }

    @Test
    fun rejectsOutOfRangeIndices() {
        val table = CollideTable(ByteArray(CollideTable.EXPECTED_SIZE))
        assertFailsWith<IllegalArgumentException> { table.circleDx(-1, 0, 0) }
        assertFailsWith<IllegalArgumentException> { table.circleDx(3, 0, 0) }
        assertFailsWith<IllegalArgumentException> { table.circleDy(0, -1, 0) }
        assertFailsWith<IllegalArgumentException> { table.circleDy(0, 16, 0) }
        assertFailsWith<IllegalArgumentException> { table.circleR(0, 0, -1) }
        assertFailsWith<IllegalArgumentException> { table.circleR(0, 0, 5) }
        assertFailsWith<IllegalArgumentException> { table.bowDx(-1, 0) }
        assertFailsWith<IllegalArgumentException> { table.bowDx(3, 0) }
        assertFailsWith<IllegalArgumentException> { table.bowDy(0, -1) }
        assertFailsWith<IllegalArgumentException> { table.bowDy(0, 16) }
    }
}
