package pl.pelotasplus.centurion.audio

import pl.pelotasplus.centurion.audio.SyntheticAdLib.UNUSED
import pl.pelotasplus.centurion.audio.SyntheticAdLib.song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Invented driver tables and songs. Program 1 is instrument 6: level 56, one semitone down. Program 2 is 7: level 57, no transpose. */
class AdLibDriverTest {
    @Test
    fun resetComesFirst() {
        val writes = driverWrites(SyntheticAdLib.blob, song(listOf(3), 0xFC, 0x81), ticks = 0)
        val expected = listOf(OplWrite(0, 0x01, 0x20), OplWrite(0, 0x04, 0xE0)) +
            SyntheticAdLib.resetList.reversed().map { OplWrite(0, it, 0) } +
            SyntheticAdLib.levels.reversed().map { OplWrite(0, it, 0x3F) }
        assertEquals(121, expected.size)
        assertEquals(expected, writes)
    }

    @Test
    fun drumVoicesAreLoadedAfterTheReset() {
        val writes = driverWrites(SyntheticAdLib.blob, song(List(5) { UNUSED } + listOf(9, 9), 0xFC, 0x81), ticks = 0)
        assertEquals(load(0, voice = 5, instrument = 4) + load(0, voice = 6, instrument = 5), writes.drop(121))
    }

    @Test
    fun aNoteOnSetsLevelPitchAndKey() = assertWrites(
        song(listOf(3), 0xC3, 1, 0, 0x93, 60, 100, 1, 0x93, 60, 0, 1, 0xFC, 0x81),
        ticks = 1,
        // Level 56 - 100 / 4; note 59 is 0F3B.
        load(1, voice = 0, instrument = 6) + writes(1, 0x50 to 0x3D, 0xA0 to 0x3B, 0xB0 to 0x2F),
    )

    @Test
    fun velocityZeroIsANoteOff() {
        val on = writes(1, 0x50 to 0x3D, 0xA0 to 0x3B, 0xB0 to 0x2F)
        val off = writes(2, 0xA0 to 0x3B, 0xB0 to 0x0F)
        for (event in listOf(intArrayOf(0x93, 60, 0), intArrayOf(0x83, 60, 64))) {
            assertWrites(
                song(listOf(3), 0xC3, 1, 0, 0x93, 60, 100, 1, *event, 1, 0xFC, 0x81),
                ticks = 2,
                load(1, voice = 0, instrument = 6) + on + off,
            )
        }
    }

    @Test
    fun runningStatusRepeatsTheLastEvent() = assertWrites(
        song(listOf(3, 3), 0xC3, 2, 0, 0x93, 60, 100, 1, 61, 80, 1, 60, 0, 1, 0xFC, 0x81),
        ticks = 3,
        load(1, voice = 0, instrument = 7) + load(1, voice = 1, instrument = 7) +
            writes(1, 0x50 to 0x3E, 0xA0 to 0x3C, 0xB0 to 0x33) +
            writes(2, 0x51 to 0x43, 0xA1 to 0x3D, 0xB1 to 0x37) +
            writes(3, 0xA0 to 0x3C, 0xB0 to 0x13),
    )

    /** `An`, `Bn`, `Dn`, `Fn` have two data bytes; a bend after them does not end the skipping. */
    @Test
    fun runningBytesOfAnIgnoredEventArePassedOver() = assertWrites(
        song(
            listOf(3),
            0xC3, 2, 0, 0x93, 60, 100, 1,
            0xB3, 7, 100, 0, 8, 100, 0, 0xE3, 0, 0x20, 0, 0, 0x10, 1,
            0xFC, 0x81,
        ),
        ticks = 2,
        load(1, voice = 0, instrument = 7) +
            writes(1, 0x50 to 0x3E, 0xA0 to 0x3C, 0xB0 to 0x33) +
            writes(2, 0xA0 to 0x9E, 0xB0 to 0x31),
    )

    /** Every bend starts from the note, 133C, not from the last bend. Too high a pitch runs into the block. */
    @Test
    fun bendKeepsTheBlock() = assertWrites(
        song(listOf(3), 0xC3, 2, 0, 0x93, 60, 100, 1, 0xE3, 0, 0x20, 1, 0xE3, 0, 0x40, 1, 0xE3, 0, 0x60, 1, 0xFC, 0x81),
        ticks = 4,
        load(1, voice = 0, instrument = 7) +
            writes(1, 0x50 to 0x3E, 0xA0 to 0x3C, 0xB0 to 0x33) +
            writes(2, 0xA0 to 0x9E, 0xB0 to 0x31) +
            writes(3, 0xA0 to 0x3C, 0xB0 to 0x33) +
            writes(4, 0xA0 to 0xDA, 0xB0 to 0x34),
    )

