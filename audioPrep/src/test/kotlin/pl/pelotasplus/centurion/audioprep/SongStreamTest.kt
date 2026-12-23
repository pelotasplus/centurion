package pl.pelotasplus.centurion.audioprep

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.archive.BlockCodec
import pl.pelotasplus.centurion.audio.SONGS
import pl.pelotasplus.centurion.util.findCaseInsensitive
import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The game's songs against `music.py`, a model checked against the original driver, and against ymfm.
 * Needs `CENTURION_DATA_DIR`; the repo holds only the hashes.
 */
class SongStreamTest {
    @Test
    fun streamsMatchTheModel() {
        val data = gameMusicOrSkip() ?: return
        assertAll(SONGS.map { "song%02d".format(it.id) }) { i, expected ->
            val song = data.songs[i]
            val ticks = streamTicks(songLength(song))
            assertEquals(expected.ticks, ticks)
            assertStream(expected, stream(data.driver, song, ticks))
        }
    }

    @Test
    fun rawSamplesMatchTheReference() {
        val data = gameMusicOrSkip() ?: return
        assertAll(SONGS.map { "song%02d".format(it.id) }) { i, expected ->
            assertSamples(expected, stream(data.driver, data.songs[i], expected.ticks))
        }
    }

    @Test
    fun lengthsMatchTheTable() {
        val data = gameMusicOrSkip() ?: return
        val ends = setOf(0, 2, 4, 9, 11)
        val ticks = listOf(6801, 1352, 761, 1592, 468, 2331, 1487, 1554, 1741, 292, 1451, 388, 1676, 1162, 871, 697, 581)
        assertEquals(ticks.mapIndexed { i, t -> SongLength(t, loops = i !in ends) }, data.songs.map(::songLength))
    }

    @Test
    fun syntheticSongsMatchTheModel() {
        val data = gameMusicOrSkip() ?: return
        assertAll(listOf("synthetic0", "synthetic1")) { variant, expected ->
            val writes = stream(data.driver, synthetic(data.songs[1], variant), expected.ticks)
            assertStream(expected, writes)
            assertSamples(expected, writes)
        }
    }

    private class GameMusic(val driver: ByteArray, val songs: List<ByteArray>)

    private class Reference(val ticks: Int, val writes: Int, val samples: Int, val stream: String, val pcm: String)

    private fun gameMusicOrSkip(): GameMusic? {
        val path = System.getenv("CENTURION_DATA_DIR")
        if (path.isNullOrBlank()) {
            println("SKIPPED: CENTURION_DATA_DIR not set")
            return null
        }
        val dir = File(path)
        val names = checkNotNull(dir.list()) { "not a directory: $dir" }.toList()
        fun read(name: String) = File(dir, checkNotNull(findCaseInsensitive(names, name)) { "$name not in $dir" }).readBytes()
        val archives = (SONGS.map { it.archive } + "CENT").distinct()
            .associateWith { Archive.parse(read("$it.DIR"), read("$it.DAT")) }
        fun block(archive: String, name: String) = BlockCodec.decodePacked(archives.getValue(archive).stored("$name.LZW"))
        return GameMusic(block("CENT", "ADLIB"), SONGS.map { block(it.archive, it.name) })
    }

    private fun stream(driver: ByteArray, song: ByteArray, ticks: Int): List<OplWrite> =
        AdLibDriver(driver).run {
            play(song)
            repeat(ticks) { tick() }
            writes
        }

    /** Runs [check] for all [names] in parallel; one failure does not hide the others. */
    private fun assertAll(names: List<String>, check: (Int, Reference) -> Unit) {
        val failures = names.indices.toList().parallelStream()
            .map { i -> runCatching { check(i, references.getValue(names[i])) }.exceptionOrNull()?.let { "${names[i]}: $it" } }
            .toList().filterNotNull()
        assertEquals(emptyList(), failures)
    }

    private fun assertStream(expected: Reference, writes: List<OplWrite>) {
        assertEquals(expected.writes, writes.size, "writes")
        assertEquals(expected.stream, sha256(writes.joinToString("") { "${it.tick} ${it.reg} ${it.value}\n" }.toByteArray()), "stream")
    }

    private fun assertSamples(expected: Reference, writes: List<OplWrite>) {
        val samples = renderRaw(writes, expected.ticks)
        assertEquals(expected.samples, samples.size, "samples")
        assertEquals(expected.pcm, sha256(samples), "pcm")
    }

