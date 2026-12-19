package pl.pelotasplus.centurion.machine

import pl.pelotasplus.centurion.state.DsImage
import kotlin.test.Test
import kotlin.test.assertEquals

class PcTimerTest {
    private val ds = DsImage()
    private val timer = PcTimer(ds)

    private fun setNow(v: Long) {
        ds.w16(0x42, v.toInt())
        ds.w16(0x44, (v shr 16).toInt())
    }

    @Test
    fun tickIncrementsAndCarriesIntoHighWord() {
        setNow(0x0000FFFF)
        timer.tick()
        assertEquals(0x00010000L, timer.now)
        assertEquals(0, ds.u16(0x42))
        assertEquals(1, ds.u16(0x44))
    }

    @Test
    fun tickWrapsAtU32Max() {
        setNow(0xFFFFFFFFL)
        timer.tick()
        assertEquals(0L, timer.now)
    }

    @Test
    fun biosDividerCountsDownAndResetsToFour() {
        ds.w8(0x8A, 4)
        val seen = List(5) { timer.tick(); ds.u8(0x8A) }
        assertEquals(listOf(3, 2, 1, 4, 3), seen)
    }

    @Test
    fun biosDividerByteWrapsFromZero() {
        ds.w8(0x8A, 0)
        timer.tick()
        assertEquals(0xFF, ds.u8(0x8A))
    }

    @Test
    fun markMasksSlotToFourBits() {
        setNow(0x12345678)
        timer.mark(17)
        assertEquals(0x5678, ds.u16(0x46 + 4))
        assertEquals(0x1234, ds.u16(0x48 + 4))
        assertEquals(0, ds.u16(0x46))
        timer.mark0()
        assertEquals(0x5678, ds.u16(0x46))
        assertEquals(0x1234, ds.u16(0x48))
    }

    @Test
    fun markAllWritesSixteenSlots() {
        setNow(0xABCD1234L)
        timer.markAll()
        for (k in 0 until 16) {
            assertEquals(0x1234, ds.u16(0x46 + 4 * k))
            assertEquals(0xABCD, ds.u16(0x48 + 4 * k))
        }
        assertEquals(0, ds.u16(0x46 + 64))
    }

    @Test
    fun elapsedCountsTicksSinceMark() {
        setNow(100)
        timer.mark(3)
        timer.mark0()
        repeat(504) { timer.tick() }
        assertEquals(504, timer.elapsed(3))
        assertEquals(504, timer.elapsed0())
    }

    @Test
    fun elapsedLowWordWrapsWithinSameHighWord() {
        setNow(0x0001FFF0)
        timer.mark(2)
        setNow(0x0001FFFF)
        assertEquals(0x0F, timer.elapsed(2))
    }

    @Test
    fun qBoot07ElapsedIsFfffWhenHighWordChanged() {
        setNow(0x0000FFF0)
        timer.mark(5)
        setNow(0x00010000)
        assertEquals(0xFFFF, timer.elapsed(5))
    }

    @Test
    fun elapsedLowWordUnderflowsAcrossMark() {
        setNow(0x0001FFF0)
        timer.mark(1)
        setNow(0x00010000)
        assertEquals(0x0010, timer.elapsed(1))
    }

    @Test
    fun elapsedMasksSlotToFourBits() {
        setNow(0x00020010)
        timer.mark(1)
        setNow(0x00020015)
        assertEquals(5, timer.elapsed(17))
    }

    @Test
    fun elapsedIsFfffWhenHighWordWrappedBelowSlot() {
        setNow(0xFFFFFFFFL)
        timer.mark(4)
        timer.tick()
        assertEquals(0xFFFF, timer.elapsed(4))
    }
}
