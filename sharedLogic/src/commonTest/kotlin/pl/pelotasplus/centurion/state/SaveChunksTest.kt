package pl.pelotasplus.centurion.state

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SaveChunksTest {
    /** Two chunks listed out of address order: (0x3000, 3) then (0x2000, 2), then 0/0. */
    private fun syntheticDs() = DsImage().apply {
        w16(SaveChunks.TABLE, 0x3000); w16(SaveChunks.TABLE + 2, 3)
        w16(SaveChunks.TABLE + 4, 0x2000); w16(SaveChunks.TABLE + 6, 2)
        intArrayOf(0xA1, 0xA2, 0xA3).forEachIndexed { i, b -> w8(0x3000 + i, b) }
        intArrayOf(0xB1, 0xB2).forEachIndexed { i, b -> w8(0x2000 + i, b) }
    }

    @Test
    fun tableSkipsEmptySlots() {
        assertEquals(listOf(0x3000 to 3, 0x2000 to 2), SaveChunks.table(syntheticDs()))
    }

    @Test
    fun tableIsBoundedByAddressNotByZeroPair() {
        val ds = syntheticDs().apply {
            w16(0x5C3E, 0x4000); w16(0x5C40, 1) // slot 24, after a 0/0: still walked
            w16(0x5C42, 0x5000); w16(0x5C44, 1) // past DS:5C44: never read
        }
        assertEquals(listOf(0x3000 to 3, 0x2000 to 2, 0x4000 to 1), SaveChunks.table(ds))
    }

    @Test
    fun noProvinceOwnedWhenAllStatusesZero() {
        assertFalse(GameState(DsImage()).anyProvinceOwned())
    }

    @Test
    fun gatherFollowsTableOrder() {
        val bytes = SaveChunks.gather(syntheticDs())
        assertContentEquals(intArrayOf(0xA1, 0xA2, 0xA3, 0xB1, 0xB2).map { it.toByte() }.toByteArray(), bytes)
    }

    @Test
    fun scatterRoundTrips() {
        val src = syntheticDs()
        val dst = syntheticDs().apply {
            for (i in 0 until 3) w8(0x3000 + i, 0)
            for (i in 0 until 2) w8(0x2000 + i, 0)
        }
        SaveChunks.scatter(dst, SaveChunks.gather(src))
        assertContentEquals(src.bytes, dst.bytes)
    }
}
