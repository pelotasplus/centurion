package pl.pelotasplus.centurion.audioprep

/** [ticks] from the start to the tick that reads the end mark. */
data class SongLength(val ticks: Int, val loops: Boolean) {
    /** The end mark and the restart share a tick. */
    val loopTicks: Int get() = ticks - 1
}

fun songLength(song: ByteArray): SongLength {
    var end: Boolean? = null
    val stream = SongStream(object : SongEvents {
        override fun end(loops: Boolean) {
            end = end ?: loops
        }
    })
    stream.start(song)
    var ticks = 0
    while (true) {
        stream.tick()
        ticks++
        end?.let { return SongLength(ticks, it) }
    }
}

/** Ticks to render: a loop twice, else the song and 60 ticks for the last notes to fade. */
fun streamTicks(l: SongLength): Int = if (l.loops) 2 * l.loopTicks + 2 else l.ticks + 60

/**
 * The game's AdLib driver (`ADLIB.LZW`, `+` offsets are in it): turns a song into register writes.
 * [blob] is the unpacked file; the code uses only its tables. Mute and stop are left out.
 * As in the original, instruments stay loaded from one song to the next.
 */
class AdLibDriver(private val blob: ByteArray) {
    private class Voice(
        val number: Int,
        val op1: Int,
        val op2: Int,
        val drumNote: Int,
        val drumPitch: Int,
        val drumInstrument: Int,
    ) {
        var channel = 0 // +35C
        var active = false // +365
        var note = 0 // +36E
        var transpose = 0 // +377
        var level = 0 // +39B, register 40 of operator 2
        var lastA0 = 0 // +3A4
        var lastB0 = 0 // +3AD
        var age = 0 // +3B6
    }

    private val voices = List(VOICES) { v ->
        Voice(
            v,
            op1 = blob.u8(OP1 + v),
            op2 = blob.u8(OP2 + v),
            drumNote = blob.u8(DRUM_NOTES + v),
            drumPitch = blob.u8(DRUM_PITCHES + v),
            drumInstrument = blob.u8(DRUM_INSTRUMENTS + v),
        )
    }
    private val stream = SongStream(Events())
    private var playing = false
    private var tick = 0
    private var log = mutableListOf<OplWrite>()

    /** Since the last [play], in order. */
    val writes: List<OplWrite> get() = log

    /** Resets the chip and starts [song]; its writes are at tick 0. */
    fun play(song: ByteArray) {
        log = mutableListOf()
        tick = 0
        stream.start(song)
        reset()
        for (voice in voices) {
            voice.channel = song.u8(SONG_CHANNELS + voice.number)
            voice.active = false
            voice.note = 0
            voice.age = 0
        }
        for (voice in voices) if (voice.channel == DRUM_CHANNEL) load(voice, voice.drumInstrument)
        playing = true
    }

    /** The timer's call; the first one after [play] is tick 1. */
    fun tick() {
        tick++
        if (!playing) return
        for (voice in voices) if (voice.active) voice.age = (voice.age + 1) and 0xFFFF
        stream.tick()
    }

    private inner class Events : SongEvents {
        override fun program(channel: Int, program: Int) {
            if (channel == DRUM_CHANNEL) return
            for (voice in voicesOf(channel)) load(voice, blob.u8(PROGRAMS + program))
        }

        override fun noteOn(channel: Int, note: Int, velocity: Int) {
            if (channel == DRUM_CHANNEL) {
                val voice = voicesOf(channel).firstOrNull { it.drumNote == note } ?: return
                strike(voice, note, voice.drumPitch, velocity)
            } else {
                val voice = freeVoice(channel) ?: return
                strike(voice, note, note + voice.transpose, velocity)
            }
        }

        /** Finds the voice by its note, sounding or not. Unlike a drum's note on, its note off is transposed. */
        override fun noteOff(channel: Int, note: Int) {
            val voice = voicesOf(channel).firstOrNull { it.note == note } ?: return
            voice.active = false
            val pitch = if (channel == DRUM_CHANNEL) voice.drumPitch else note
            writePitch(voice, pitchWord(pitch + voice.transpose))
            voice.note = 0
            voice.age = 0
        }

        /** Bends from the note's own pitch, not from the last bend. The high byte is not masked: it can reach the block. */
        override fun bend(channel: Int, value: Int) {
            for (voice in voicesOf(channel)) {
                if (!voice.active) continue
                val fnum = voice.lastA0 or ((voice.lastB0 and 3) shl 8)
                val bent = (fnum * value) shr 13
                write(0xA0 + voice.number, bent and 0xFF)
                write(0xB0 + voice.number, (voice.lastB0 and 0xFC) or (bent shr 8))
            }
        }

        /** No key off: the last notes fade by themselves. */
        override fun end(loops: Boolean) {
            if (!loops) playing = false
        }
    }