    /** Three lines each: `name ticks n writes n samples n`, `stream sha256`, `pcm sha256`. */
    private val references: Map<String, Reference> by lazy {
        checkNotNull(javaClass.getResource("/render-hashes.txt")).readText().trim().lines().chunked(3)
            .associate { (counts, stream, pcm) ->
                val words = counts.split(" ")
                words[0] to Reference(
                    ticks = words[2].toInt(), writes = words[4].toInt(), samples = words[6].toInt(),
                    stream = stream.trim().removePrefix("stream "), pcm = pcm.trim().removePrefix("pcm").trim(),
                )
            }
    }

    /**
     * `synthetic("adlib", variant)` of `music.py`: what no shipped song does. Running status, `8n`, bends, all
     * drums, ignored events, stolen voices, notes at both ends of the range. Variant 0 loops, 1 ends.
     */
    private fun synthetic(cn2: ByteArray, variant: Int): ByteArray {
        val header = cn2.copyOf(0x7F)
        listOf(3, 3, 3, 3, 4, 9, 9, 9, 9).forEachIndexed { voice, channel -> header[0x22 + voice] = channel.toByte() }
        val first = variant == 0
        val v = if (first) 0x7F else 0x21
        val b1 = if (first) 0x50 else 0x7F
        val b2 = if (first) 0x30 else 0x01
        val stream = intArrayOf(
            0xC3, 0x05, 0x00, 0xC9, 0x03, 0x00, 0xC4, 0x07 + variant, 0x00,
            0x93, 0x43, 0x60, 0x01, 0xE3, 0x7F, 0x7F, 0x01, 0xE3, 0x00, 0x40, 0x01,
            0x93, 0x43, 0x00, 0x01,
            0x93, 0x3C, 0x64, 0x02, 0x3E, v, 0x01, 0x40, 0x00, 0x01,
            0xE3, 0x00, b1, 0x01, 0xE3, 0x10, b2, 0x01, 0x20, 0x40, 0x01,
            0xE3, 0x00, 0x40, 0x01, 0x83, 0x3C, 0x00, 0x01,
            0x99, 0x24, 0x7F, 0x01, 0x99, 0x2A, v, 0x01, 0x99, 0x26, 0x50, 0x01,
            0x99, 0x36, 0x50, 0x03, 0x89, 0x24, 0x00, 0x01, 0x99, 0x2A, 0x00, 0x02,
            0x99, 0x24, 0x40, 0x05,
            0xA3, 0x3C, 0x40, 0x01, 0xB3, 0x07, 0x64, 0x01, 0x50, 0x60, 0x01,
            0x93, 0x45, 0x50, 0x00, 0xE3, 0x00, 0x48, 0x01, 0x30, 0x48, 0x01,
            0xB3, 0x07, 0x60, 0x00, 0xE3, 0x00, 0x48, 0x01, 0x30, 0x48, 0x01,
            0xC3, 0x02, 0x00, 0x06, 0x01, 0x93, 0x47, 0x50, 0x01,
            0x45, 0x00, 0x01, 0x47, 0x00, 0x02, 0x49, 0x60, 0x03, 0x49, 0x00, 0x01,
            0xD3, 0x40, 0x00, 0x01, 0x41, 0x42, 0x01, 0xF5, 0x01, 0x02, 0x01,
            0x93, 0x30, 0x7F, 0x00, 0x93, 0x34, 0x70, 0x00, 0x93, 0x37, 0x60, 0x00,
            0x93, 0x3B, 0x50, 0x00, 0x93, 0x3E, 0x40, 0x01, 0x93, 0x40, 0x30, 0x01,
            0x93, 0x41, v, 0x03,
            0x94, 0x7F, 0x7F, 0x01, 0x93, 0x7F, v, 0x02, 0x93, 0x00, 0x7F, 0x01,
            0x93, 0x60, 0x50, 0x01, 0x93, 0x61, 0x50, 0x01,
            0x9A, 0x24, 0x7F, 0x01, 0xE3, 0x7F, 0x7F, 0x02, 0xE3, 0x00, 0x01, 0x02,
            0x93, 0x30, 0x00, 0x04, 0x99, 0x26, 0x00, 0x30,
            0xFC, if (first) 0x80 else 0x81,
        )
        return header + ByteArray(stream.size) { stream[it].toByte() }
    }

    /** Over the samples as little-endian 16-bit. */
    private fun sha256(samples: ShortArray): String =
        sha256(ByteArray(samples.size * 2) { i -> (samples[i / 2].toInt() shr (8 * (i % 2))).toByte() })

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
