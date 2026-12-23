package pl.pelotasplus.centurion.data

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GameDataLoaderTest {
    private class MemorySource(val files: Map<String, ByteArray>) : DataSource {
        override fun read(name: String) = files[name]
        override fun list() = files.keys.toList()
    }

    private val a = byteArrayOf(1, 2, 3)
    private val b = "hello".encodeToByteArray()
    private val manifest = listOf(
        DataFileSpec("B.DAT", b.size, Sha256.hex(b)),
        DataFileSpec("A.DIR", a.size, Sha256.hex(a)),
    )

    @Test
    fun sha256Vectors() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256.hex("".encodeToByteArray()))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.hex("abc".encodeToByteArray()))
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            Sha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray()),
        )
        assertEquals("cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0", Sha256.hex(ByteArray(1_000_000) { 'a'.code.toByte() }))
        assertEquals(32, Sha256.bytes(byteArrayOf()).size)
        // Padding boundaries: 55 fits one block, 56..64 spill into a second.
        for ((n, hex) in listOf(
            55 to "9f4390f8d30c2dd92ec9f095b65e2b9ae9b0a925a5258e241c9f1e910f734318",
            63 to "7d3e74a05d7db15bce4ad9ec0658ea98e3f06eeecf16b4c6fff2da457ddc2f34",
            64 to "ffe054fe7ae0cb6dc65c3af9b61d5209f439851db43d0ba5997337df154668eb",
        )) assertEquals(hex, Sha256.hex(ByteArray(n) { 'a'.code.toByte() }), "$n")
        assertEquals("60ae23ee1dd9974d2f4036aa646f97b13f1a5a8b6304c31faea05c59cb363c65", Sha256.hex(ByteArray(128) { (0x80 + it).toByte() }))
    }

    @Test
    fun manifestHas19RequiredFiles() {
        val names = GameDataManifest.required.map { it.name }
        assertEquals(19, names.size)
        assertEquals(19, names.toSet().size)
        assertFalse("CENTURIO.EXE" in names)
        val expected = listOf("CENT", "MINIT", "MMAP", "BATL", "MGLAD", "MNAVAL", "MRACE", "NAVL", "MNEGO")
            .flatMap { listOf("$it.DAT", "$it.DIR") } + "OVL0.OVL"
        assertEquals(expected.sorted(), names.sorted())
        assertTrue(GameDataManifest.required.all { it.sha256.matches(Regex("[0-9a-f]{64}")) && it.size > 0 })
    }

    @Test
    fun readyWithUppercaseKeysIgnoringExtrasAndCase() {
        val source = MemorySource(mapOf("b.dat" to b, "A.DIR" to a, "0.CSV" to byteArrayOf(9), "CENTURIO.EXE" to byteArrayOf()))
        val result = assertIs<LoadResult.Ready>(GameDataLoader.validate(source, manifest))
        assertEquals(setOf("A.DIR", "B.DAT"), result.files.keys)
        assertContentEquals(b, result.files["B.DAT"])
    }

    @Test
    fun missingAndWrongAreSortedAndExplained() {
        val m = manifest + DataFileSpec("C.DAT", 1, Sha256.hex(byteArrayOf(0))) + DataFileSpec("0.OVL", 1, Sha256.hex(byteArrayOf(0)))
        val changed = b.copyOf().also { it[0] = 0 }
        val source = MemorySource(mapOf("B.DAT" to changed, "A.DIR" to a + 0))
        val result = assertIs<LoadResult.Invalid>(GameDataLoader.validate(source, m))
        assertEquals(listOf("0.OVL", "C.DAT"), result.missing)
        assertEquals(listOf("A.DIR", "B.DAT"), result.wrong)
        listOf("0.OVL", "C.DAT", "A.DIR", "B.DAT", "game-data/", "--data-dir").forEach { assertTrue(it in result.message, it) }
    }

    @Test
    fun emptySourceIsInvalidNotCrash() {
        val result = assertIs<LoadResult.Invalid>(GameDataLoader.validate(MemorySource(emptyMap())))
        assertEquals(19, result.missing.size)
        assertEquals(GameDataManifest.required.map { it.name }.sorted(), result.missing)
        assertEquals(emptyList(), result.wrong)
    }
}
