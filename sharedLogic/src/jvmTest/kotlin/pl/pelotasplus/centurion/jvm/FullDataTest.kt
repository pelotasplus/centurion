package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.archive.BlockCodec
import pl.pelotasplus.centurion.state.OvlDgroup
import kotlin.test.Test
import kotlin.test.assertEquals

class FullDataTest {
    private val archives = listOf("CENT", "MINIT", "MMAP", "BATL", "MGLAD", "MNAVAL", "MNEGO", "MRACE", "NAVL")

    /** Every flags=0x8000 block decodes exactly; CBM pictures and stored-raw CENT/CMAP.BIN are excluded. */
    @Test
    fun allPackedBlocksDecode() {
        val dir = TestData.dataDirOrSkip() ?: return
        var decoded = 0
        val failures = mutableListOf<String>()
        for (name in archives) {
            val archive = Archive.parse(TestData.readGameFile(dir, "$name.DIR"), TestData.readGameFile(dir, "$name.DAT"))
            for (r in archive.records) {
                if (r.name.endsWith(".CBM", ignoreCase = true) || r.flags == 0x0000) continue
                runCatching { BlockCodec.decodePacked(archive.stored(r.name)) }
                    .onSuccess { decoded++ }
                    .onFailure { failures += "$name/${r.name} flags=0x${r.flags.toString(16)}: ${it.message}" }
            }
        }
        assertEquals(emptyList(), failures)
        assertEquals(130, decoded)
    }

    @Test
    fun ovlDgroupRelocatesRealSegmentWords() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ds = OvlDgroup.load(TestData.readGameFile(dir, "OVL0.OVL"))
        assertEquals(0x0FE2, ds.u16(0xA55A))
        assertEquals(0x0FE2, ds.u16(0xA423))
    }
}
