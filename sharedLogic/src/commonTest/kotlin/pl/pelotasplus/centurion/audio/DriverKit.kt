package pl.pelotasplus.centurion.audio

/** One register write, [tick] driver ticks after the start; those of `play` are at tick 0. */
data class OplWrite(val tick: Int, val reg: Int, val value: Int)

/** What a new driver writes in the first [ticks] ticks of [song]. */
internal fun driverWrites(blob: ByteArray, song: ByteArray, ticks: Int): List<OplWrite> {
    val writes = mutableListOf<OplWrite>()
    var tick = 0
    val driver = AdLibDriver(blob) { reg, value -> writes += OplWrite(tick, reg, value) }
    driver.play(song)
    repeat(ticks) {
        tick++
        driver.tick()
    }
    return writes
}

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

/** The ticks of a reference in `render-hashes.txt`: a loop twice, else the song and 60 ticks for the last notes to fade. */
fun streamTicks(l: SongLength): Int = if (l.loops) 2 * l.loopTicks + 2 else l.ticks + 60
