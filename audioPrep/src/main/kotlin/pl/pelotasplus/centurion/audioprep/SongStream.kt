package pl.pelotasplus.centurion.audioprep

/** What a song asks for. */
internal interface SongEvents {
    fun program(channel: Int, program: Int) {}
    fun noteOn(channel: Int, note: Int, velocity: Int) {}
    fun noteOff(channel: Int, note: Int) {}

    /** 2000h is no bend. */
    fun bend(channel: Int, value: Int) {}
    fun end(loops: Boolean) {}
}

/**
 * The event parser of the AdLib driver. An event is a status, its data and a delay in ticks, much as in
 * MIDI. As in the original, a new song resets nothing here but position and delay.
 */
internal class SongStream(private val events: SongEvents) {
    private var song = ByteArray(0)
    private var position = 0 // +3C8
    private var start = 0 // +3CA
    private var delay = 0
    private var kind = 0
    private var channel = 0

    /** The last event is one the driver ignores: running data is passed over. */
    private var skip = false
    private var twoBytes = false

    fun start(song: ByteArray) {
        this.song = song
        start = song.u16(0)
        position = start
        delay = 0
    }

    /** Reads events up to one with a delay. Not to be called after an end without a loop. */
    fun tick() {
        if (delay > 0) {
            delay--
            return
        }
        while (true) {
            val byte = read()
            if (byte == END) {
                val loops = read() == LOOP
                events.end(loops)
                if (!loops) return
                position = start
                continue
            }
            if (byte >= 0x80) {
                kind = byte and 0xF0
                channel = byte and 0x0F
                event()
            } else if (skip) {
                if (twoBytes) position++
            } else {
                // Running status: this is the first data byte of the last event again.
                position--
                event()
            }
            val wait = read()
            if (wait > 0) {
                delay = wait - 1
                return
            }
        }
    }

    private fun event() {
        // A bend leaves the skip flag as it was.
        if (kind != BEND) skip = false
        twoBytes = kind != PROGRAM
        when (kind) {
            PROGRAM -> events.program(channel, read())
            NOTE_OFF, NOTE_ON -> {
                val note = read()
                val velocity = read()
                if (kind == NOTE_ON && velocity > 0) {
                    events.noteOn(channel, note, velocity)
                } else {
                    events.noteOff(channel, note)
                }
            }
            BEND -> events.bend(channel, read() or (read() shl 7))
            else -> {
                position += 2
                skip = true
            }
        }
    }

    private fun read(): Int = song.u8(position++)

    private companion object {
        const val NOTE_OFF = 0x80
        const val NOTE_ON = 0x90
        const val PROGRAM = 0xC0
        const val BEND = 0xE0
        const val END = 0xFC
        const val LOOP = 0x80
    }
}

internal fun ByteArray.u8(at: Int): Int = this[at].toInt() and 0xFF

internal fun ByteArray.u16(at: Int): Int = u8(at) or (u8(at + 1) shl 8)
