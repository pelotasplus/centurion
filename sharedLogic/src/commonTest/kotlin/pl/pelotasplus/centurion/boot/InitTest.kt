package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.machine.VgaDac
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.strategic.PictureCacheTest
import pl.pelotasplus.centurion.strategic.StrategicAssets
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InitTest {
    private fun fleetDs(i: Int, ships: List<Int>, owner: Int = 2, sea: Int = 0x1B): DsImage = DsImage().apply {
        listOf(0x32, 0x64, 0xC8).forEachIndexed { k, v -> w8(0x8EDE + k, v) }
        val f = 0x110E + 12 * i
        ships.forEachIndexed { k, v -> w16(f + 2 * k, v) }
        w8(f + 6, sea); w8(f + 7, owner); w8(f + 9, 0xFF)
        w8(0x527A + 32 * owner, 0x50); w8(0x527B + 32 * owner, 0x0C)
        val a = 0xC112 + 14 * (i + 8)
        for (j in 0 until 14) w8(a + j, 0x77)
    }

    private fun DsImage.fleet(i: Int) = (0 until 12).map { u8(0x110E + 12 * i + it) }
    private fun DsImage.army(i: Int) = (0 until 14).map { u8(0xC112 + 14 * (i + 8) + it) }

    @Test
    fun foreignFleetLinksArmyAndSetsInfantry() {
        val ds = fleetDs(3, listOf(0, 50, 0)).also(NewGameInit::foreignFleets)
        assertEquals(listOf(0, 0, 50, 0, 0, 0, 0x1B, 2, 0, 11, 100, 0), ds.fleet(3))
        // +0 untouched; +1 sea; +2 owner; +4 cavalry 0; +6 infantry 5000; +8 FFFF; +A 0; +B/+C province bytes; +D untouched.
        assertEquals(listOf(0x77, 0x1B, 2, 0, 0, 0, 0x88, 0x13, 0xFF, 0xFF, 0, 0x0C, 0x50, 0x77), ds.army(3))
    }

    @Test
    fun foreignFleetClampsAt8000() {
        val ds = fleetDs(4, listOf(0, 0, 100)).also(NewGameInit::foreignFleets)
        assertEquals(8000, ds.u16(0xC112 + 14 * 12 + 6))
        assertEquals(80, ds.u8(0x110E + 12 * 4 + 0x0A))
    }

    @Test
    fun qBoot10LastNonZeroShipTypeWins() {
        val ds = fleetDs(5, listOf(0, 50, 10)).also(NewGameInit::foreignFleets)
        assertEquals(2000, ds.u16(0xC112 + 14 * 13 + 6))
        assertEquals(200, ds.u8(0x110E + 12 * 5 + 0x0A))
    }

    @Test
    fun qBoot10ProductTruncatesBeforeClamp() {
        val ds = fleetDs(3, listOf(0, 0, 328)).also(NewGameInit::foreignFleets)
        assertEquals(64, ds.u16(0xC112 + 14 * 11 + 6))
        assertEquals(0, ds.u8(0x110E + 12 * 3 + 0x0A))
    }

    @Test
    fun emptyFleetLeavesInfantryAndCrew() {
        val ds = fleetDs(3, listOf(0, 0, 0)).also(NewGameInit::foreignFleets)
        assertEquals(0x7777, ds.u16(0xC112 + 14 * 11 + 6))
        assertEquals(0, ds.u8(0x110E + 12 * 3 + 0x0A))
    }

    private class Run(val m: GameMachine) {
        var outcome: BootOutcome? = null
        val attractAt = mutableListOf<Long>()
        var fontAtQuestion: List<Int>? = null
        var dacAtQuestion: Triple<Int, Int, Int>? = null
        val mapHandleAtAttract = mutableListOf<Int>()
    }

    private fun run(
        o: BootOptions = BootOptions(biosTicks = 4),
        hostMouse: Boolean = true,
        strategic: StrategicAssets = StrategicAssets.Missing,
    ): Run {
        val ds = SyntheticBoot.ds().also { MainStartup.apply(it, o) }
        val m = GameMachine(ds, SyntheticBoot.assets(), strategic = strategic).apply { mouse.hostPresent = hostMouse }
        val r = Run(m)
        m.start {
            r.outcome = bootInit(m) {
                r.attractAt += m.ticks
                assertTrue(m.soundOn, "Ctrl+S works from the title on")
                r.mapHandleAtAttract += m.ds.u16(0x0254)
                assertContentEquals(SyntheticBoot.assets().cmap.map { it.toInt() and 0x3F }, (0 until 250).flatMap { m.display.dac.get(it).toList() })
            }
        }
        r.fontAtQuestion = (0 until 10).map { ds.u8(0x9B56 + it) }
        r.dacAtQuestion = m.display.dac.get(7)
        return r
    }

    private fun Run.enter() { m.post(GameAction.Confirm); m.tick() }

    @Test
    fun fontCopiedAndBiosDacBeforeQuestion() {
        val r = run()
        assertNull(r.outcome)
        assertEquals((0 until 10).map { r.m.ds.u8(SyntheticBoot.FONT0_DS + it) }, r.fontAtQuestion)
        assertEquals(VgaDac.biosDefault().get(7), r.dacAtQuestion)
        assertEquals(42 to 42, r.m.display.dac.get(7).let { it.first to it.third })
        assertEquals(r.m.display.screen, r.m.display.target)
    }

    @Test
    fun initAfterQuestion() {
        val r = run()
        r.enter()
        assertEquals(BootOutcome.EnterStrategicMap, r.outcome)
        assertEquals(listOf(1L), r.attractAt)
        val ds = r.m.ds
        assertEquals(0x3E2E, ds.u16(0x3E40))
        assertEquals(0xFFFF, ds.u16(0xBA))
        assertEquals(listOf(0x74, 0x1A, 0x10C), listOf(ds.u16(0x6344), ds.u16(0x6346), ds.u16(0x6348)))
        assertEquals('m'.code, ds.u8(0x636C))
        assertEquals(0, ds.u16(0x9AFA))
        assertContentEquals(ds.bytes.copyOfRange(0x9AB6, 0x9AB6 + 4), ds.bytes.copyOfRange(0xC1DA, 0xC1DA + 4))
        assertContentEquals(ds.bytes.copyOfRange(0x9AB6 + 6, 0x9AB6 + 18), ds.bytes.copyOfRange(0xC1DA + 6, 0xC1DA + 18))
        assertEquals(0, ds.u16(0xC1DC))
        assertEquals(listOf(0, 0x18, 0x10), listOf(ds.u16(0xA692), ds.u16(0xA696), ds.u16(0xA698)))
        assertEquals(160 to 100, ds.u16(0xB6) to ds.u16(0xB8))
        assertEquals(0, ds.u16(0x686))
        // Screen cleared after the question (colour 0).
        assertTrue(r.m.display.screen.pixels.all { it.toInt() == 0 })
        assertEquals(11, ds.u8(0x110E + 36 + 9))
    }

    /** docs/quirks.md Q-AUDIO-06: `017f:5E86`, and `3EEA` from the detection at `ov1:B0FB`. */
    @Test
    fun Q_AUDIO_06_soundIsOnAfterTheQuestion() {
        val r = run()
        val ds = r.m.ds
        ds.w8(0x3EE9, 0)
        ds.w8(0x3EEA, 0x11)
        ds.w8(0x3EEB, 0x77)
        ds.w16(0x3EEC, 0)
        assertFalse(r.m.soundOn)
        r.enter()
        assertEquals(listOf(0xFF, 0x12, 0x77), (0x3EE9..0x3EEB).map(ds::u8))
        assertEquals(0xFFFF, ds.u16(0x3EEC))
        assertTrue(r.m.soundOn)
    }

    @Test
    fun ctrlSTurnsItOff() {
        val r = run()
        r.enter()
        assertTrue(r.m.soundOn)
        r.m.post(GameAction.ToggleSound)
        r.m.tick()
        assertFalse(r.m.soundOn)
        assertEquals(0, r.m.ds.u8(GameMachine.SOUND_ON_DS))
        r.m.post(GameAction.ToggleSound)
        r.m.tick()
        assertTrue(r.m.soundOn)
    }

    /** ov1:B18A loads archive 5 (MAP) into slot 0 after attract, just before ov1:B397(3..5). */
    @Test
    fun mapCachedAfterAttract() {
        val r = run(strategic = object : StrategicAssets {
            override val mapCbm = PictureCacheTest.CBM_2X1
            override val newGame: ByteArray get() = error("unused")
        })
        r.enter()
        assertEquals(BootOutcome.EnterStrategicMap, r.outcome)
        assertEquals(listOf(0), r.mapHandleAtAttract)
        assertEquals(0xFFFF, r.m.ds.u16(0x0254))
    }

    @Test
    fun pointerSpriteSetFromC0E2() {
        val r = run()
        r.m.ds.w16(0xC0E2, 0xBEEF)
        r.enter()
        assertEquals(0xBEEF, r.m.ds.u16(0x684))
        r.m.cursor.show()
        assertTrue(r.m.display.screen.pixels.any { it.toInt() != 0 })
    }

    @Test
    fun noMouseOptionSkipsDetection() {
        val r = run(BootOptions(biosTicks = 4, noMouse = true))
        val before = r.m.ds.u16(0x3E40)
        r.enter()
        assertEquals(0, r.m.ds.u16(0xBA))
        assertEquals(before, r.m.ds.u16(0x3E40))
    }

    @Test
    fun noDriverClearsMouseWord() {
        val r = run(hostMouse = false)
        val before = r.m.ds.u16(0x3E40)
        r.enter()
        assertEquals(0, r.m.ds.u16(0xBA))
        assertEquals(before, r.m.ds.u16(0x3E40))
    }
}
