package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.bootInit
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.SaveMeta
import pl.pelotasplus.centurion.state.SaveReadResult
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.SaveWriteResult
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.importShippedSaves
import pl.pelotasplus.centurion.strategic.loadGame
import pl.pelotasplus.centurion.strategic.saveGame
import pl.pelotasplus.centurion.util.findCaseInsensitive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FileSaveStorageTest {
    private fun withTempDir(block: (File) -> Unit) {
        val root = Files.createTempDirectory("centurion-saves-test").toFile()
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun sampleSave(seed: Int): ByteArray = ByteArray(SaveChunks.SIZE) { i -> ((i + seed) and 0xFF).toByte() }.apply {
        SaveStorage.VERSION_MAGIC.forEachIndexed { i, c -> this[i] = c.code.toByte() }
    }

    @Test
    fun desktopSavesDirPerOs() {
        assertEquals(
            File("/Users/alice", "Library/Application Support/Centurion/saves"),
            desktopSavesDir(osName = "Mac OS X", env = emptyMap(), userHome = "/Users/alice"),
        )
        assertEquals(
            File("/roaming", "Centurion/saves"),
            desktopSavesDir(osName = "Windows 11", env = mapOf("APPDATA" to "/roaming"), userHome = "/Users/alice"),
        )
        assertEquals(
            File("/Users/alice", "AppData/Roaming/Centurion/saves"),
            desktopSavesDir(osName = "Windows 11", env = emptyMap(), userHome = "/Users/alice"),
        )
        assertEquals(
            File("/Users/alice", "AppData/Roaming/Centurion/saves"),
            desktopSavesDir(osName = "Windows 11", env = mapOf("APPDATA" to "   "), userHome = "/Users/alice"),
        )
        assertEquals(
            File("/xdg", "centurion/saves"),
            desktopSavesDir(osName = "Linux", env = mapOf("XDG_DATA_HOME" to "/xdg"), userHome = "/home/alice"),
        )
        assertEquals(
            File("/home/alice", ".local/share/centurion/saves"),
            desktopSavesDir(osName = "Linux", env = emptyMap(), userHome = "/home/alice"),
        )
        assertEquals(
            File("/home/alice", ".local/share/centurion/saves"),
            desktopSavesDir(osName = "Linux", env = mapOf("XDG_DATA_HOME" to ""), userHome = "/home/alice"),
        )
        assertEquals(desktopSavesDir(), assertIs<FileSaveStorage>(platformSaveStorage()).dir)
    }

    @Test
    fun musicSitsBesideTheSaves() {
        assertEquals(
            File("/Users/alice", "Library/Application Support/Centurion/music"),
            desktopMusicDir(osName = "Mac OS X", env = emptyMap(), userHome = "/Users/alice"),
        )
        assertEquals(
            File("/roaming", "Centurion/music"),
            desktopMusicDir(osName = "Windows 11", env = mapOf("APPDATA" to "/roaming"), userHome = "/Users/alice"),
        )
        assertEquals(
            File("/home/alice", ".local/share/centurion/music"),
            desktopMusicDir(osName = "Linux", env = emptyMap(), userHome = "/home/alice"),
        )
        assertEquals(desktopSavesDir().parentFile, desktopMusicDir().parentFile)
    }

    @Test
    fun fileStorageRoundTripAndCanonicalFilter() = withTempDir { root ->
        val nested = File(root, "nested/sub/saves")
        val storage = FileSaveStorage(nested)

        assertFalse(nested.exists())
        assertEquals(emptyList(), storage.listSlots())
        assertEquals(SaveReadResult.OpenFailed, storage.read(0))
        assertNull(storage.readMeta(0))

        val slot0 = sampleSave(1)
        val slot2 = sampleSave(2)
        assertEquals(SaveWriteResult.Ok, storage.write(0, slot0))
        assertTrue(nested.isDirectory)

        // Uppercase canonical slot + stray non-canonical files (Q-SAVE-03) + subdir named like a slot.
        File(nested, "2.CSV").writeBytes(slot2)
        File(nested, "0extra.csv").writeBytes(slot0)
        File(nested, "9.csv").writeBytes(slot0)
        File(nested, "notes.csv").writeText("ignored")
        File(nested, "3.csv").mkdirs()

        assertEquals(listOf(0, 2), storage.listSlots())
        assertContentEquals(slot0, assertIs<SaveReadResult.Ok>(storage.read(0)).bytes)
        assertContentEquals(slot2, assertIs<SaveReadResult.Ok>(storage.read(2)).bytes)

        val slot2Updated = sampleSave(3)
        assertEquals(SaveWriteResult.Ok, storage.write(2, slot2Updated))
        assertContentEquals(slot2Updated, assertIs<SaveReadResult.Ok>(storage.read(2)).bytes)
        assertEquals(emptyList(), nested.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty())
    }

    @Test
    fun fileStorageCreateAndWriteErrors() = withTempDir { root ->
        val bytes = sampleSave(7)

        // Parent path is an existing regular file -> CreateFailed.
        val blocker = File(root, "blocker").apply { writeText("file") }
        assertEquals(SaveWriteResult.CreateFailed, FileSaveStorage(File(blocker, "saves")).write(0, bytes))
        assertEquals(SaveWriteResult.CreateFailed, FileSaveStorage(blocker).write(0, bytes))

        // Target 0.csv is a subdirectory -> CreateFailed; read -> OpenFailed.
        val savesDir = File(root, "saves").apply { mkdirs() }
        File(savesDir, "0.csv").mkdirs()
        val storage = FileSaveStorage(savesDir)
        assertEquals(SaveWriteResult.CreateFailed, storage.write(0, bytes))
        assertEquals(SaveReadResult.OpenFailed, storage.read(0))

        // Reading an absent slot -> OpenFailed; out-of-range slots fail cleanly.
        assertEquals(SaveReadResult.OpenFailed, storage.read(1))
        assertEquals(SaveReadResult.OpenFailed, storage.read(-1))
        assertEquals(SaveReadResult.OpenFailed, storage.read(9))
        assertEquals(SaveWriteResult.CreateFailed, storage.write(-1, bytes))
        assertEquals(SaveWriteResult.CreateFailed, storage.write(9, bytes))

        // Seed slot 1 with a valid prior save; neither CreateFailed nor WriteFailed may corrupt it or leave .tmp files.
        val existing = sampleSave(99)
        assertEquals(SaveWriteResult.Ok, storage.write(1, existing))

        // Injected openOutput throwing IOException on open -> CreateFailed, existing slot intact, no .tmp left.
        val failingOpen = FileSaveStorage(savesDir) { throw IOException("open denied") }
        assertEquals(SaveWriteResult.CreateFailed, failingOpen.write(1, bytes))
        assertContentEquals(existing, assertIs<SaveReadResult.Ok>(storage.read(1)).bytes)
        assertEquals(emptyList(), savesDir.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty())

        // Injected openOutput wrapping a real FileOutputStream that truncates/writes partially then throws -> WriteFailed,
        // existing slot must survive intact and no .tmp files may remain.
        val failingWrite = FileSaveStorage(savesDir) { file ->
            val real = FileOutputStream(file)
            object : OutputStream() {
                override fun write(b: Int) {
                    real.write(b)
                    throw IOException("disk full")
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    real.write(b, off, minOf(len, 16))
                    real.flush()
                    throw IOException("disk full")
                }

                override fun close() = real.close()
            }
        }
        assertEquals(SaveWriteResult.WriteFailed, failingWrite.write(1, bytes))
        assertContentEquals(existing, assertIs<SaveReadResult.Ok>(storage.read(1)).bytes)
        assertEquals(emptyList(), savesDir.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty())

        // Failed writeMeta over an existing sidecar preserves the old sidecar and leaves no .tmp files.
        storage.writeMeta(1, SaveMeta(debugModified = true))
        val metaBefore = File(savesDir, "1.csv.meta").readText()
        failingWrite.writeMeta(1, SaveMeta(debugModified = true))
        assertEquals(metaBefore, File(savesDir, "1.csv.meta").readText())
        assertEquals(SaveMeta(debugModified = true), storage.readMeta(1))
        assertEquals(emptyList(), savesDir.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty())
    }

    @Test
    fun atomicMoveFallsBackWhenAtomicUnsupported() = withTempDir { root ->
        val src = File(root, ".0.csv.tmp").apply { writeText("new") }
        val dst = File(root, "0.csv").apply { writeText("old") }
        var attempts = 0
        moveAtomically(src.toPath(), dst.toPath()) { from, to, opts ->
            attempts++
            if (StandardCopyOption.ATOMIC_MOVE in opts) {
                throw AtomicMoveNotSupportedException(from.toString(), to.toString(), "simulated")
            }
            Files.move(from, to, *opts)
        }
        assertEquals(2, attempts)
        assertFalse(src.exists())
        assertEquals("new", dst.readText())
    }

    @Test
    fun fileStorageMetaSidecarLeavesCsvUnchanged() = withTempDir { root ->
        val savesDir = File(root, "saves")
        val storage = FileSaveStorage(savesDir)
        val bytes = sampleSave(42)

        assertEquals(SaveWriteResult.Ok, storage.write(1, bytes))
        storage.writeMeta(1, SaveMeta(debugModified = true))

        val csv = File(savesDir, "1.csv")
        val meta = File(savesDir, "1.csv.meta")
        assertEquals(SaveChunks.SIZE.toLong(), csv.length())
        assertContentEquals(bytes, csv.readBytes())
        assertTrue(meta.isFile)
        assertEquals(SaveMeta(debugModified = true), storage.readMeta(1))

        storage.writeMeta(1, null)
        assertFalse(meta.exists())
        assertNull(storage.readMeta(1))
        assertEquals(SaveChunks.SIZE.toLong(), csv.length())
        assertContentEquals(bytes, csv.readBytes())

        // Clearing via debugModified = false also removes the sidecar.
        storage.writeMeta(1, SaveMeta(debugModified = true))
        assertTrue(meta.isFile)
        storage.writeMeta(1, SaveMeta(debugModified = false))
        assertFalse(meta.exists())
        assertNull(storage.readMeta(1))

        // Case-insensitive meta read and delete.
        val upperMeta = File(savesDir, "2.CSV.META").apply { writeText("debugModified=true\n") }
        assertEquals(SaveMeta(debugModified = true), storage.readMeta(2))
        storage.writeMeta(2, null)
        assertFalse(upperMeta.exists())
        assertNull(storage.readMeta(2))
        assertEquals(emptyList(), savesDir.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty())
    }

    @Test
    fun fileSaveStorageGameRoundTrip() {
        val dataPath = System.getenv("CENTURION_DATA_DIR")
        if (dataPath.isNullOrBlank()) {
            println("SKIPPED: CENTURION_DATA_DIR not set")
            return
        }
        val dataDir = File(dataPath)
        val source = object : DataSource {
            override fun list(): List<String> = dataDir.list()?.toList().orEmpty()
            override fun read(name: String): ByteArray? {
                val actual = findCaseInsensitive(list(), name) ?: return null
                return runCatching { File(dataDir, actual).readBytes() }.getOrNull()
            }
        }
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(source))

        withTempDir { tempDir ->
            val saves = FileSaveStorage(tempDir)
            assertEquals(listOf(0, 1, 2), importShippedSaves(source, saves))

            var step = 0
            val session1 = GameSession(
                ready,
                BootOptions(biosTicks = 4),
                script = { m ->
                    assertEquals(BootOutcome.EnterStrategicMap, bootInit(m, attract = {}))
                    GameState(m.ds).turn = 12
                    GameState(m.ds).treasury = 456
                    m.debugModified = true
                    saveGame(m)
                    step = 1
                    nextTick()
                    loadGame(m)
                    step = 2
                    BootOutcome.Exit(0)
                },
                saves = saves,
            )
            assertSame(saves, session1.machine.saves)
            val m1 = session1.machine

            // Pass copy protection and complete bootInit -> enters saveGame slot menu.
            m1.post(GameAction.Confirm)
            m1.tick()

            // Save into slot 4 (index 3) with description "DiskSave".
            m1.post(GameAction.Char('4'.code))
            m1.tick()
            for (c in "DiskSave") {
                m1.post(GameAction.Char(c.code))
                m1.tick()
            }
            m1.post(GameAction.Confirm)
            m1.tick()
            assertEquals(1, step)

            val csvFile = File(tempDir, "3.csv")
            val metaFile = File(tempDir, "3.csv.meta")
            assertTrue(csvFile.isFile, "3.csv must exist on disk")
            assertEquals(SaveChunks.SIZE.toLong(), csvFile.length(), "3.csv must be strictly 1,780 bytes")
            assertTrue(metaFile.isFile, "3.csv.meta sidecar must exist on disk")
            assertEquals(emptyList(), tempDir.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty())
            val savedBytes = csvFile.readBytes()
            assertContentEquals(SaveChunks.gather(m1.ds), savedBytes)

            // Advance into loadGame and load slot 1 (0.CSV).
            m1.tick()
            m1.post(GameAction.Char('1'.code))
            m1.tick()
            assertEquals(2, step)
            assertEquals(37, GameState(m1.ds).turn)
            assertEquals(150, GameState(m1.ds).treasury)
            assertFalse(m1.debugModified)

            // Cold reload from disk on a second FileSaveStorage and freshly bootInit-ed GameSession (default factory).
            val saves2 = FileSaveStorage(tempDir)
            var reloaded = false
            val session2 = GameSession(
                ready,
                BootOptions(biosTicks = 4),
                script = { m ->
                    assertEquals(BootOutcome.EnterStrategicMap, bootInit(m, attract = {}))
                    loadGame(m)
                    reloaded = true
                    BootOutcome.Exit(0)
                },
                saves = saves2,
            )
            assertSame(saves2, session2.machine.saves)
            val m2 = session2.machine
            m2.post(GameAction.Confirm)
            m2.tick()
            m2.post(GameAction.Char('4'.code))
            m2.tick()
            assertTrue(reloaded)

            assertContentEquals(savedBytes, SaveChunks.gather(m2.ds))
            assertEquals(12, GameState(m2.ds).turn)
            assertEquals(456, GameState(m2.ds).treasury)
            assertEquals("DiskSave", m2.ds.cstr(0xA8F0))
            assertTrue(m2.debugModified)
        }
    }
}
