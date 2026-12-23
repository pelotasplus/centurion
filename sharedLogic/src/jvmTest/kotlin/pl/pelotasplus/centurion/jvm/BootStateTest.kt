package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.bootInit
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.cstr
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Post-boot DS and RNG, seed 4, Enter at tick 100, no other key. Expected bytes from captures/slice67/after-init.bin
 * and a no-key Spice86 dump at 017f:07D0. Not asserted (heap handles, driver specifics, timing): C0C6..C0CE,
 * C0E2..C0F7, C108..C111, C1DA..C1EA, C28A, A692..A698, 0042..0049, 0086..00A1, 00B6/00B8, 6AE2..6AE6,
 * AC60..C05F, CA60..D2ED, DFFE..DFFF.
 */
class BootStateTest {
    @Test
    fun dsAndRngAtHandoff() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
        val m = GameMachine(ds, GameAssets.boot(ready))
        var outcome: BootOutcome? = null
        m.start { outcome = bootInit(m) }
        while (m.ticks < 99) m.tick()
        m.post(GameAction.Confirm)
        m.tick()
        val t0 = m.timer.now
        while (outcome == null) m.tick()
        assertEquals(BootOutcome.EnterStrategicMap, outcome)
        assertEquals(0x1B0F to 0xE6F9, m.rng.state())
        assertEquals(t0 + 6912, m.timer.now)
        fun hex(at: Int, n: Int) = (at until at + n).joinToString("") { "%02x".format(ds.u8(it)) }
        assertEquals(0xFFFF, ds.u16(0x00BA))
        assertEquals(0x3E2E, ds.u16(0x3E40))
        assertEquals("ff1200ffff", hex(0x3EE9, 5)) // Q-AUDIO-06
        assertEquals(listOf(0x0074, 0x001A, 0x010C), listOf(ds.u16(0x6344), ds.u16(0x6346), ds.u16(0x6348)))
        assertEquals("mmenu", ds.cstr(0x636C))
        assertEquals(listOf("mnego", "mrace", "mglad", "mmap", "mnaval", "minit", "batl"), (0 until 7).map { ds.cstr(ds.u16(0x6420 + 2 * it)) })
        assertEquals("eaeaeaeaea00", hex(0x6444, 6))
        assertEquals("9c9cfc9c5c9d08030100", hex(0x9B56, 10))
        assertEquals(listOf(0x000F, 0x001A, 0x0002), listOf(ds.u16(0x9B69), ds.u16(0x9AFA), ds.u16(0x9B26)))
        assertEquals(listOf(0x00A0, 0x0064, 0x0000), listOf(ds.u16(0x0680), ds.u16(0x0682), ds.u16(0x0686)))
        assertEquals(0, ds.u8(0x068A))
        assertEquals(listOf(0, 0, 0x013F, 0x00C7), (0 until 4).map { ds.u16(0x00BC + 2 * it) })
        assertEquals(listOf("0000320000001e01000b6400", "0000000064001b02000c5000", "00001e0000001c03000d6400"), (3..5).map { hex(0x110E + 12 * it, 12) })
        assertEquals(listOf("001e010000008813ffff00635500", "001b02000000401fffff00504600", "001c03000000b80bffff005a5500"), (11..13).map { hex(0xC112 + 14 * it, 14) })
    }
}
