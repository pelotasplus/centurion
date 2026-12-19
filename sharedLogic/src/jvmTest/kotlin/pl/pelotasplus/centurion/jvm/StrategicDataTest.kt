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
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.strategic.PictureCache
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
}
