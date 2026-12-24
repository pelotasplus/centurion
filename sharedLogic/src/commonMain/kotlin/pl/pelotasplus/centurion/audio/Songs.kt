package pl.pelotasplus.centurion.audio

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.archive.BlockCodec
import pl.pelotasplus.centurion.data.LoadResult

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

/** The driver and all songs out of the game's files. */
class GameSongs(data: LoadResult.Ready) {
    private val archives = mutableMapOf<String, Archive>()
    private val driver = data.block("CENT", "ADLIB")
    private val songs = SONGS.associate { it.id to data.block(it.archive, it.name) }

    private fun LoadResult.Ready.block(archive: String, name: String): ByteArray {
        val parsed = archives.getOrPut(archive) { Archive.parse(files.getValue("$archive.DIR"), files.getValue("$archive.DAT")) }
        return BlockCodec.decodePacked(parsed.stored("$name.LZW"))
    }

    /** [Song.id] from its beginning; null: there is no such song. With a new driver: in one, instruments stay loaded. */
    fun song(id: Int): MusicSource? = songs[id]?.let { LiveSong(driver, it) }
}
