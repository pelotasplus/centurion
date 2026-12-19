package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.archive.BlockCodec
import pl.pelotasplus.centurion.boot.CopyProtection
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.PlaceRecord
import pl.pelotasplus.centurion.boot.Places
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.GameDataManifest
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.data.Sha256
import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.RawPictureDecoder
import pl.pelotasplus.centurion.picture.Rgb
import pl.pelotasplus.centurion.picture.SpriteSheetDecoder
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.text.FontLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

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
                assertEquals(0x8000, r.flags, "$name/${r.name}")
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
        for (i in OvlDgroup.LENGTH until 0x10000) assertEquals(0, ds.u8(i), "tail at 0x${i.toString(16)}")
        assertEquals(0xEAEA to 0x4747, Rng(ds).state())
    }

    private fun archive(dir: java.io.File, name: String) =
        Archive.parse(TestData.readGameFile(dir, "$name.DIR"), TestData.readGameFile(dir, "$name.DAT"))

    @Test
    fun paletteAndTablesParse() {
        val dir = TestData.dataDirOrSkip() ?: return
        val cmap = archive(dir, "CENT").stored("CMAP.BIN")
        assertEquals(750, cmap.size)
        assertEquals(Rgb(65, 16, 16), Palette.parseCmap(cmap).rgb(89))
        val tables = PaletteTables.fromDs(OvlDgroup.load(TestData.readGameFile(dir, "OVL0.OVL")))
        assertEquals(33, tables.count)
        val union = (0 until 33).flatMap { t -> (0..15).map { tables.map(t, it) } }.toSortedSet()
        assertEquals((0 until 250).toSortedSet(), union)
        assertEquals(108, tables.map(10, 1))
    }

    @Test
    fun allCbmPicturesDecode() {
        val dir = TestData.dataDirOrSkip() ?: return
        val tables = PaletteTables.fromDs(OvlDgroup.load(TestData.readGameFile(dir, "OVL0.OVL")))
        var count = 0
        var unpacked = 0L
        var pixels = 0L
        for (name in archives) {
            val archive = archive(dir, name)
            for (r in archive.records.filter { it.name.endsWith(".CBM", ignoreCase = true) }) {
                val p = CbmDecoder.decode(archive.stored(r.name), tables)
                count++
                unpacked += (p.width + 1) / 2 * p.height
                pixels += p.pixels.size
                assertTrue(p.tableIndex < 33 && p.key < 16 && p.pixels.all { it in 0..15 })
            }
        }
        assertEquals(82, count)
        assertEquals(557_365L, unpacked)
        assertEquals(1_114_679L, pixels)
        val title = CbmDecoder.decode(archive(dir, "MINIT").stored("TITLE.CBM"), tables)
        assertEquals(313, title.width)
        assertEquals(313 * 51, title.pixels.size)
        assertEquals(-4 to -10, title.hotX to title.hotY)
    }

    @Test
    fun rawWorldAndGalleysDecode() {
        val dir = TestData.dataDirOrSkip() ?: return
        for ((name, block) in listOf("MINIT" to "WORLD.LZW", "NAVL" to "GALLEYS.LZW")) {
            val p = RawPictureDecoder.decode(BlockCodec.decodePacked(archive(dir, name).stored(block)))
            assertEquals(64_000, p.pixels.size)
            assertTrue(p.pixels.all { (it.toInt() and 0xFF) < 250 })
        }
    }

    /** Each *HDR.LZW indexes its *DAT.LZW: offsets run back to back from 0 and end exactly at the DAT size. */
    @Test
    fun allSpriteSheetsDecodeAndTileTheirDat() {
        val dir = TestData.dataDirOrSkip() ?: return
        var pairs = 0
        var sprites = 0
        for (name in archives) {
            val archive = archive(dir, name)
            for (r in archive.records.filter { it.name.endsWith("HDR.LZW", ignoreCase = true) }) {
                val prefix = r.name.dropLast(7)
                assertEquals(0x8000, r.flags, "$name/${r.name}")
                assertEquals(0x8000, archive.record(prefix + "DAT.LZW")?.flags, "$name/${prefix}DAT.LZW")
                val hdr = BlockCodec.decodePacked(archive.stored(r.name))
                val dat = BlockCodec.decodePacked(archive.stored(prefix + "DAT.LZW"))
                val sheet = SpriteSheetDecoder.decode(hdr, dat)
                assertEquals(hdr.size / 14, sheet.size)
                var next = 0
                for ((i, p) in sheet.withIndex()) {
                    val at = hdr.u16(i * 14 + 10) - 2
                    assertEquals(next, at, "$name/$prefix #$i")
                    assertEquals(0, hdr.u16(i * 14 + 12), "$name/$prefix #$i segment")
                    assertEquals((p.width + 1) / 2, hdr[i * 14 + 6].toInt() and 0xFF)
                    assertTrue(p.usesPaletteTable && p.tableIndex < 33 && p.key < 16 && p.pixels.all { it in 0..15 })
                    next = at + (p.width + 1) / 2 * p.height
                }
                assertEquals(dat.size, next, "$name/$prefix")
                pairs++
                sprites += sheet.size
            }
        }
        assertEquals(38, pairs)
        assertEquals(979, sprites)
    }

    private fun ByteArray.u16(at: Int) = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)

    @Test
    fun realDataMatchesManifest() {
        val dir = TestData.dataDirOrSkip() ?: return
        val result = GameDataLoader.validate(TestData.source(dir))
        val ready = assertIs<LoadResult.Ready>(result, (result as? LoadResult.Invalid)?.message)
        assertEquals(GameDataManifest.required.map { it.name }.toSet(), ready.files.keys)
    }

    @Test
    fun bootAssetsLoad() {
        val dir = TestData.dataDirOrSkip() ?: return
        val a = GameAssets.boot(assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir))))
        assertEquals(750, a.cmap.size)
        assertEquals(1320, a.places.size)
        assertEquals(320 to 200, a.romulus.width to a.romulus.height)
        assertEquals(313 to 51, a.title.width to a.title.height)
        assertEquals(64000, a.world.pixels.size)
        assertEquals(listOf(4, 14, 4), listOf(a.mmenu.size, a.init.size, a.init2.size))
    }

    @Test
    fun fontsParseFromOvlDgroup() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ds = OvlDgroup.load(TestData.readGameFile(dir, "OVL0.OVL"))
        for ((desc, expected) in listOf(
            FontLoader.FONT0_DESCRIPTOR_DS to listOf(0x9C9C, 0x9CFC, 0x9D5C, 8, 3, 1, 0),
            FontLoader.FONT1_DESCRIPTOR_DS to listOf(0xA0B4, 0xA114, 0xA174, 6, 2, 1, 0),
        )) {
            assertEquals(expected, listOf(ds.u16(desc), ds.u16(desc + 2), ds.u16(desc + 4)) + (6..9).map { ds.u8(desc + it) })
            val f = FontLoader.load(ds, desc)
            assertEquals(expected.drop(3), listOf(f.height, f.leading, f.extra, f.rowShift))
        }
        val f = FontLoader.load(ds, FontLoader.FONT0_DESCRIPTOR_DS)
        val a = f.glyphIndex('A')
        assertEquals(4, f.widths[a])
        val rows = (0 until 8).map { r -> (0 until 4).joinToString("") { if (f.row(a, r) and (0x80 shr it) != 0) "#" else "." } }
        assertEquals(listOf(".##.", "#..#", "#..#", "####", "#..#", "#..#", "#..#", "...."), rows)
        assertEquals(5, f.widths[f.glyphIndex('#')])
        assertEquals(3, f.widths[f.glyphIndex(' ')])
        assertEquals(listOf(1, 2, 3), "Ayg".map { f.yOffsets[f.glyphIndex(it)] })
    }

    @Test
    fun placesAndCopyProtectionPrompts() {
        val dir = TestData.dataDirOrSkip() ?: return
        val decoded = BlockCodec.decodePacked(archive(dir, "CENT").stored("PLACES.LZW"))
        assertEquals("8c088b1bb4dff915bcf41a949c4238dc114f651d516b84ddee024feaab709067", Sha256.hex(decoded))
        val places = Places.parse(decoded)
        assertEquals(66, places.size)
        assertEquals(listOf(13, 17, 23, 13), (0..3).map { k -> places.count { it.flags and 15 == k } })
        assertEquals(listOf(7, 7, 10, 9, 1, 1, 31), (0..6).map { d -> places.count { it.flags shr 4 == d } })
        assertTrue(places.none { it.province == 25 })
        assertEquals(PlaceRecord(2, 0x11, "Thebae"), places[65])
        assertEquals(PlaceRecord(6, 0x60, "Antiochia"), places[53])
        assertEquals(PlaceRecord(0, 0x60, "Rome"), places[0])
        val ds = OvlDgroup.load(TestData.readGameFile(dir, "OVL0.OVL"))
        for ((n, text, sha) in listOf(
            Triple(65, "What is the Southern City in the\nprovince of Aegyptus?", "8f3251cd3f9cea5a23a5a2281e8bbded41105d8fde25cea873d53ff07baf330a"),
            Triple(53, "What is the Capital in the\nprovince of Syria?", "4e9ee61def4c1fb30c3396a77f8737354264d2ebf7ed351c94fbd7bec4e34327"),
            Triple(0, "What is the Capital in the\nprovince of Italia?", "e99105144075fc12559a95d23712a0c695c47e5e4ff4618d382c30f5049f901e"),
        )) {
            val prompt = CopyProtection.prompt(ds, places[n])
            assertEquals(text, prompt)
            assertEquals(sha, Sha256.hex(prompt.toByteArray(Charsets.ISO_8859_1)))
        }
    }

    @Test
    fun qBoot03RitualOnRealDgroup() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ds = OvlDgroup.load(TestData.readGameFile(dir, "OVL0.OVL")).apply { w16(0x9B26, 2) }
        CopyProtection.ritual(ds)
        assertEquals(listOf("mnego", "mrace", "mglad", "mmap", "mnaval", "minit", "batl"), (0 until 7).map { ds.cstr(ds.u16(0x6420 + 2 * it)) })
        assertEquals(List(5) { 0xEA } + 0, (0x6444..0x6449).map { ds.u8(it) })
    }
}