    @Test
    fun aFullChannelStealsTheOldestVoice() = assertWrites(
        song(listOf(3, 3), 0xC3, 2, 0, 0x93, 60, 100, 1, 61, 100, 1, 62, 100, 1, 63, 100, 1, 0xFC, 0x81),
        ticks = 4,
        load(1, voice = 0, instrument = 7) + load(1, voice = 1, instrument = 7) +
            writes(1, 0x50 to 0x3E, 0xA0 to 0x3C, 0xB0 to 0x33) +
            writes(2, 0x51 to 0x3E, 0xA1 to 0x3D, 0xB1 to 0x37) +
            writes(3, 0xA0 to 0, 0xB0 to 0, 0x50 to 0x3E, 0xA0 to 0x3E, 0xB0 to 0x3B) +
            // The stolen voice is now the younger one.
            writes(4, 0xA1 to 0, 0xB1 to 0, 0x51 to 0x3E, 0xA1 to 0x3F, 0xB1 to 0x3F),
    )

    @Test
    fun aNoteTooManyInOneTickIsDropped() = assertWrites(
        song(listOf(3), 0xC3, 2, 0, 0x93, 60, 100, 0, 61, 100, 1, 0xFC, 0x81),
        ticks = 1,
        load(1, voice = 0, instrument = 7) + writes(1, 0x50 to 0x3E, 0xA0 to 0x3C, 0xB0 to 0x33),
    )

    /** A drum has its own pitch. Only the note off transposes it, and a program change does nothing. */
    @Test
    fun aDrumPicksItsVoiceByNote() = assertWrites(
        song(
            List(5) { UNUSED } + listOf(9, 9, 9, 9),
            0xC9, 1, 0, 0x99, 52, 100, 1, 0x99, 54, 100, 1, 0x89, 52, 0, 1, 0xFC, 0x81,
        ),
        ticks = 3,
        // Voice 7, instrument 6: level 56, pitch 30 is 1B1E, pitch 29 is 171D.
        writes(1, 0x57 to 0x3D, 0xA7 to 0x1E, 0xB7 to 0x3B) + writes(3, 0xA7 to 0x1D, 0xB7 to 0x17),
    )

    /** The word of note 126 is 2B34: its key bit keeps the note on after the note off. */
    @Test
    fun Q_AUDIO_01_aNoteOutOfRangeReadsTheBytesBehindTheTable() = assertWrites(
        song(listOf(3), 0xC3, 2, 0, 0x93, 126, 100, 1, 0x93, 126, 0, 1, 0xFC, 0x81),
        ticks = 2,
        load(1, voice = 0, instrument = 7) +
            writes(1, 0x50 to 0x3E, 0xA0 to 0x34, 0xB0 to 0x2B) +
            writes(2, 0xA0 to 0x34, 0xB0 to 0x2B),
    )

    @Test
    fun theEndMarkAndTheRestartShareATick() {
        val song = song(listOf(3), 0x93, 60, 0x64, 1, 0x93, 60, 0, 1, 0xFC, 0x80)
        val length = songLength(song)
        assertEquals(SongLength(3, loops = true), length)
        assertEquals(2, length.loopTicks)
        assertEquals(6, streamTicks(length))

        val byTick = play(song, ticks = 6).groupBy({ it.tick }, { it.reg to it.value })
        assertEquals((1..6).toSet(), byTick.keys)
        for (tick in 1..4) assertEquals(byTick[tick], byTick[tick + 2])
    }

    @Test
    fun aSongThatEndsWritesNoKeyOff() {
        val song = song(listOf(3), 0xC3, 2, 0, 0x93, 60, 100, 3, 0xFC, 0x81)
        val length = songLength(song)
        assertEquals(SongLength(4, loops = false), length)
        assertEquals(64, streamTicks(length))
        assertWrites(
            song,
            ticks = 64,
            load(1, voice = 0, instrument = 7) + writes(1, 0x50 to 0x3E, 0xA0 to 0x3C, 0xB0 to 0x33),
        )
    }

    private fun assertWrites(song: ByteArray, ticks: Int, expected: List<OplWrite>) =
        assertEquals(expected, play(song, ticks))

    /** The writes of the ticks, without those of `play`. */
    private fun play(song: ByteArray, ticks: Int): List<OplWrite> =
        driverWrites(SyntheticAdLib.blob, song, ticks).filter { it.tick > 0 }

    private fun writes(tick: Int, vararg registers: Pair<Int, Int>) = registers.map { (reg, value) -> OplWrite(tick, reg, value) }

    private fun load(tick: Int, voice: Int, instrument: Int): List<OplWrite> {
        val data = SyntheticAdLib.instrument(instrument)
        val op1 = SyntheticAdLib.op1[voice]
        val op2 = SyntheticAdLib.op2[voice]
        return writes(
            tick,
            0x20 + op1 to data[0], 0x40 + op1 to data[1], 0x60 + op1 to data[2], 0x80 + op1 to data[3],
            0x20 + op2 to data[4], 0x40 + op2 to data[5], 0x60 + op2 to data[6], 0x80 + op2 to data[7],
            0xC0 + voice to data[8], 0xE0 + op1 to data[10], 0xE0 + op2 to data[11],
        )
    }

    @Test
    fun onlyASongThatEndsStopsPlaying() {
        for ((mark, playing) in listOf(0x80 to true, 0x81 to false)) {
            val driver = AdLibDriver(SyntheticAdLib.blob) { _, _ -> }
            driver.play(song(listOf(3), 0x93, 60, 100, 2, 0xFC, mark))
            repeat(2) { driver.tick() }
            assertTrue(driver.playing)
            driver.tick()
            assertEquals(playing, driver.playing)
        }
    }
}
