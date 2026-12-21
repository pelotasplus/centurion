package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.SaveReadResult
import pl.pelotasplus.centurion.state.SaveWriteResult
import pl.pelotasplus.centurion.state.importShippedSaves
import pl.pelotasplus.centurion.state.u16le
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class ShippedSaveImportTest {
    private fun descriptionOf(bytes: ByteArray): String = buildString {
        for (i in 4 until 52) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) break
            append(b.toChar())
        }
    }

    @Test
    fun importsShippedZeroOneTwoCsv() {
        val dir = TestData.dataDirOrSkip() ?: return
        val source = TestData.source(dir)
        val storage = MemorySaveStorage()

        assertEquals(listOf(0, 1, 2), importShippedSaves(source, storage))
        assertEquals(listOf(0, 1, 2), storage.listSlots())

        val expectedDescriptions = listOf("Falcon2", "Falcon", "Sky")
        val expectedTurns = listOf(37, 44, 76)
        val expectedRanks = listOf(5, 5, 7)

        for (k in 0..2) {
            val expectedBytes = TestData.readGameFile(dir, "$k.CSV")
            val bytes = assertIs<SaveReadResult.Ok>(storage.read(k)).bytes
            assertEquals(SaveChunks.SIZE, bytes.size)
            assertContentEquals(expectedBytes, bytes)
            assertEquals(expectedDescriptions[k], descriptionOf(bytes))
            assertEquals(expectedTurns[k], bytes.u16le(0x5FE))
            assertEquals(expectedRanks[k], bytes[0x5F8].toInt() and 0xFF)
            assertNull(storage.readMeta(k))
        }

        val modifiedSlot1 = assertIs<SaveReadResult.Ok>(storage.read(1)).bytes.copyOf().apply {
            this[4] = 'X'.code.toByte()
        }
        assertEquals(SaveWriteResult.Ok, storage.write(1, modifiedSlot1))

        assertEquals(emptyList(), importShippedSaves(source, storage))
        assertContentEquals(modifiedSlot1, assertIs<SaveReadResult.Ok>(storage.read(1)).bytes)
    }
}
