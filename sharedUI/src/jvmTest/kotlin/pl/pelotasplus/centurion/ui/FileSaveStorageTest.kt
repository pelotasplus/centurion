package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.SaveMeta
import pl.pelotasplus.centurion.state.SaveReadResult
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.SaveWriteResult
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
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

        // Injected openOutput throwing IOException on open -> CreateFailed.
        val failingOpen = FileSaveStorage(savesDir) { throw IOException("open denied") }
        assertEquals(SaveWriteResult.CreateFailed, failingOpen.write(1, bytes))

        // Injected openOutput returning OutputStream whose write throws IOException -> WriteFailed.
        val failingWrite = FileSaveStorage(savesDir) {
            object : OutputStream() {
                override fun write(b: Int) {
                    throw IOException("disk full")
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    throw IOException("disk full")
                }
            }
        }
        assertEquals(SaveWriteResult.WriteFailed, failingWrite.write(1, bytes))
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
    }
}
