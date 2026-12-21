package pl.pelotasplus.centurion.state

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.strategic.StrategicAssets
import pl.pelotasplus.centurion.strategic.newGame
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SaveStorageTest {
    private fun makeSave(magic: String = SaveStorage.VERSION_MAGIC, tag: String = "Test", size: Int = SaveChunks.SIZE): ByteArray =
        ByteArray(size).apply {
            magic.forEachIndexed { i, c -> if (i < size) this[i] = c.code.toByte() }
            tag.forEachIndexed { i, c -> if (4 + i < size) this[4 + i] = c.code.toByte() }
        }

    private fun fakeSource(files: Map<String, ByteArray>): DataSource = object : DataSource {
        override fun list(): List<String> = files.keys.toList()
        override fun read(name: String): ByteArray? = files[name]?.copyOf()
    }

    @Test
    fun memoryStorageRoundTripAndSorting() {
        val initialBytes = byteArrayOf(1, 2, 3)
        val storage = MemorySaveStorage(mapOf(-1 to byteArrayOf(9), 9 to byteArrayOf(8), 4 to initialBytes))
        initialBytes[0] = 99 // mutating caller's initial map value must not corrupt stored bytes

        val slot0 = byteArrayOf(10, 20, 30)
        val slot2 = byteArrayOf(40, 50)
        assertEquals(SaveWriteResult.Ok, storage.write(0, slot0))
        assertEquals(SaveWriteResult.Ok, storage.write(2, slot2))
        slot0[0] = 77 // mutating written array must not corrupt stored bytes

        assertEquals(listOf(0, 2, 4), storage.listSlots())

        val read0 = assertIs<SaveReadResult.Ok>(storage.read(0))
        assertContentEquals(byteArrayOf(10, 20, 30), read0.bytes)
        read0.bytes[0] = 88 // mutating returned array must not corrupt stored bytes
        assertContentEquals(byteArrayOf(10, 20, 30), assertIs<SaveReadResult.Ok>(storage.read(0)).bytes)

        assertContentEquals(byteArrayOf(40, 50), assertIs<SaveReadResult.Ok>(storage.read(2)).bytes)
        assertContentEquals(byteArrayOf(1, 2, 3), assertIs<SaveReadResult.Ok>(storage.read(4)).bytes)

        assertEquals(SaveWriteResult.CreateFailed, storage.write(-1, byteArrayOf(1)))
        assertEquals(SaveWriteResult.CreateFailed, storage.write(9, byteArrayOf(1)))
        assertEquals(SaveReadResult.OpenFailed, storage.read(-1))
        assertEquals(SaveReadResult.OpenFailed, storage.read(9))
        assertEquals(SaveReadResult.OpenFailed, storage.read(1))

        storage.writeMeta(2, SaveMeta(debugModified = true))
        storage.delete(2)
        assertEquals(listOf(0, 4), storage.listSlots())
        assertEquals(SaveReadResult.OpenFailed, storage.read(2))
        assertNull(storage.readMeta(2))
    }

    @Test
    fun memoryStorageFailureHooks() {
        val storage = MemorySaveStorage(mapOf(0 to byteArrayOf(1, 2), 1 to byteArrayOf(3, 4)))

        storage.writeFailure = SaveWriteResult.CreateFailed
        assertEquals(SaveWriteResult.CreateFailed, storage.write(0, byteArrayOf(9, 9)))
        assertContentEquals(byteArrayOf(1, 2), assertIs<SaveReadResult.Ok>(storage.read(0)).bytes)

        storage.writeFailure = SaveWriteResult.WriteFailed
        assertEquals(SaveWriteResult.WriteFailed, storage.write(0, byteArrayOf(8, 8)))
        assertContentEquals(byteArrayOf(1, 2), assertIs<SaveReadResult.Ok>(storage.read(0)).bytes)

        storage.writeFailure = null
        assertEquals(SaveWriteResult.Ok, storage.write(0, byteArrayOf(5, 6)))
        assertContentEquals(byteArrayOf(5, 6), assertIs<SaveReadResult.Ok>(storage.read(0)).bytes)

        storage.readFailureSlots = setOf(1)
        assertEquals(SaveReadResult.OpenFailed, storage.read(1))
        assertContentEquals(byteArrayOf(5, 6), assertIs<SaveReadResult.Ok>(storage.read(0)).bytes)
    }

    @Test
    fun metaSidecarRoundTripAndClear() {
        val storage = MemorySaveStorage()
        assertNull(storage.readMeta(2))

        storage.writeMeta(2, SaveMeta(debugModified = true))
        assertEquals(SaveMeta(debugModified = true), storage.readMeta(2))

        storage.writeMeta(2, SaveMeta(debugModified = false))
        assertNull(storage.readMeta(2))

        storage.writeMeta(2, SaveMeta(debugModified = true))
        storage.writeMeta(2, null)
        assertNull(storage.readMeta(2))

        assertEquals("debugModified=true\n", formatSaveMeta(SaveMeta(debugModified = true)))
        assertEquals("debugModified=false\n", formatSaveMeta(SaveMeta(debugModified = false)))
        assertEquals(SaveMeta(debugModified = true), parseSaveMeta(formatSaveMeta(SaveMeta(debugModified = true))))
        assertEquals(SaveMeta(debugModified = false), parseSaveMeta(formatSaveMeta(SaveMeta(debugModified = false))))
        assertEquals(
            SaveMeta(debugModified = true),
            parseSaveMeta("\n  \nunknownKey=123\nmalformed\n  debugModified=true  \n"),
        )
        assertEquals(
            SaveMeta(debugModified = false),
            parseSaveMeta("\nother=true\ndebugModified=false\n"),
        )
    }

    @Test
    fun Q_SAVE_03_slotFromFileName() {
        assertEquals(0, SaveStorage.slotFromFileName("0.csv"))
        assertEquals(8, SaveStorage.slotFromFileName("8.CSV"))
        assertEquals(3, SaveStorage.slotFromFileName("3.Csv"))
        assertNull(SaveStorage.slotFromFileName("9.csv"))
        assertNull(SaveStorage.slotFromFileName("0extra.csv"))
        assertNull(SaveStorage.slotFromFileName("-1.csv"))
        assertNull(SaveStorage.slotFromFileName("a.csv"))
        assertNull(SaveStorage.slotFromFileName("0.csv.meta"))

        assertEquals(9, SaveStorage.SLOTS)
        assertEquals("10A\u0000", SaveStorage.VERSION_MAGIC)
        assertEquals("0.csv", SaveStorage.fileName(0))
        assertEquals("0.csv.meta", SaveStorage.metaFileName(0))
    }

    @Test
    fun importShippedSavesSkipsExistingAndInvalid() {
        val playerSlot0 = makeSave(tag = "Player")
        val shippedSlot0 = makeSave(tag = "Shipped0")
        val wrongVersionSlot1 = makeSave(magic = "09A\u0000", tag = "OldVer")
        val shortSlot2 = makeSave(tag = "Short", size = 100)

        val storage = MemorySaveStorage(mapOf(0 to playerSlot0))
        val firstSource = fakeSource(
            mapOf(
                "0.csv" to shippedSlot0,
                "1.csv" to wrongVersionSlot1,
                "2.CSV" to shortSlot2,
            ),
        )
        assertEquals(emptyList(), importShippedSaves(firstSource, storage))
        assertEquals(listOf(0), storage.listSlots())
        assertContentEquals(playerSlot0, assertIs<SaveReadResult.Ok>(storage.read(0)).bytes)

        val validSlot2 = makeSave(tag = "Valid2")
        storage.writeMeta(2, SaveMeta(debugModified = true))
        val secondSource = fakeSource(
            mapOf(
                "0.csv" to shippedSlot0,
                "1.csv" to wrongVersionSlot1,
                "2.CSV" to validSlot2,
            ),
        )
        assertEquals(listOf(2), importShippedSaves(secondSource, storage))
        assertEquals(listOf(0, 2), storage.listSlots())
        assertContentEquals(playerSlot0, assertIs<SaveReadResult.Ok>(storage.read(0)).bytes)
        assertContentEquals(validSlot2, assertIs<SaveReadResult.Ok>(storage.read(2)).bytes)
        assertNull(storage.readMeta(2))
    }

    @Test
    fun newGameClearsDebugModified() {
        val ds = SyntheticBoot.ds().apply {
            w16(SaveChunks.TABLE, 0x634C)
            w16(SaveChunks.TABLE + 2, 2)
            w16(0x634C, 0x1234)
        }
        val assets = object : StrategicAssets {
            override val mapCbm = ByteArray(0)
            override val newGame = byteArrayOf(0, 0)
        }
        val m = GameMachine(ds, SyntheticBoot.assets(), strategic = assets)
        assertFalse(m.debugModified)
        assertEquals(0, m.lineMaxChars)
        m.debugModified = true
        assertTrue(m.debugModified)

        newGame(m)

        assertEquals(0, m.ds.u16(0x634C))
        assertFalse(m.debugModified)
    }
}
