package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TacticsTableTest {
    @Test
    fun parsesRowsAndReadsInBounds() {
        val raw = ByteArray(34) { idx ->
            when (idx) {
                0 -> 0xCE.toByte()
                16 -> 0x80.toByte()
                17 -> 0x4B.toByte()
                33 -> 0xF5.toByte()
                else -> (idx and 0xFF).toByte()
            }
        }
        val table = TacticsTable(raw)
        assertEquals(2, table.rowCount)
        assertEquals(0xCE, table.order(0, 0))
        assertEquals(0x80, table.order(0, 16))
        assertEquals(0x4B, table.order(17, 0))
        assertEquals(0xF5, table.order(17, 16))
        assertEquals(5, table.order(0, 5))
    }

    @Test
    fun rejectsNonMultipleOf17() {
        assertFailsWith<ArchiveFormatException> { TacticsTable(ByteArray(0)) }
        assertFailsWith<ArchiveFormatException> { TacticsTable(ByteArray(18)) }
    }

    @Test
    fun Q_LAND_03_oobReturnsNoOrder() {
        val small = TacticsTable(ByteArray(34) { 0x11 })
        assertEquals(TacticsTable.NO_ORDER, small.order(17, 17))
        assertEquals(TacticsTable.NO_ORDER, small.order(17, 0x80))
        assertEquals(TacticsTable.NO_ORDER, small.order(-1, 0))
        assertEquals(TacticsTable.NO_ORDER, small.order(0, -1))

        val full = TacticsTable(ByteArray(TacticsTable.EXPECTED_SIZE) { 0x22 })
        assertEquals(37, full.rowCount)
        assertEquals(0x22, full.order(0x264, 16))
        assertEquals(TacticsTable.NO_ORDER, full.order(0x264, 17))
        assertEquals(TacticsTable.NO_ORDER, full.order(0x242, 0x80))
    }
}
