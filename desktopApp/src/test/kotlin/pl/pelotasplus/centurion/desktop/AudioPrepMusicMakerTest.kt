package pl.pelotasplus.centurion.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import pl.pelotasplus.centurion.audio.MusicOutput
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.audio.SONGS
import pl.pelotasplus.centurion.audio.TrackInfo
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.ui.AudioLine
import pl.pelotasplus.centurion.ui.CenturionApp
import pl.pelotasplus.centurion.ui.JavaSoundOutput
import pl.pelotasplus.centurion.ui.MadeMusic
import pl.pelotasplus.centurion.ui.checkMusicFolder
import pl.pelotasplus.centurion.ui.desktopMusic
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** No test here opens a sound device. */
class AudioPrepMusicMakerTest {
    private val root = Files.createTempDirectory("centurion-maker-test").toFile()
    private val dataDir: File? = System.getenv("CENTURION_DATA_DIR")?.takeIf { it.isNotBlank() }?.let(::File)
    private val noMusic = object : MusicOutput {
        override fun start(track: TrackInfo) {}
        override fun stop() {}
        override fun setPaused(on: Boolean) {}
        override fun setGain(gain: Float) {}
        override fun close() {}
    }
    private val whole = SONGS.map { "${it.name}.wav" }.toSet() + "music.txt"

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun maker(musicDir: File) = AudioPrepMusicMaker(musicDir, dataDir ?: File(root, "data")) { noMusic }

    /** The real game's; null without it: the test then returns early. */
    private fun readyOrSkip(): LoadResult.Ready? {
        if (dataDir == null) println("SKIPPED: CENTURION_DATA_DIR not set")
        return dataDir?.let { assertIs<LoadResult.Ready>(GameDataLoader.validate(LocalDataDirectory(it))) }
    }

    private fun failure(musicDir: File, data: LoadResult.Ready, progress: (Int, Int) -> Unit = { _, _ -> }): String {
        val message = assertIs<MadeMusic.Failed>(runBlocking { maker(musicDir).make(data, progress) }).message
        assertEquals(1, message.lines().size, message)
        return message
    }

    @Test
    fun aFolderInAGitCheckoutIsRefusedInOneLine() {
        File(root, "checkout/.git").mkdirs()
        val message = failure(File(root, "checkout/music"), LoadResult.Ready(emptyMap()))
        assertTrue("is inside a git checkout" in message, message)
        assertFalse(File(root, "checkout/music").exists())
    }

    /** The game checks its files before, so this should not happen. */
    @Test
    fun damagedDataIsAPlainMessage() {
        val musicDir = File(root, "music")
        assertEquals("The music cannot be made from these game files.", failure(musicDir, LoadResult.Ready(emptyMap())))
        assertFalse(File(musicDir, "music.txt").exists())
    }

    @Test
    fun seventeenSongsThenReady() {
        val ready = readyOrSkip() ?: return
        val musicDir = File(root, "music o'ut")
        val steps = mutableListOf<Pair<Int, Int>>()
        val made = runBlocking { maker(musicDir).make(ready) { done, of -> steps += done to of } }
        assertEquals((1..17).map { it to 17 }, steps)
        assertEquals(SONGS.map { it.id }, assertIs<MadeMusic.Ready>(made).manifest.tracks.map { it.song })
        assertEquals(whole, musicDir.list()?.toSet())
        assertEquals(MusicStatus.Ready, checkMusicFolder(musicDir).first)
    }

    @Test
    fun aCancelledRunLeavesNoManifestAndNoTemporaryFile() {
        val ready = readyOrSkip() ?: return
        for (last in listOf(3, SONGS.size)) {
            val musicDir = File(root, "music$last").apply { mkdirs() }
            File(musicDir, "music.txt").writeText("old")
            var made: MadeMusic? = null
            runBlocking {
                lateinit var job: Job
                job = launch(Dispatchers.Default) {
                    made = maker(musicDir).make(ready) { done, _ -> if (done == last) job.cancel() }
                }
                job.join()
                assertTrue(job.isCancelled)
            }
            assertNull(made, "cancelled, not failed")
            assertEquals(SONGS.take(last).map { "${it.name}.wav" }.toSet(), musicDir.list()?.toSet())

            // At once, while songs of the first run may still be rendering.
            assertIs<MadeMusic.Ready>(runBlocking { maker(musicDir).make(ready) { _, _ -> } })
            assertEquals(whole, musicDir.list()?.toSet())
        }
    }

