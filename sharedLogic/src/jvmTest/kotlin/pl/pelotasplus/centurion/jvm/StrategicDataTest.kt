package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.archive.BlockCodec
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.bootInit
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.data.Sha256
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.Display
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.PictureCache
import pl.pelotasplus.centurion.strategic.coast
import pl.pelotasplus.centurion.strategic.floodFill
import pl.pelotasplus.centurion.strategic.mood
import pl.pelotasplus.centurion.strategic.romanNumeral
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Save chunk table (OVL DS:5BDE, listing "THE SAVE FILES"), CENT NEWGAME.LZW, 0.CSV and slice15 DS dumps. */
class StrategicDataTest {
    private fun ready(dir: File) = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))

    private fun newgame(ready: LoadResult.Ready): ByteArray =
        BlockCodec.decodePacked(Archive.parse(ready.files.getValue("CENT.DIR"), ready.files.getValue("CENT.DAT")).stored("NEWGAME.LZW"))

    private fun ovlDs(ready: LoadResult.Ready) = OvlDgroup.load(ready.files.getValue("OVL0.OVL"))

    /** As BootStateTest: seed 4, Enter at tick 100, run until ov1:B18A (incl. B397(3..5)) hands off. */
    private fun bootDs(ready: LoadResult.Ready): DsImage {
        val ds = ovlDs(ready).also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
        val m = GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready))
        var outcome: BootOutcome? = null
        m.start { outcome = bootInit(m) }
        while (m.ticks < 99) m.tick()
        m.post(GameAction.Confirm)
        m.tick()
        while (outcome == null) m.tick()
        assertEquals(BootOutcome.EnterStrategicMap, outcome)
        return ds
    }

    private fun assertDiffersOnlyInDescription(newgame: ByteArray, gathered: ByteArray) {
        assertEquals(newgame.size, gathered.size)
        val diff = newgame.indices.filter { newgame[it] != gathered[it] }
        assertTrue(diff.isNotEmpty() && diff.all { it in 4..11 }, "diff at $diff")
    }

    @Test
    fun chunkTableFromOvl() {
        val dir = TestData.dataDirOrSkip() ?: return
        val table = SaveChunks.table(ovlDs(ready(dir)))
        val expected = listOf(
            0x5B0E to 4, 0xA8F0 to 48, 0x048E to 4, 0x526C to 864, 0x1918 to 240, 0x110E to 72, 0xC112 to 196,
            0x7E3E to 100, 0x5971 to 1, 0x634E to 1, 0x634A to 2, 0x594A to 2, 0x634C to 2, 0x8BA6 to 1,
            0x154C to 4, 0x154A to 2, 0x1A1C to 144, 0x87EE to 3, 0xC082 to 28, 0xC0F8 to 16, 0x0ED4 to 3,
            0x0ED8 to 4, 0x5FC0 to 1, 0x0EDC to 38,
        )
        assertEquals(expected, table)
        assertEquals(SaveChunks.SIZE, table.sumOf { it.second })
    }

    @Test
    fun newgameAndBootGather() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ready = ready(dir)
        val ng = newgame(ready)
        assertEquals(SaveChunks.SIZE, ng.size)
        // Plan: sha256 a5542c46…240c; full value computed from the decoded NEWGAME.LZW.
        assertEquals("a5542c460d10fbcdf89121ca8bd68559a95fcf9ebe422803e474bb012d19240c", Sha256.hex(ng))
        assertEquals("New Game", ng.copyOfRange(4, 12).decodeToString())
        assertDiffersOnlyInDescription(ng, SaveChunks.gather(bootDs(ready)))
    }

    @Test
    fun slice15Gathers() {
        val dir = TestData.dataDirOrSkip() ?: return
        val re = TestData.reDirOrSkip() ?: return
        val ready = ready(dir)
        fun panel(name: String) = DsImage(File(re, "captures/slice15/panels/$name.bin").readBytes())
        assertDiffersOnlyInDescription(newgame(ready), SaveChunks.gather(panel("map-new")))
        assertContentEquals(TestData.readGameFile(dir, "0.CSV"), SaveChunks.gather(panel("0csv-map")))
    }

    @Test
    fun newgameState() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ready = ready(dir)
        val ds = ovlDs(ready).also { SaveChunks.scatter(it, newgame(ready)) }
        val s = GameState(ds)
        assertEquals(listOf(4) + List(26) { 0 }, (0 until 27).map { s.provinceStatus(it) })
        assertTrue(s.anyProvinceOwned())
        assertTrue(s.legionActive(0))
        assertEquals(0, s.legionLoc(0))
        assertEquals(List(11) { false }, (1..11).map { s.legionActive(it) })
        assertEquals(List(3) { false }, (0..2).map { s.fleetActive(it) })
        assertEquals(listOf(30, 27, 28), (3..5).map { s.fleetLoc(it) })
        assertEquals(List(3) { true }, (11..13).map { s.armyActive(it) })
        assertEquals(0, s.rank)
        assertEquals(1, s.popularity)
        assertEquals(20, s.treasury)
        assertEquals(1, s.prestige)
        assertEquals(0, s.turn)
        assertEquals(listOf(0, 0, 0, 0), s.difficulty)
    }

    @Test
    fun save0State() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ds = ovlDs(ready(dir)).also { SaveChunks.scatter(it, TestData.readGameFile(dir, "0.CSV")) }
        val s = GameState(ds)
        assertEquals(listOf(8, 7, 10), (0..2).map { s.legionLoc(it) })
        assertEquals(33, s.fleetLoc(0))
        assertFalse(s.fleetActive(5))
        assertTrue(s.armyActive(0))
        assertEquals(1, s.armyLoc(0))
        assertEquals(37, s.turn)
        assertEquals(setOf(0, 3, 4, 7, 8, 9, 10, 11, 12, 13, 14, 15, 21, 24, 26), (0 until 27).filter { s.provinceStatus(it) != 0 }.toSet())
    }

    /** ov1:B336 loads slot 0: handle DS:0254 = 0xFFFF, as in slice15 map-new.bin. */
    @Test
    fun bootLoadsTheMap() {
        val dir = TestData.dataDirOrSkip() ?: return
        assertEquals(0xFFFF, bootDs(ready(dir)).u16(0x0254))
        val re = TestData.reDirOrSkip() ?: return
        assertEquals(0xFFFF, DsImage(File(re, "captures/slice15/panels/map-new.bin").readBytes()).u16(0x0254))
    }

    /** chani "THE PICTURE CACHE": MAP.CBM (319,199) is 105 for 111 (tools/mapview.py, 64,000/64,000). */
    @Test
    fun Q_GFX_01_mapLastPixel() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ready = ready(dir)
        val ds = ovlDs(ready)
        val tables = PaletteTables.fromDs(ds)
        val src = GameAssets.strategic(ready)
        val map = PictureCache(ds, tables, src).apply { ensure(0) }.map
        assertEquals(320, map.width)
        assertEquals(200, map.height)
        val nib = CbmDecoder.decode(src.mapCbm, tables)
        val last = 320 * 200 - 1
        assertEquals(105, map.pixels[last].toInt() and 0xFF)
        assertEquals(111, tables.map(nib.tableIndex, nib.pixels[last].toInt()))
        for (i in 0 until last) assertEquals(tables.map(nib.tableIndex, nib.pixels[i].toInt()), map.pixels[i].toInt() and 0xFF, "pixel $i")
    }

    /**
     * `ov4:BDC3` loads MRACE/RACEEST.CBM into slot 3; the gallery copies it to (0, 130) (`017f:8790`), so its last
     * pixel (319, 69) is (319, 199) of slice17 gallery-vga.bin: 54 for 44 (chani "THE PICTURE CACHE").
     */
    @Test
    fun Q_GFX_01_raceEstLastPixel() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ready = ready(dir)
        val ds = ovlDs(ready)
        val raceEst = PictureCache(ds, PaletteTables.fromDs(ds), GameAssets.strategic(ready)).apply { ensure(3) }.raceEst
        assertEquals(320, raceEst.width)
        assertEquals(70, raceEst.height)
        assertEquals(54, raceEst.pixels[69 * 320 + 319].toInt() and 0xFF)
        val re = TestData.reDirOrSkip() ?: return
        val vga = File(re, "captures/slice17/panels/gallery-vga.bin").readBytes()
        assertEquals(54, vga[199 * 320 + 319].toInt() and 0xFF)
    }

    /**
     * docs/quirks.md Q-MAP-01: the 27 seeds at DS:3C52 (listing "THE OUTLINE", read from OVL0.OVL) filled in
     * order with colour 9 on MAP.CBM; max ring use 8 (500-point ring).
     */
    @Test
    fun Q_MAP_01_counts() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ready = ready(dir)
        val ds = ovlDs(ready)
        val tables = PaletteTables.fromDs(ds)
        val seeds = (0 until 27).map { ds.u16(0x3C52 + 4 * it) to ds.u16(0x3C52 + 4 * it + 2) }
        assertEquals(
            listOf(
                97 to 96, 119 to 153, 286 to 135, 164 to 114, 72 to 58, 313 to 59, 281 to 102, 203 to 88, 264 to 75,
                225 to 104, 270 to 102, 127 to 73, 96 to 14, 141 to 72, 198 to 60, 46 to 118, 107 to 157, 240 to 163,
                297 to 108, 298 to 80, 313 to 52, 151 to 143, 109 to 115, 42 to 4, 95 to 99, 235 to 0, 159 to 0,
            ),
            seeds,
        )
        // Clip as in slice15 map-new.bin: DS:9B24 = 0xFFFF, DS:C0DA..C0E0 = (0, 0, 319, 199).
        ds.w16(0x9B24, 0xFFFF); ds.w16(0xC0DA, 0); ds.w16(0xC0DC, 0); ds.w16(0xC0DE, 319); ds.w16(0xC0E0, 199)
        val g = Gfx(ds, Display(), tables)
        g.targetBack()
        g.sprite(PictureCache(ds, tables, GameAssets.strategic(ready)).apply { ensure(0) }.map, 0, 0)
        // Listing "THE OUTLINE": seeds sit on the coastline, CMAP 104.
        assertEquals(List(27) { 104 }, seeds.map { (x, y) -> g.getPixel(x, y) })
        val stats = seeds.map { (x, y) -> g.floodFill(x, y, 9) }
        assertEquals(
            listOf(328, 207, 259, 276, 285, 68, 111, 127, 166, 192, 140, 148, 517, 179, 161, 268, 207, 172, 157, 126, 316, 64, 90, 481, 147, 346, 411),
            stats.map { it.written },
        )
        assertEquals(8, stats.maxOf { it.maxRing })
    }

    /**
     * `2A07` on slice15 map-new.bin: `DS:50EC` first neighbours
     * [32,30,27,28,35,19,27,36,36,28,27,0,35,31,36,33,33,29,2,5,36,31,32,35,33,36,36], land for 5, 11, 18, 19.
     * `6C26`: Italia 0 - 10 + 10 = 0 ("The people are Rebellious", 03-italia-panel-raw.png); gaul.bin Gallia 32 - 51 + 100 = 81.
     */
    @Test
    fun coastAndMood() {
        val re = TestData.reDirOrSkip() ?: return
        fun panel(name: String) = GameState(DsImage(File(re, "captures/slice15/panels/$name.bin").readBytes()))
        val map = panel("map-new")
        assertEquals(setOf(5, 11, 18, 19), (0 until 27).filter { map.coast(it) == 0xFF }.toSet())
        assertEquals(listOf(32, 30, 27, 28, 35), (0..4).map { map.coast(it) })
        assertEquals(0, map.mood(0))
        assertEquals(3, panel("gaul").mood(4))
    }

    /** `6738` on the OVL tables `DS:4F82` / `4F6E` / `4F5A`, "OOPS" at `4F54` (listing "numerals, 017f:6738"). */
    @Test
    fun romanNumeralsFromOvl() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ds = ovlDs(ready(dir))
        val expected = mapOf(1 to "I", 4 to "IV", 9 to "IX", 14 to "XIV", 999 to "CMXCIX", 1000 to "OOPS", 0 to "")
        for ((n, roman) in expected) {
            assertEquals(roman, romanNumeral(ds, n), "n=$n")
            assertEquals(roman, ds.cstr(0xC072), "C072 n=$n")
        }
    }

    /** Commanders `DS:1A1C + 6c` (chani "THE COMMANDERS"): name pointer, state at `+4`, on slice15 legion-command.bin. */
    @Test
    fun commanders() {
        capture("slice15/panels/legion-command.bin")?.let { ds ->
            val s = GameState(ds)
            assertEquals("Scipio Africanus", s.commanderName(0))
            assertEquals("Fabius Hirrus", s.commanderName(12))
            assertEquals(listOf(0) + List(23) { 1 }, (0 until GameState.COMMANDER_COUNT).map { s.commanderState(it) })
        }
    }
}
