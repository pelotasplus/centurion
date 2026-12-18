package pl.pelotasplus.centurion.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LocalDataDirectoryTest {
    private fun tempDir(): File = Files.createTempDirectory("centurion").toFile().apply { deleteOnExit() }

    @Test
    fun readsCaseInsensitively() {
        val root = tempDir()
        File(root, "CENT.DIR").writeBytes(byteArrayOf(1, 2))
        assertContentEquals(byteArrayOf(1, 2), LocalDataDirectory(root).read("cent.dir"))
    }

    @Test
    fun missingRootReadsAsEmpty() {
        val dir = LocalDataDirectory(File(tempDir(), "absent"))
        assertEquals(emptyList(), dir.list())
        assertNull(dir.read("CENT.DIR"))
    }

    @Test
    fun findsFileCreatedAfterFirstRead() {
        val root = tempDir()
        val dir = LocalDataDirectory(root)
        assertNull(dir.read("CENT.DIR"))
        File(root, "cent.dir").writeBytes(byteArrayOf(3))
        assertContentEquals(byteArrayOf(3), dir.read("CENT.DIR"))
    }
}
