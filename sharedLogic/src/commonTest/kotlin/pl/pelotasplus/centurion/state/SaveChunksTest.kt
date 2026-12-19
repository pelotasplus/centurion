package pl.pelotasplus.centurion.state

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class SaveChunksTest {
    /** Two chunks listed out of address order: (0x3000, 3) then (0x2000, 2), then 0/0. */
    private fun syntheticDs() = DsImage().apply {
        w16(SaveChunks.TABLE, 0x3000); w16(SaveChunks.TABLE + 2, 3)
        w16(SaveChunks.TABLE + 4, 0x2000); w16(SaveChunks.TABLE + 6, 2)
        intArrayOf(0xA1, 0xA2, 0xA3).forEachIndexed { i, b -> w8(0x3000 + i, b) }
        intArrayOf(0xB1, 0xB2).forEachIndexed { i, b -> w8(0x2000 + i, b) }
    }

    @Test
    fun tableStopsAtZeroPair() {
        assertEquals(listOf(0x3000 to 3, 0x2000 to 2), SaveChunks.table(syntheticDs()))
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
