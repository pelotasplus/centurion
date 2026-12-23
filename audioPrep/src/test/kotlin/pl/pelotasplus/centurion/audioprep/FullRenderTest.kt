package pl.pelotasplus.centurion.audioprep

import pl.pelotasplus.centurion.audio.MusicManifest
import pl.pelotasplus.centurion.audio.SONGS
import pl.pelotasplus.centurion.audio.TrackInfo
import pl.pelotasplus.centurion.audio.Wav
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The command on the game's own data. Needs `CENTURION_DATA_DIR`. */
class FullRenderTest {
    private class Expected(val frames: Int, val loopStart: Int?, val peak: Int)

    private val expected = listOf(
        Expected(4506684, null, 19250),
        Expected(1781452, 891055, 12508),
        Expected(525934, null, 23867),
        Expected(2097803, 1049231, 13289),
        Expected(332828, null, 24655),
        Expected(3071900, 1536280, 21126),
        Expected(1959399, 980029, 25655),
        Expected(2047714, 1024186, 11693),
        Expected(2294204, 1147431, 9947),
        Expected(216832, null, 13326),
        Expected(1911946, 956303, 23471),
        Expected(280102, null, 31187),
        Expected(2208525, 1104592, 26555),
        Expected(1531007, 765833, 8945),
        Expected(1147431, 574045, 15238),
        Expected(918077, 459368, 17354),
        Expected(765174, 382917, 15356),
    )

    @Test
    fun theCommandPreparesAllSongs() {
        val data = System.getenv("CENTURION_DATA_DIR")
        if (data.isNullOrBlank()) {
            println("SKIPPED: CENTURION_DATA_DIR not set")
            return
        }
        withTempDir { root ->
            val out = File(root, "music")
            val said = mutableListOf<String>()
            val errors = mutableListOf<String>()
            val code = run(arrayOf("--data-dir", data, "--out", out.path), File(root, "home"), said::add, errors::add)
            assertEquals(emptyList(), errors)
            assertEquals(0, code)

            val tracks = assertNotNull(MusicManifest.parse(File(out, MusicManifest.FILE).readText())).tracks
            assertEquals(expected.mapIndexed { i, e -> TrackInfo(i, "${SONGS[i].name}.wav", e.frames, e.loopStart) }, tracks)
            for (track in tracks) {
                val samples = assertNotNull(Wav.read(File(out, track.file).readBytes()), track.file)
                assertEquals(track.frames, samples.size, track.file)
                val peak = samples.maxOf { abs(it.toInt()) }
                assertTrue(abs(peak - expected[track.song].peak) <= 3, "${track.file}: peak $peak")
            }

            assertEquals(SONGS.map { it.name }, said.map { it.substringBefore(' ') })
            for (line in said) assertTrue(line.endsWith(" 0 clipped"), line)
            assertEquals(55_194_772, tracks.sumOf { File(out, it.file).length() })
            assertEquals(18, out.list()?.size)

            val failed = run(arrayOf("--data-dir", data, "--out", out.path), File(root, "home"), { throw IOException("disk full") }, errors::add)
            assertEquals(1, failed)
            assertEquals(listOf("The music could not be written, run this again: java.io.IOException: disk full"), errors)
        }
    }
}
