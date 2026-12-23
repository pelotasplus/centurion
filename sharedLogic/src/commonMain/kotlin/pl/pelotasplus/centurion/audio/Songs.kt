package pl.pelotasplus.centurion.audio

/** [id] is the number `017f:5D29` takes; the data is block [name]`.LZW` of [archive]. */
data class Song(val id: Int, val name: String, val archive: String)

/** The driver's tick: the timer runs with a divisor of 16383, 72.83 Hz. */
const val TICK_SECONDS = 16383.0 / 1193182

val SONGS: List<Song> = listOf(
    Song(0, "CN1", "CENT"),
    Song(1, "CN2", "MMAP"),
    Song(2, "CN3A", "MRACE"),
    Song(3, "CN3B", "MRACE"),
    Song(4, "CN4A", "MGLAD"),
    Song(5, "CN4B", "MGLAD"),
    Song(6, "CN4C", "MGLAD"),
    Song(7, "CN4D", "MGLAD"),
    Song(8, "CN6", "MNEGO"),
    Song(9, "CN7A", "BATL"),
    Song(10, "CN7B", "BATL"),
    Song(11, "CN8A", "BATL"),
    Song(12, "CN8B", "BATL"),
    Song(13, "CN9A", "MNAVAL"),
    Song(14, "CN9B", "MNAVAL"),
    Song(15, "CN9C", "MNAVAL"),
    Song(16, "CN9D", "MNAVAL"),
)

const val MUSIC_RATE = 48_000

/** A track at [MUSIC_RATE], mono. It plays from 0 to its end, then again and again from [loopStart]; null: once. */
class Pcm(val samples: ShortArray, val loopStart: Int?)

/** WAV files with a 44-byte header: [MUSIC_RATE], mono, 16-bit. */
object Wav {
    private const val HEADER = 44

    /** The length of a file with [frames] samples. */
    fun sizeOf(frames: Int): Long = HEADER + 2L * frames

    fun write(samples: ShortArray): ByteArray {
        val bytes = header(samples.size).copyOf(HEADER + 2 * samples.size)
        for (i in samples.indices) bytes.number(HEADER + 2 * i, samples[i].toInt(), 2)
        return bytes
    }

    /** Null for any other format, and for a file cut short or too long. */
    fun read(bytes: ByteArray): ShortArray? {
        val length = bytes.size - HEADER
        if (length < 0 || length % 2 != 0) return null
        if (!bytes.copyOf(HEADER).contentEquals(header(length / 2))) return null
        return ShortArray(length / 2) { i ->
            val at = HEADER + 2 * i
            ((bytes[at].toInt() and 0xFF) or (bytes[at + 1].toInt() shl 8)).toShort()
        }
    }

    private fun header(samples: Int) = ByteArray(HEADER).apply {
        text(0, "RIFF")
        number(4, HEADER - 8 + 2 * samples, 4)
        text(8, "WAVEfmt ")
        number(16, 16, 4) // length of the format block
        number(20, 1, 2) // PCM
        number(22, 1, 2) // channels
        number(24, MUSIC_RATE, 4)
        number(28, 2 * MUSIC_RATE, 4) // bytes a second
        number(32, 2, 2) // bytes a frame
        number(34, 16, 2) // bits a sample
        text(36, "data")
        number(40, 2 * samples, 4)
    }

    private fun ByteArray.text(at: Int, text: String) = text.forEachIndexed { i, c -> this[at + i] = c.code.toByte() }

    private fun ByteArray.number(at: Int, value: Int, bytes: Int) =
        repeat(bytes) { this[at + it] = (value shr (8 * it)).toByte() }
}

/** [song] is a [Song.id], [file] a plain name in the music folder, [loopStart] null for a song that ends. */
data class TrackInfo(val song: Int, val file: String, val frames: Int, val loopStart: Int?)

/** The list of prepared songs. It is written last: without it the music folder is not complete. */
class MusicManifest(val tracks: List<TrackInfo>) {
    fun format(): String = buildString {
        append(HEAD).append('\n')
        for (t in tracks) append("song ${t.song} ${t.file} ${t.frames} ${t.loopStart ?: NO_LOOP}\n")
    }

    companion object {
        const val FILE = "music.txt"
        const val VERSION = 1

        private const val HEAD = "centurion-music $VERSION"
        private const val NO_LOOP = "-"
        private val FILE_NAME = Regex("[A-Za-z0-9_-][A-Za-z0-9_.-]*")

        /** Null unless [text] is of this [VERSION] and names each song once. The tracks are in song order. */
        fun parse(text: String): MusicManifest? {
            // One line more than there should be is enough to see that there are too many.
            val lines = text.removeSuffix("\n").removeSuffix("\r").lineSequence().take(SONGS.size + 2).toList()
            if (lines.size != SONGS.size + 1 || lines[0] != HEAD) return null
            val tracks = lines.drop(1).map { parseTrack(it) ?: return null }.sortedBy { it.song }
            return if (tracks.map { it.song } == SONGS.map { it.id }) MusicManifest(tracks) else null
        }

        private fun parseTrack(line: String): TrackInfo? {
            val words = line.split(' ', limit = 6)
            if (words.size != 5 || words[0] != "song") return null
            val song = words[1].toIntOrNull() ?: return null
            val file = words[2].takeIf(FILE_NAME::matches) ?: return null
            val frames = words[3].toIntOrNull()?.takeIf { it > 0 } ?: return null
            if (words[4] == NO_LOOP) return TrackInfo(song, file, frames, null)
            val loopStart = words[4].toIntOrNull()?.takeIf { it in 0 until frames } ?: return null
            return TrackInfo(song, file, frames, loopStart)
        }
    }
}