    private fun voicesOf(channel: Int) = voices.filter { it.channel == channel }

    /** The first idle voice, else the oldest one, silenced; null if all were struck in this tick. */
    private fun freeVoice(channel: Int): Voice? {
        val candidates = voicesOf(channel)
        candidates.firstOrNull { !it.active }?.let { return it }
        val oldest = candidates.maxByOrNull { it.age }?.takeIf { it.age > 0 } ?: return null
        write(0xA0 + oldest.number, 0)
        write(0xB0 + oldest.number, 0)
        oldest.age = 0
        return oldest
    }

    private fun strike(voice: Voice, note: Int, pitch: Int, velocity: Int) {
        voice.active = true
        voice.note = note
        // Not clamped: a loud note can borrow from the scaling bits.
        write(0x40 + voice.op2, (voice.level - velocity / 4) and 0xFF)
        writePitch(voice, pitchWord(pitch) or KEY_ON)
    }

    private fun writePitch(voice: Voice, word: Int) {
        voice.lastA0 = word and 0xFF
        voice.lastB0 = word shr 8
        write(0xA0 + voice.number, voice.lastA0)
        write(0xB0 + voice.number, voice.lastB0)
    }

    /** Block and frequency number. 96..127 read the bytes behind the table, some with the key bit set (`Q-AUDIO-01`). */
    private fun pitchWord(index: Int) = blob.u16(PITCHES + 2 * (index and 0x7F))

    private fun reset() {
        write(0x01, 0x20)
        write(0x04, 0xE0)
        for (i in RESET_COUNT - 1 downTo 0) write(blob.u8(RESET_LIST + i), 0)
        for (i in LEVEL_COUNT - 1 downTo 0) write(blob.u8(LEVELS + i), 0x3F)
    }

    /** Twelve bytes: 20, 40, 60, 80 of operator 1, then of 2; C0; transpose; E0 of both. */
    private fun load(voice: Voice, instrument: Int) {
        val at = blob.u16(INSTRUMENTS + 2 * instrument)
        for (i in 0 until 4) write(0x20 * (i + 1) + voice.op1, blob.u8(at + i))
        for (i in 0 until 4) write(0x20 * (i + 1) + voice.op2, blob.u8(at + 4 + i))
        voice.level = blob.u8(at + 5)
        write(0xC0 + voice.number, blob.u8(at + 8))
        voice.transpose = blob[at + 9].toInt()
        write(0xE0 + voice.op1, blob.u8(at + 10))
        write(0xE0 + voice.op2, blob.u8(at + 11))
    }

    private fun write(reg: Int, value: Int) {
        log += OplWrite(tick, reg, value)
    }

    private companion object {
        const val VOICES = 9
        const val DRUM_CHANNEL = 9
        const val KEY_ON = 0x2000

        /** In the song: the channel of each voice. */
        const val SONG_CHANNELS = 0x22

        // Tables of the driver.
        const val PITCHES = 0x014 // 96 words
        const val RESET_LIST = 0x0D6
        const val RESET_COUNT = 101
        const val LEVELS = 0x13B
        const val LEVEL_COUNT = 18
        const val PROGRAMS = 0x14F
        const val INSTRUMENTS = 0x167
        const val OP1 = 0x34A
        const val OP2 = 0x353
        const val DRUM_NOTES = 0x380
        const val DRUM_PITCHES = 0x389
        const val DRUM_INSTRUMENTS = 0x392
    }
}
