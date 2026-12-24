package pl.pelotasplus.centurion.ui

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FileSettingsStoreTest {
    private val root = Files.createTempDirectory("centurion-settings-test").toFile()
    private val file = File(root, "Centurion/settings.txt")
    private val bad = File(root, "Centurion/settings.txt.bad")

    @AfterTest
    fun cleanUp() { root.deleteRecursively() }

    private fun given(text: String) {
        file.parentFile.mkdirs()
        file.writeText(text)
    }

    private fun names() = file.parentFile.list().orEmpty().sorted()

    @Test
    fun noFileMeansDefaultsAndNoFile() {
        val store = FileSettingsStore(file)
        assertEquals(Settings(), store.current)
        assertTrue(store.writable)
        assertNull(store.problem)
        store.update { it }
        assertEquals(emptyList(), root.list().orEmpty().toList(), "nothing changed, so not even the folder")
    }

    @Test
    fun aChangeIsOnDiskAtOnce() {
        val store = FileSettingsStore(file)
        store.update { it.copy(dataDir = "/30") }
        assertEquals(Settings(dataDir = "/30").format(), file.readText())
        store.update { it.copy(touchControls = true, dataDir = "/Zażółć") }
        val expected = Settings(touchControls = true, dataDir = "/Zażółć")
        assertEquals(expected, store.current)
        assertEquals(expected, FileSettingsStore(file).current)
        assertEquals(listOf("settings.txt"), names())
    }

    @Test
    fun whatItDoesNotKnowStaysInTheFile() {
        given("centurion-settings 1\nlanguage=la\ndata-dir=/70\n")
        FileSettingsStore(file).update { it.copy(dataDir = "/20") }
        assertEquals(Settings(dataDir = "/20").format(listOf("language=la")), file.readText())
    }

    @Test
    fun aNewerFileIsLeftAlone() {
        val text = "centurion-settings 2\ndata-dir=/70\nshape=round\n"
        given(text)
        val store = FileSettingsStore(file)
        assertEquals(Settings(dataDir = "/70"), store.current)
        assertFalse(store.writable)
        assertEquals("Settings are not saved: the file is from a newer version", store.problem)
        store.update { it.copy(dataDir = "/20") }
        assertEquals("/20", store.current.dataDir, "for this run")
        assertEquals(text, file.readText())
        assertEquals(listOf("settings.txt"), names())
    }

    @Test
    fun aDamagedFileIsSetAside() {
        val garbage = ByteArray(300) { it.toByte() }
        given("")
        file.writeBytes(garbage)
        bad.writeText("older")
        val store = FileSettingsStore(file)
        assertEquals(Settings(), store.current)
        assertTrue(store.writable)
        assertContentEquals(garbage, file.readBytes(), "reading alone moves nothing")
        assertEquals("older", bad.readText())
        store.update { it.copy(dataDir = "/20") }
        assertContentEquals(garbage, bad.readBytes())
        store.update { it.copy(dataDir = "/10") }
        assertContentEquals(garbage, bad.readBytes(), "only once")
        assertEquals(Settings(dataDir = "/10").format(), file.readText())
        assertEquals(listOf("settings.txt", "settings.txt.bad"), names())
    }

    /** A good first line, but bytes that are not UTF-8: what can be read counts, and the file is kept as it was. */
    @Test
    fun brokenCharactersSetTheFileAside() {
        val old = "centurion-settings 1\ntouch-controls=on\ndata-dir=/Spi\u00eble\nshape=\u00eb\nsize=2\n".toByteArray(Charsets.ISO_8859_1)
        given("")
        file.writeBytes(old)
        val store = FileSettingsStore(file)
        assertEquals(Settings(touchControls = true), store.current, "no folder with a wrong name")
        store.update { it.copy(dataDir = "/20") }
        assertContentEquals(old, bad.readBytes())
        assertEquals(Settings(touchControls = true, dataDir = "/20").format(listOf("size=2")), file.readText())
    }

    @Test
    fun brokenCharactersInANewerFileChangeNothing() {
        val old = "centurion-settings 2\ndata-dir=/70\nshape=\u00eb\n".toByteArray(Charsets.ISO_8859_1)
        given("")
        file.writeBytes(old)
        val store = FileSettingsStore(file)
        store.update { it.copy(dataDir = "/20") }
        assertFalse(store.writable)
        assertContentEquals(old, file.readBytes())
        assertEquals(listOf("settings.txt"), names())
    }

    @Test
    fun twoGamesOnADamagedFileKeepIt() {
        given("garbage")
        val one = FileSettingsStore(file)
        val two = FileSettingsStore(file)
        one.update { it.copy(dataDir = "/20") }
        two.update { it.copy(dataDir = "/10") }
        assertEquals("garbage", bad.readText())
        assertEquals(Settings(dataDir = "/10").format(), file.readText())
    }

    @Test
    fun aFailedWriteKeepsTheOldFile() {
        for (old in listOf(Settings(dataDir = "/70").format(), "garbage")) {
            given(old)
            var full = true
            val said = mutableListOf<String>()
            val store = FileSettingsStore(file, say = said::add) { f ->
                if (!full) f.outputStream() else object : OutputStream() {
                    override fun write(b: Int) = throw IOException("disk full")
                }
            }
            store.update { it.copy(dataDir = "/20") }
            store.update { it.copy(dataDir = "/10") }
            assertEquals("/10", store.current.dataDir, "the game goes on")
            assertEquals(old, file.readText())
            assertEquals(listOf("settings.txt"), names(), "nothing left behind")
            assertFalse(store.writable)
            assertEquals("Settings cannot be saved in ${file.parent}", store.problem)
            assertEquals(listOf("${store.problem}: disk full"), said, "said once, with the reason")
            full = false
            store.update { it.copy(dataDir = "/5") }
            assertTrue(store.writable, "it works again")
            assertNull(store.problem)
            assertEquals("/5", FileSettingsStore(file).current.dataDir)
            file.parentFile.deleteRecursively()
        }
    }

    @Test
    fun aFileInPlaceOfTheFolderIsKept() {
        file.parentFile.writeText("not a folder")
        val said = mutableListOf<String>()
        val store = FileSettingsStore(file, say = said::add)
        store.update { it.copy(dataDir = "/20") }
        assertEquals("/20", store.current.dataDir)
        assertEquals("not a folder", file.parentFile.readText())
        assertTrue(said.single().startsWith("Settings cannot be saved in ${file.parent}: "), "$said")
    }

    /** `--settings-file` with a folder by mistake: it must not be renamed as if it were a damaged file. */
    @Test
    fun aFolderInPlaceOfTheFileIsKept() {
        val precious = File(file, "precious.txt")
        file.mkdirs()
        precious.writeText("x")
        val store = FileSettingsStore(file, say = {})
        store.update { it.copy(dataDir = "/20") }
        assertFalse(store.writable)
        assertEquals("x", precious.readText())
        assertEquals(listOf("settings.txt"), names())
    }

    @Test
    fun aDamagedFileThatCannotBeSetAsideIsKept() {
        given("garbage")
        File(bad, "in the way").mkdirs()
        val store = FileSettingsStore(file, say = {})
        store.update { it.copy(dataDir = "/20") }
        assertFalse(store.writable)
        assertEquals("garbage", file.readText())
        assertEquals(listOf("settings.txt", "settings.txt.bad"), names())
        bad.deleteRecursively()
        store.update { it.copy(dataDir = "/10") }
        assertTrue(store.writable)
        assertEquals("garbage", bad.readText())
        assertEquals("/10", FileSettingsStore(file).current.dataDir)
    }

    @Test
    fun anUnreadableFileIsKept() {
        val text = Settings(dataDir = "/70").format()
        given(text)
        if ("posix" !in file.toPath().fileSystem.supportedFileAttributeViews()) return
        Files.setPosixFilePermissions(file.toPath(), setOf(PosixFilePermission.OWNER_WRITE))
        if (file.canRead()) return // root
        val said = mutableListOf<String>()
        val store = FileSettingsStore(file, say = said::add)
        assertEquals(Settings(), store.current)
        assertEquals("Settings are not saved: the file cannot be read", store.problem)
        store.update { it.copy(dataDir = "/20") }
        assertFalse(store.writable)
        assertEquals(1, said.size, "$said")
        assertEquals(listOf("settings.txt"), names())
        Files.setPosixFilePermissions(file.toPath(), setOf(PosixFilePermission.OWNER_READ))
        assertEquals(text, file.readText())
    }

    @Test
    fun aFolderThatMayNotBeWrittenIsSaidSo() {
        given(Settings(dataDir = "/70").format())
        val folder = file.parentFile
        if ("posix" !in folder.toPath().fileSystem.supportedFileAttributeViews()) return
        val rights = Files.getPosixFilePermissions(folder.toPath())
        Files.setPosixFilePermissions(folder.toPath(), setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_EXECUTE))
        try {
            if (folder.canWrite()) return // root
            val said = mutableListOf<String>()
            FileSettingsStore(file, say = said::add).update { it.copy(dataDir = "/20") }
            assertEquals(listOf("Settings cannot be saved in $folder: AccessDeniedException"), said)
        } finally {
            Files.setPosixFilePermissions(folder.toPath(), rights)
        }
    }

    @Test
    fun anImpossiblePathDoesNotStopTheGame() {
        for (path in listOf(File("/"), File(root, "a\u0000b"))) {
            val said = mutableListOf<String>()
            val store = FileSettingsStore(path, say = said::add)
            store.update { it.copy(dataDir = "/20") }
            assertEquals("/20", store.current.dataDir)
            assertTrue(said.single().startsWith("Settings cannot be saved in ${path.parent ?: path}: "), "$said")
        }
    }

    @Test
    fun itSitsBesideTheSaves() {
        for ((saves, settings) in listOf(
            desktopSavesDir("Mac OS X", emptyMap(), "/Users/alice") to "/Users/alice/Library/Application Support/Centurion/settings.txt",
            desktopSavesDir("Windows 11", mapOf("APPDATA" to "/roaming"), "/Users/alice") to "/roaming/Centurion/settings.txt",
            desktopSavesDir("Linux", emptyMap(), "/home/alice") to "/home/alice/.local/share/centurion/settings.txt",
            File("/tmp/x/saves/") to "/tmp/x/settings.txt",
            File("saves") to "settings.txt",
            File(".") to "../settings.txt",
        )) assertEquals(File(settings).absoluteFile.normalize(), desktopSettingsFile(saves), "$saves")
        assertEquals(desktopSavesDir().parentFile, desktopSettingsFile().parentFile)
    }
}