    @Test
    fun aRunThatBreaksOffIsAPlainMessageAndTheNextOneIsWhole() {
        val ready = readyOrSkip() ?: return
        val musicDir = File(root, "music")
        for ((problem, message) in listOf<Pair<Throwable, String>>(
            IOException("No space left on device") to "The music could not be written: No space left on device",
            OutOfMemoryError() to "There is not enough memory to make the music.",
        )) {
            assertEquals(message, failure(musicDir, ready) { done, _ -> if (done == 5) throw problem })
            assertEquals(MusicStatus.Missing, checkMusicFolder(musicDir).first, "no half set")
            assertIs<MadeMusic.Ready>(runBlocking { maker(musicDir).make(ready) { _, _ -> } })
            assertEquals(MusicStatus.Ready, checkMusicFolder(musicDir).first)
        }
    }

    @Test
    fun twoGamesCanMakeTheSameMusic() {
        val ready = readyOrSkip() ?: return
        val musicDir = File(root, "music")
        val made = runBlocking {
            List(2) { async(Dispatchers.Default) { maker(musicDir).make(ready) { _, _ -> } } }.awaitAll()
        }
        assertTrue(made.any { it is MadeMusic.Ready }, "$made")
        assertEquals(MusicStatus.Ready, checkMusicFolder(musicDir).first)
        assertEquals(whole, musicDir.list()?.toSet())
    }

    /** Runs what the app launches between the frames, on the thread of the test, as a window does. */
    private class Loop : CoroutineDispatcher() {
        private val tasks = ConcurrentLinkedQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { tasks += block }
        fun run() { while (true) (tasks.poll() ?: return).run() }
    }

    /** All of it: the app, its button, the real maker and the real player; only the device is a fake. */
    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    @Test
    fun theButtonGivesMusicWithoutARestart() {
        val ready = readyOrSkip() ?: return
        val musicDir = File(root, "music")
        val heard = ConcurrentLinkedQueue<Int>()
        val line = object : AudioLine {
            override fun write(bytes: ByteArray, count: Int): Int {
                Thread.sleep(1)
                bytes.take(count).firstOrNull { it != 0.toByte() }?.let { heard += it.toInt() }
                return count
            }
            override fun close() {}
        }
        var outputMadeOn: Thread? = null
        val maker = AudioPrepMusicMaker(musicDir, dataDir!!) { dir ->
            outputMadeOn = Thread.currentThread()
            JavaSoundOutput(dir) { line }
        }
        val loop = Loop()
        val music = desktopMusic(musicDir)
        val scene = ImageComposeScene(960, 720, Density(1f), loop) {
            CenturionApp(
                LocalDataDirectory(dataDir), "data", ready, BootOptions(biosTicks = 4), saves = MemorySaveStorage(), music = music, musicMaker = maker,
            )
        }
        try {
            var now = 0L
            fun frame() { loop.run(); now += 14; scene.render(now * 1_000_000) }
            fun nodes(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::nodes)
            fun text(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }
            fun all() = scene.semanticsOwners.flatMap { nodes(it.rootSemanticsNode) }
            fun key(key: Key) {
                for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) scene.sendKeyEvent(KeyEvent(key, type))
                repeat(5) { frame() }
            }
            repeat(5) { frame() }
            key(Key.Enter) // past the question, to the title and its song
            repeat(300) { frame() }
            key(Key.F2)
            val at = assertNotNull(all().singleOrNull { text(it) == "Make the music" }).boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, at)
            scene.sendPointerEvent(PointerEventType.Release, at)

            val lines = linkedSetOf<String>()
            val end = System.nanoTime() + 20_000_000_000
            while (heard.isEmpty() && System.nanoTime() < end) {
                frame()
                lines += all().map(::text).filter { "usic" in it }
                Thread.sleep(2)
            }
            assertTrue(heard.isNotEmpty(), "$lines")
            repeat(3) { frame() }
            lines += all().map(::text).filter { "usic" in it }
            assertEquals("Music volume: 100%", lines.last())
            assertTrue(lines.count { it.startsWith("Making the music: ") } > 2, "$lines")
            assertEquals(Thread.currentThread(), outputMadeOn)
            assertEquals(whole, musicDir.list()?.toSet())
        } finally {
            scene.close()
            loop.run()
        }
    }
}
