package pl.pelotasplus.centurion.audioprep

/** A driver file and songs with invented values, at the offsets the real driver uses. */
object SyntheticAdLib {
    /** No event of a test uses this channel. */
    const val UNUSED = 15

    /** Beyond the 96 notes: the driver reads this from the reset list. */
    const val WORD_126 = 0x2B34

    val resetList = List(101) { i ->
        when (i) {
            58 -> WORD_126 and 0xFF
            59 -> WORD_126 shr 8
            else -> 0x80 + i
        }
    }
    val levels = List(18) { 0x60 + it }

    val op1 = List(9) { it }
    val op2 = List(9) { 0x10 + it }

    val drumNotes = listOf(0, 0, 0, 0, 0, 50, 51, 52, 53)
    val drumPitches = listOf(0, 0, 0, 0, 0, 10, 20, 30, 40)
    val drumInstruments = listOf(0, 0, 0, 0, 0, 4, 5, 6, 7)

    fun pitch(index: Int): Int = (index % 8 shl 10) or (0x300 + index)

    fun instrumentOf(program: Int): Int = (program + 5) % 24

    /** -2..2 semitones. */
    fun transposeOf(instrument: Int): Int = instrument % 5 - 2

    /** 20, 40, 60, 80 of both operators, C0, transpose, E0 of both operators. */
    fun instrument(number: Int): List<Int> =
        List(12) { if (it == 9) transposeOf(number) and 0xFF else it * 16 + number }

    val blob: ByteArray = ByteArray(0x3E0).apply {
        for (i in 0 until 96) word(0x014 + 2 * i, pitch(i))
        bytes(0x0D6, resetList)
        bytes(0x13B, levels)
        bytes(0x14F, List(24, ::instrumentOf))
        for (i in 0 until 24) {
            // Last instrument first: the pointers matter.
            val at = 0x197 + 12 * (23 - i)
            word(0x167 + 2 * i, at)
            bytes(at, instrument(i))
        }
        bytes(0x34A, op1)
        bytes(0x353, op2)
        bytes(0x380, drumNotes)
        bytes(0x389, drumPitches)
        bytes(0x392, drumInstruments)
    }

    /** [channels] of the voices from 0 on; the other voices get [UNUSED]. */
    fun song(channels: List<Int>, vararg stream: Int): ByteArray {
        val song = ByteArray(0x7F + stream.size)
        song.word(0, 0x7F)
        song.bytes(0x22, List(9) { channels.getOrElse(it) { UNUSED } })
        song.bytes(0x7F, stream.toList())
        return song
    }

    private fun ByteArray.bytes(at: Int, values: List<Int>) =
        values.forEachIndexed { i, value -> this[at + i] = value.toByte() }

    private fun ByteArray.word(at: Int, value: Int) = bytes(at, listOf(value and 0xFF, value shr 8))
}
