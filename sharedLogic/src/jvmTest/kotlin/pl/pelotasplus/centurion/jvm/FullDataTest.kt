package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.archive.BlockCodec
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.CopyProtection
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.PlaceRecord
import pl.pelotasplus.centurion.boot.NewGameInit
import pl.pelotasplus.centurion.boot.Places
import pl.pelotasplus.centurion.boot.bootInit
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.GameDataManifest
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.data.Sha256
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.RawPictureDecoder
import pl.pelotasplus.centurion.picture.Rgb
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.picture.SpriteSheetDecoder
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.text.FontLoader
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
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

    @Test
    fun foreignFleetsOnRealDgroup() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ds = OvlDgroup.load(TestData.readGameFile(dir, "OVL0.OVL"))
        NewGameInit.foreignFleets(ds)
        fun hex(at: Int, n: Int) = (at until at + n).joinToString("") { "%02x".format(ds.u8(it)) }
        assertEquals(listOf("0000320000001e01000b6400", "0000000064001b02000c5000", "00001e0000001c03000d6400"), (3..5).map { hex(0x110E + 12 * it, 12) })
        assertEquals(listOf("001e010000008813ffff00635500", "001b02000000401fffff00504600", "001c03000000b80bffff005a5500"), (11..13).map { hex(0xC112 + 14 * it, 14) })
    }

    /**
     * MAIN prologue + ov1:B18A (seed 4) against the slice 67 DS dumps. The capture skipped ROMULUS with a key
     * (box over ROMULUS, slot 1 unmarked, box slot 0 = 382) and ended the box with a key before tick 473
     * (palette phase 3 = 18 steps from 382). Excluded: host/heap/stack/timing/music-cache bytes and Plan 3's.
     */
    @Test
    fun bootInitMatchesSlice67() {
        val dir = TestData.dataDirOrSkip() ?: return
        val re = TestData.reDirOrSkip() ?: return
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL"))
        MainStartup.apply(ds, BootOptions(biosTicks = 4))
        val before = File(re, "captures/slice67/before-init.bin").readBytes()
        val after = File(re, "captures/slice67/after-init.bin").readBytes()
        assertEquals(emptyList(), dsDiff(ds.bytes, before, BEFORE_EXCLUDED), "before-init")
        val m = GameMachine(ds, GameAssets.boot(ready))
        var outcome: BootOutcome? = null
        m.start { outcome = bootInit(m) }
        m.post(GameAction.Confirm)
        m.tick()
        fun keyAt(t: Long) { while (m.timer.now < t - 1) m.tick(); m.post(GameAction.Char('x'.code)); m.tick() }
        keyAt(382)
        keyAt(469)
        assertEquals(BootOutcome.EnterStrategicMap, outcome)
        assertEquals(0x1B0F to 0xE6F9, m.rng.state())
        assertEquals(emptyList(), dsDiff(ds.bytes, after, AFTER_EXCLUDED), "after-init")
        fun compared(ex: List<IntRange>) = (0 until 0x10000).count { i -> ex.none { i in it } }
        println("slice67 DS: ${compared(BEFORE_EXCLUDED)} bytes equal before init, ${compared(AFTER_EXCLUDED)} after")
    }

    /** Title palette phases and the restored box screen against the raw slice 66 captures (Q-BOOT-01). */
    @Test
    fun qBoot01AttractMatchesSlice66() {
        val dir = TestData.dataDirOrSkip() ?: return
        val re = TestData.reDirOrSkip() ?: return
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
        val m = GameMachine(ds, GameAssets.boot(ready))
        var outcome: BootOutcome? = null
        m.start { outcome = bootInit(m) }
        m.post(GameAction.Confirm)
        m.tick()
        val t0 = m.timer.now
        fun shot(name: String) = compareGolden(m.display.screen.toArgb(m.display.dac.toPalette()), File(re, "captures/slice66/screens/$name-raw.png").path)
        for ((i, name) in listOf("03-title-phase1", "04-title-phase2", "05-title-phase3", "06-title-phase4", "07-title-phase0").withIndex()) {
            while (m.timer.now < t0 + 2664 + 5 * i) m.tick()
            assertNull(shot(name), name)
        }
        m.post(GameAction.Char('x'.code))
        while (outcome == null) m.tick()
        assertNull(shot("08-after-restore"))
    }

    private fun dsDiff(ours: ByteArray, theirs: ByteArray, excluded: List<IntRange>): List<String> =
        (0 until 0x10000).filter { i -> ours[i] != theirs[i] && excluded.none { i in it } }
            .map { "%04X ours %02x capture %02x".format(it, ours[it].toInt() and 0xFF, theirs[it].toInt() and 0xFF) }

    private companion object {
        val BEFORE_EXCLUDED = listOf(
            0x3EEA..0x3EEA, // sound device (ov0 0x1B, driver detect); the port sets it in bootInit
            0x9AF0..0x9AF3, // INT 12h memory size (8268)
            0x9B52..0x9B53, // 7E50 allocation
            0xA3BE..0xA433, // C runtime heap, args, environment
            0xC0C8..0xC0C9, // DS segment (843A)
            0xC0E4..0xC0E4, // current DOS drive (017f:1E05)
            0xCA60..0xDFFF, // stack, environment strings
        )
        val AFTER_EXCLUDED = BEFORE_EXCLUDED.filter { 0x3EEA !in it } + listOf(
            0x0042..0x0045, // PIT ticks (Spice86 spends ~40 ticks after the attract)
            0x0086..0x00A1, // saved INT 8/9/24h vectors (9E..A1 = INT 9), 8A tick divider, 8B sound flag copy, 8C..8F loader far pointer
            0x00B8..0x00B9, // Spice86 driver reports y 99 after 066A(160, 100)
            0x00C6..0x00C7, // sound driver init result (5E86)
            0x0254..0x0255, // picture cache slot 0, MAP.CBM (Plan 3)
            0x0684..0x0685, // pointer sprite handle = DS:C0E2 (heap)
            0x6AE2..0x6AE2, // last palette step: capture 468, port 467 (Q-BOOT-08: one tick of drawing latency)
            0x9B48..0x9B55, // glyph blit scratch (8D56), last text drawn by the attract
            0xA694..0xA695, // pointer save-under segment (heap)
            0xA6B0..0xA6BF, // music cache
            0xAC60..0xC05F, // file/LZW buffers
            0xC0A0..0xC0A5, // picture cache descriptor (Plan 3)
            0xC0C6..0xC0CF, // picture cache segment, heap
            0xC0E2..0xC0F7, // sprite set handles (heap)
            0xC108..0xC111, // sprite set handles (heap)
            0xC1D6..0xC1D7, // sprite set handle (heap)
            0xC1DE..0xC1DF, // back buffer segment (heap)
            0xC28A..0xC28B, // INIT2 handle (heap)
        )
    }
}
