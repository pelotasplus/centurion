package pl.pelotasplus.centurion.audioprep

import pl.pelotasplus.centurion.audio.MusicManifest
import pl.pelotasplus.centurion.audio.SONGS
import pl.pelotasplus.centurion.audio.TrackInfo
import pl.pelotasplus.centurion.audio.Wav
import pl.pelotasplus.centurion.data.LoadResult
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrepareTest {
    @Test
    fun wavRoundTrip() {
        val samples = shortArrayOf(0, 1, -1, 258, Short.MAX_VALUE, Short.MIN_VALUE)
        val wav = Wav.write(samples)
        val header = "RIFF".codes() + listOf(48, 0, 0, 0) + "WAVEfmt ".codes() + listOf(16, 0, 0, 0, 1, 0, 1, 0) +
            listOf(0x80, 0xBB, 0, 0) + listOf(0, 0x77, 1, 0) + listOf(2, 0, 16, 0) + "data".codes() + listOf(12, 0, 0, 0)
        assertEquals(header, wav.take(44).map { it.toInt() and 0xFF })
        assertEquals(listOf(2, 1), wav.slice(50..51).map { it.toInt() })
        assertContentEquals(samples, Wav.read(wav))
        assertContentEquals(shortArrayOf(), Wav.read(Wav.write(shortArrayOf())))

        for (size in 0 until wav.size) assertNull(Wav.read(wav.copyOf(size)), "cut to $size")
        assertNull(Wav.read(wav + 0), "too long")
        // Every header byte counts, the lengths and the rate among them.
        for (at in 0 until 44) for (flip in listOf(1, 0x80)) {
            val damaged = wav.copyOf().also { it[at] = (it[at].toInt() xor flip).toByte() }
            assertNull(Wav.read(damaged), "byte $at")
        }
    }

    @Test
    fun manifestRoundTrip() {
        val tracks = SONGS.map { TrackInfo(it.id, "${it.name}.wav", 2000 + it.id, if (it.id % 2 == 0) null else 1000) }
        val text = MusicManifest(tracks).format()
        assertEquals(listOf("centurion-music 1", "song 0 CN1.wav 2000 -", "song 1 CN2.wav 2001 1000"), text.lines().take(3))
        assertEquals(18, text.trimEnd().lines().size)
        assertEquals(tracks, assertNotNull(MusicManifest.parse(text)).tracks)
        assertEquals(tracks, assertNotNull(MusicManifest.parse(text.replace("\n", "\r\n"))).tracks)
    }

    @Test
    fun manifestRefusesOtherVersionsAndPaths() {
        val good = MusicManifest(SONGS.map { TrackInfo(it.id, "${it.name}.wav", 2000, 1000) }).format()
        assertNotNull(MusicManifest.parse(good))
        val second = "song 1 CN2.wav 2000 1000"
        fun refuses(text: String) {
            assertTrue(text != good, "nothing was changed")
            assertNull(MusicManifest.parse(text), text.take(120))
        }
        for (first in listOf("centurion-music 2", "centurion-music", "", "music 1")) refuses(good.replace("centurion-music 1", first))
        for (file in listOf("../CN2.wav", "/CN2.wav", "a/CN2.wav", "a\\CN2.wav", "C:CN2.wav", "..", ".", "", "CN2 .wav", "CN2\u0000.wav")) {
            refuses(good.replace("CN2.wav", file))
        }
        for (line in listOf(
            "", "song", "song 1 CN2.wav 2000", "song 1 CN2.wav 2000 1000 1", "tune 1 CN2.wav 2000 1000",
            "song 17 CN2.wav 2000 1000", "song -1 CN2.wav 2000 1000", "song x CN2.wav 2000 1000", "song 2 CN2.wav 2000 1000",
            "song 1 CN2.wav 0 -", "song 1 CN2.wav -5 -", "song 1 CN2.wav 99999999999 1000", "song 1 CN2.wav 2000 2000",
            "song 1 CN2.wav 2000 -1", "song 1 CN2.wav 2000 x",
        )) refuses(good.replace(second, line))
        refuses(good.replace("$second\n", "")) // missing
        refuses(good + "$second\n") // doubled
        refuses("")
        refuses("\n".repeat(100_000))
    }

    @Test
    fun badArgumentsLeaveTheOldSetAlone() = withTempDir { root ->
        val noData = File(root, "no-data").apply { mkdirs() }
        fun oldSet(name: String) = File(root, name).apply {
            mkdirs()
            File(this, "music.txt").writeText("old")
            File(this, "CN1.wav").writeText("old song")
        }

        val old = oldSet("old")
        val checkout = File(root, "checkout").apply { File(this, ".git").mkdirs() }
        val inCheckout = oldSet("checkout/deep/music")
        val worktree = oldSet("worktree").apply { File(this, ".git").writeText("gitdir: elsewhere") }
        val file = File(root, "file").apply { writeText("a file") }
        val blocked = oldSet("blocked").apply { File(this, "CN9D.wav").mkdirs() }
        // To a folder below the .git, which the link itself does not show.
        val link = File(root, "link").apply { Files.createSymbolicLink(toPath(), inCheckout.toPath()) }
        val home = File(root, "home").apply { File(this, ".git").mkdirs() }
        val before = root.contents()

        fun refuses(why: String, vararg args: String) {
            val said = mutableListOf<String>()
            assertEquals(2, run(arrayOf(*args), home, said::add, said::add), args.joinToString())
            assertEquals(1, said.size, "$said")
            assertTrue(why in said.single() && '\n' !in said.single(), "$why: $said")
            assertEquals(before, root.contents(), args.joinToString())
        }

        val data = arrayOf("--data-dir", noData.path)
        refuses("--out", *data)
        refuses("--out", *data, "--out")
        refuses("--out", *data, "--out=")
        refuses("--out", "--out", *data)
        refuses("--data-dir", "--data-dir", "--out", old.path)
        refuses("--oops", *data, "--out", old.path, "--oops")
        refuses("twice", *data, "--out", old.path, "--out=${file.path}")
        refuses("CENT.DAT", *data, "--out", old.path)
        refuses("CENT.DAT", "--data-dir=${File(root, "absent")}", "--out=${old.path}")
        refuses("CENT.DAT", *data, "--out", File(root, "new/music").path)
        refuses("not a folder", *data, "--out", file.path)
        refuses("not a folder", *data, "--out", File(file, "music").path)
        refuses("CN9D.wav", *data, "--out", blocked.path)
        refuses("git", *data, "--out", checkout.path)
        refuses("git", *data, "--out", inCheckout.path)
        refuses("git", *data, "--out", File(checkout, "new").path)
        refuses("git", *data, "--out", worktree.path)
        refuses("git", *data, "--out", File(link, "new").path)
        refuses("CENT.DAT", *data, "--out", File(home, "music").path) // past the git check
        refuses("game data", *data, "--out", noData.path)
        refuses("game data", *data, "--out", File(noData, "music").path)
    }

    @Test
    fun aHomeFolderInGitIsNoCheckout() = withTempDir { root ->
        val home = File(root, "home").apply { File(this, ".git").mkdirs() }
        assertFalse(insideGitCheckout(File(home, "Library/music"), home))
        File(home, "project/.git").mkdirs()
        assertTrue(insideGitCheckout(File(home, "project/music"), home))
        assertFalse(insideGitCheckout(File(root, "elsewhere"), home))
    }

    @Test
    fun preparesTheWholeSet() = withTempDir { root ->
        val out = File(root, "new/music")
        val said = mutableListOf<String>()
        prepare(syntheticGame(), out, said::add)

        assertEquals(SONGS.map { it.name }, said.map { it.substringBefore(' ') })
        assertEquals((SONGS.map { "${it.name}.wav" } + "music.txt").toSet(), out.list()?.toSet())
        for (track in assertNotNull(MusicManifest.parse(File(out, "music.txt").readText())).tracks) {
            assertEquals("${SONGS[track.song].name}.wav", track.file)
            assertEquals(track.frames, assertNotNull(Wav.read(File(out, track.file).readBytes())).size)
        }
    }

    @Test
    fun anInterruptedRunHasNoManifest() = withTempDir { root ->
        File(root, "music.txt").writeText("old")
        File(root, "CN9D.wav").writeText("old song")
        File(root, "mine.wav").writeText("not ours")
        var songs = 0
        assertFailsWith<IOException> {
            prepare(syntheticGame(), root) { if (++songs == 5) throw IOException("disk full") }
        }
        assertFalse(File(root, "music.txt").exists())
        assertEquals("not ours", File(root, "mine.wav").readText())
        assertEquals("old song", File(root, "CN9D.wav").readText())
        assertEquals(SONGS.take(5).map { "${it.name}.wav" }.toSet() + setOf("CN9D.wav", "mine.wav"), root.list()?.toSet())
    }

    @Test
    fun aRefusalIsOneLine() = withTempDir { root ->
        val dataDir = File(root, "data").apply { mkdirs() }
        File(root, "checkout/.git").mkdirs()
        File(root, "file").writeText("a file")
        val before = root.contents()
        fun refuses(why: String, out: String) {
            val said = mutableListOf<String>()
            val reason = assertNotNull(prepareChecked(syntheticGame(), dataDir, File(root, out), said::add))
            assertTrue(why in reason && '\n' !in reason, "$why: $reason")
            assertEquals(emptyList(), said)
            assertEquals(before, root.contents())
        }
        refuses("git checkout", "checkout/music")
        refuses("game data folder", "data/music")
        refuses("not a folder", "file/music")
        // `..` must not hide where the folder is.
        refuses("git checkout", "data/../checkout/music")
    }

    @Test
    fun aClosedFolderIsSaidInPlainWords() = withTempDir { root ->
        val closed = File(root, "closed").apply { mkdirs() }
        if (!closed.setWritable(false) || closed.canWrite()) return@withTempDir // Windows, root
        try {
            val reason = prepareChecked(syntheticGame(), File(root, "data"), closed) {}
            assertEquals("Cannot write to ${closed.canonicalPath}: access denied", reason)
        } finally {
            closed.setWritable(true)
        }
    }

    @Test
    fun aFailedWriteIsOneLine() = withTempDir { root ->
        val out = File(root, "music")
        val reason = prepareChecked(syntheticGame(), File(root, "data"), out) { throw IOException("disk full") }
        assertEquals("The music could not be written: disk full", reason)
        assertFalse(File(out, "music.txt").exists())
    }

    @Test
    fun aCheckedRunPreparesTheWholeSet() = withTempDir { root ->
        val out = File(root, "new/music")
        val said = mutableListOf<String>()
        assertNull(prepareChecked(syntheticGame(), File(root, "data"), out, said::add))
        assertEquals(SONGS.size, said.size)
        assertNotNull(MusicManifest.parse(File(out, "music.txt").readText()))
    }

    /** After any song, also the last one, when nothing is left to wait for. */
    @Test
    fun anInterruptPassesThrough() = withTempDir { root ->
        for (last in listOf(1, 5, SONGS.size)) {
            val out = File(root, "music$last")
            var songs = 0
            try {
                assertFailsWith<InterruptedException>("after $last") {
                    prepareChecked(syntheticGame(), File(root, "data"), out) {
                        if (++songs == last) Thread.currentThread().interrupt()
                    }
                }
            } finally {
                Thread.interrupted() // not for the next test
            }
            assertEquals(SONGS.take(last).map { "${it.name}.wav" }.toSet(), out.list()?.toSet())
        }
    }

    /** Nothing is written then, and a new run at once is whole, whatever the old one still renders. */
    @Test
    fun anInterruptWhileWaitingForASongPassesThrough() = withTempDir { root ->
        val out = File(root, "music")
        // About a minute of music: long enough to be waited for.
        val long = SyntheticAdLib.song(listOf(0), *IntArray(4 * 15) { listOf(0x90, 60, 100, 255)[it % 4] }, 0xFC, 0)
        var thrown: Throwable? = null
        val run = thread {
            thrown = runCatching { prepareChecked(syntheticGame(mapOf("CN1" to long)), File(root, "data"), out) {} }.exceptionOrNull()
        }
        while (run.isAlive && run.state != Thread.State.WAITING) Thread.sleep(1)
        run.interrupt()
        run.join()
        assertIs<InterruptedException>(thrown)
        assertEquals(emptyMap(), out.contents())

        assertNull(prepareChecked(syntheticGame(), File(root, "data"), out) {})
        val clean = File(root, "clean")
        assertNull(prepareChecked(syntheticGame(), File(root, "data"), clean) {})
        assertEquals(clean.contents(), out.contents())
    }

    @Test
    fun aProblemWithAFileNamesIt() = withTempDir { root ->
        val reason = prepareChecked(syntheticGame(), File(root, "data"), File(root, "music")) { throw AccessDeniedException("/m/CN1.wav") }
        assertEquals("The music could not be written: access denied, /m/CN1.wav", reason)
    }

    @Test
    fun onlyFailedWritesBecomeAReason() = withTempDir { root ->
        val dataDir = File(root, "data")
        val out = File(root, "music")
        assertFailsWith<InterruptedException> { prepareChecked(syntheticGame(), dataDir, out) { throw InterruptedException() } }
        assertFailsWith<OutOfMemoryError> { prepareChecked(syntheticGame(), dataDir, out) { throw OutOfMemoryError() } }
    }

    @Test
    fun aDamagedSongLeavesTheOldSetAlone() = withTempDir { root ->
        File(root, "music.txt").writeText("old")
        val noEnd = SyntheticAdLib.song(listOf(0), 0x90, 60, 100, 9)
        assertFailsWith<RuntimeException> { prepare(syntheticGame(mapOf("CN9D" to noEnd)), root) {} }
        assertEquals(mapOf("music.txt" to "old"), root.contents())
    }

    @Test
    fun theDataFolderMatchesNamesLikeTheDesktopApp() = withTempDir { root ->
        File(root, "Cent.Dir").writeBytes(byteArrayOf(1, 2))
        File(root, "MMAP.DIR").mkdirs()
        val folder = DataFolder(root)
        assertEquals(listOf("Cent.Dir"), folder.list())
        assertContentEquals(byteArrayOf(1, 2), folder.read("CENT.DIR"))
        assertNull(folder.read("MMAP.DIR"))
        File(root, "later.dat").writeBytes(byteArrayOf(3))
        assertContentEquals(byteArrayOf(3), folder.read("LATER.DAT"))
        assertEquals(emptyList(), DataFolder(File(root, "absent")).list())
        assertNull(DataFolder(File(root, "absent")).read("CENT.DIR"))
    }

    private fun String.codes() = map { it.code }

    /** Files by path with their text; folders end in `/`. */
    private fun File.contents(): Map<String, String> = walkTopDown().filter { it != this }
        .associate { if (it.isDirectory) "${it.relativeTo(this)}/" to "" else it.relativeTo(this).path to it.readText() }

    /** The archives with the invented driver and a short song under every name, or one of [songs]. */
    private fun syntheticGame(songs: Map<String, ByteArray> = emptyMap()): LoadResult.Ready {
        val looping = SyntheticAdLib.song(listOf(0), 0x90, 60, 100, 5, 0x80, 60, 0, 5, 0xFC, 0x80)
        val ending = SyntheticAdLib.song(listOf(0), 0x90, 62, 100, 5, 0x80, 62, 0, 5, 0xFC, 0)
        val blocks = SONGS.groupBy({ it.archive }) {
            "${it.name}.LZW" to (songs[it.name] ?: if (it.id % 2 == 0) ending else looping)
        }.toMutableMap()
        blocks["CENT"] = blocks.getValue("CENT") + ("ADLIB.LZW" to SyntheticAdLib.blob)
        return LoadResult.Ready(
            blocks.flatMap { (archive, content) ->
                val (dir, dat) = archive(content)
                listOf("$archive.DIR" to dir, "$archive.DAT" to dat)
            }.toMap(),
        )
    }

    /** A .DIR and its .DAT, the blocks packed as literals only. */
    private fun archive(blocks: List<Pair<String, ByteArray>>): Pair<ByteArray, ByteArray> {
        val dir = ByteArrayOutputStream()
        val dat = ByteArrayOutputStream()
        dat.writeBytes(byteArrayOf(0xCA.toByte(), 0xCA.toByte(), 0xD0.toByte(), 0xD0.toByte()))
        for ((name, content) in blocks) {
            val packed = littleEndian(content.size, 4) +
                content.toList().chunked(8).flatMap { listOf<Byte>(-1) + it }.toByteArray()
            dir.writeBytes(littleEndian(dat.size(), 4) + littleEndian(packed.size, 2) + name.toByteArray().copyOf(12) + ByteArray(2))
            dat.writeBytes(packed)
        }
        return dir.toByteArray() to dat.toByteArray()
    }

    private fun littleEndian(value: Int, bytes: Int) = ByteArray(bytes) { (value shr (8 * it)).toByte() }
}

internal fun withTempDir(block: (File) -> Unit) {
    val root = Files.createTempDirectory("centurion-music-test").toFile()
    try {
        block(root)
    } finally {
        root.deleteRecursively()
    }
}
