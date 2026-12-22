package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.race.DUST_CLIP_MASK
import pl.pelotasplus.centurion.race.MED_SEQ0_FRAMES
import pl.pelotasplus.centurion.race.MED_SEQ0_XY
import pl.pelotasplus.centurion.race.MED_SEQ1_FRAMES
import pl.pelotasplus.centurion.race.MED_SEQ1_XY
import pl.pelotasplus.centurion.race.MENU_BET
import pl.pelotasplus.centurion.race.MENU_CHARIOT
import pl.pelotasplus.centurion.race.MENU_PREP
import pl.pelotasplus.centurion.race.MENU_SKUL
import pl.pelotasplus.centurion.race.MOUSE_PREV_X
import pl.pelotasplus.centurion.race.MOUSE_PREV_Y
import pl.pelotasplus.centurion.race.NODE_CHILD
import pl.pelotasplus.centurion.race.NODE_NEXT
import pl.pelotasplus.centurion.race.NODE_SPRITE
import pl.pelotasplus.centurion.race.NODE_VISIBLE
import pl.pelotasplus.centurion.race.PARADE_THRESH
import pl.pelotasplus.centurion.race.RACE_CARD_XY
import pl.pelotasplus.centurion.race.RACE_COLORS
import pl.pelotasplus.centurion.race.RACE_EST_POS
import pl.pelotasplus.centurion.race.RACE_FIN
import pl.pelotasplus.centurion.race.RACE_FULL_RECT
import pl.pelotasplus.centurion.race.RACE_GALLERY_LOADED
import pl.pelotasplus.centurion.race.RACE_LAST_ROLL_TURN
import pl.pelotasplus.centurion.race.RACE_MSG_PTRS
import pl.pelotasplus.centurion.race.RACE_NODE_VISIBLE
import pl.pelotasplus.centurion.race.RACE_POS
import pl.pelotasplus.centurion.race.RACE_SHEET_PTR
import pl.pelotasplus.centurion.race.RACE_SKILL_BASE
import pl.pelotasplus.centurion.race.RACE_SPRITE_SETS
import pl.pelotasplus.centurion.race.RACE_TRACK_PTR
import pl.pelotasplus.centurion.race.RACE_TREES
import pl.pelotasplus.centurion.race.RACE_VIEW_RECT
import pl.pelotasplus.centurion.race.RACE_WAYPOINTS
import pl.pelotasplus.centurion.race.RACE_YESNO_BET
import pl.pelotasplus.centurion.race.RaceAssets
import pl.pelotasplus.centurion.race.T_BODY_SPRITE
import pl.pelotasplus.centurion.race.T_C
import pl.pelotasplus.centurion.race.T_COST
import pl.pelotasplus.centurion.race.T_HIT_C
import pl.pelotasplus.centurion.race.T_HIT_H
import pl.pelotasplus.centurion.race.T_HORSE
import pl.pelotasplus.centurion.race.T_ODDS
import pl.pelotasplus.centurion.race.T_PLACE_S
import pl.pelotasplus.centurion.race.T_RAM
import pl.pelotasplus.centurion.race.T_RECTS
import pl.pelotasplus.centurion.race.T_TURNLOSS
import pl.pelotasplus.centurion.race.T_WRECK_OFFS
import pl.pelotasplus.centurion.race.T_WRECK_SPRITE
import pl.pelotasplus.centurion.race.TrackTable
import pl.pelotasplus.centurion.race.assignSprites
import pl.pelotasplus.centurion.race.buildTrackTable
import pl.pelotasplus.centurion.race.freeGallery
import pl.pelotasplus.centurion.race.loadGallery
import pl.pelotasplus.centurion.race.raceAcc
import pl.pelotasplus.centurion.race.raceAct
import pl.pelotasplus.centurion.race.raceCdmg
import pl.pelotasplus.centurion.race.raceFin
import pl.pelotasplus.centurion.race.raceHorse
import pl.pelotasplus.centurion.race.raceLap
import pl.pelotasplus.centurion.race.raceLat
import pl.pelotasplus.centurion.race.raceOrder
import pl.pelotasplus.centurion.race.racePos
import pl.pelotasplus.centurion.race.racePrevPos
import pl.pelotasplus.centurion.race.raceProv
import pl.pelotasplus.centurion.race.raceRegen
import pl.pelotasplus.centurion.race.raceSkid
import pl.pelotasplus.centurion.race.raceSpd
import pl.pelotasplus.centurion.race.raceState
import pl.pelotasplus.centurion.race.raceTop
import pl.pelotasplus.centurion.race.raceType
import pl.pelotasplus.centurion.race.raceVel
import pl.pelotasplus.centurion.race.raceVy
import pl.pelotasplus.centurion.race.raceWrk
import pl.pelotasplus.centurion.race.setRaceAcc
import pl.pelotasplus.centurion.race.setRaceAct
import pl.pelotasplus.centurion.race.setRaceCdmg
import pl.pelotasplus.centurion.race.setRaceFin
import pl.pelotasplus.centurion.race.setRaceHorse
import pl.pelotasplus.centurion.race.setRaceLap
import pl.pelotasplus.centurion.race.setRaceLat
import pl.pelotasplus.centurion.race.setRaceOrder
import pl.pelotasplus.centurion.race.setRacePos
import pl.pelotasplus.centurion.race.setRacePrevPos
import pl.pelotasplus.centurion.race.setRaceProv
import pl.pelotasplus.centurion.race.setRaceRegen
import pl.pelotasplus.centurion.race.setRaceSkid
import pl.pelotasplus.centurion.race.setRaceSpd
import pl.pelotasplus.centurion.race.setRaceState
import pl.pelotasplus.centurion.race.setRaceTop
import pl.pelotasplus.centurion.race.setRaceType
import pl.pelotasplus.centurion.race.setRaceVel
import pl.pelotasplus.centurion.race.setRaceVy
import pl.pelotasplus.centurion.race.setRaceWrk
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.StrategicAssets
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class RaceDataTest {
    private fun ready(): LoadResult.Ready? {
        val dir = TestData.dataDirOrSkip() ?: return null
        return assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
    }

    private fun ovlDs(ready: LoadResult.Ready) = OvlDgroup.load(ready.files.getValue("OVL0.OVL"))

    private fun capture(re: File, path: String) = DsImage(File(re, "captures/$path").readBytes())

    private fun DsImage.bytesAt(at: Int, n: Int) = List(n) { u8(at + it) }
    private fun DsImage.signedAt(at: Int, n: Int) = List(n) { s8(at + it) }
    private fun DsImage.wordsAt(at: Int, n: Int) = List(n) { s16(at + 2 * it) }
    private fun size(p: Picture) = p.width to p.height

    /** Records every MRACE block asked for. */
    private class Recorder(private val real: StrategicAssets) : StrategicAssets {
        val asked = mutableListOf<String>()
        override val mapCbm get() = real.mapCbm
        override val newGame get() = real.newGame
        override fun mrace(name: String): ByteArray {
            asked += name
            return real.mrace(name)
        }
    }

    // ------------------------------------------------------------------ MRACE

    /** Names, stored sizes and sprite sizes from `tools/cndat.py list MRACE` and `tools/sprites.py list MRACE *`. */
    @Test
    fun allFourteenMraceBlocksUnpack() {
        val ready = ready() ?: return
        val archive = Archive.parse(ready.files.getValue("MRACE.DIR"), ready.files.getValue("MRACE.DAT"))
        assertEquals(
            mapOf(
                "CN3A.LZW" to 967, "CN3B.LZW" to 3145,
                "LAPSDAT.LZW" to 375, "LAPSHDR.LZW" to 55, "MEDDAT.LZW" to 4674, "MEDHDR.LZW" to 260,
                "RACE2DAT.LZW" to 7467, "RACE2HDR.LZW" to 230, "RACEDAT.LZW" to 10125, "RACEHDR.LZW" to 750,
                "CIRCUS.CBM" to 5171, "GALLERY1.CBM" to 9410, "GALLERY2.CBM" to 3338, "RACEEST.CBM" to 3338,
            ),
            archive.records.associate { it.name to it.size },
        )
        assertEquals(14, archive.records.size)
        val assets = GameAssets.strategic(ready)
        assertEquals(1386, assets.mraceBlock("CN3A.LZW").size)
        assertEquals(6469, assets.mraceBlock("CN3B.LZW").size)

        val m = GameMachine(ovlDs(ready), GameAssets.boot(ready), strategic = assets)
        val race = RaceAssets.load(m)
        assertEquals(320 to 61, size(race.circus))
        assertEquals(320 to 130, size(race.gallery.gallery1))
        assertEquals(320 to 70, size(race.gallery.raceEst))
        assertEquals(listOf(92, 25, 4, 30), listOf(race.race, race.gallery.race2, race.laps, race.med).map { it.size })
        assertEquals(listOf(12 to 13, 12 to 13, 12 to 13), race.race.take(3).map(::size))
        assertEquals(listOf(0 to 1, -1 to 1, -2 to 1), race.race.take(3).map { it.hotX to it.hotY })
        assertEquals(11 to 29, size(race.gallery.race2[0]))
        assertEquals(listOf(59 to 11, 16 to 14, 15 to 14, 12 to 14), race.laps.map(::size))
        assertEquals(listOf(30 to 28, 29 to 27, 23 to 31), race.med.take(3).map(::size))
    }

    /** `ov4:BC15` then `ov4:BDA4` then `ov4:C310`; GALLERY2 and the songs are never asked for. */
    @Test
    fun raceLoadAsksForEveryRaceBlockAndLinksTheSheet() {
        val ready = ready() ?: return
        val src = Recorder(GameAssets.strategic(ready))
        val m = GameMachine(ovlDs(ready), GameAssets.boot(ready), strategic = src)
        assertEquals(0, m.ds.u16(RACE_SHEET_PTR))
        RaceAssets.load(m)
        assertEquals(
            listOf(
                "RACEHDR.LZW", "RACEDAT.LZW", "LAPSHDR.LZW", "LAPSDAT.LZW", "MEDHDR.LZW", "MEDDAT.LZW",
                "RACEEST.CBM", "GALLERY1.CBM", "RACE2HDR.LZW", "RACE2DAT.LZW", "CIRCUS.CBM",
            ),
            src.asked,
        )
        assertEquals(0xD000, m.ds.u16(RACE_SHEET_PTR))
        assertEquals(0xD000 + 14 * 13, m.ds.u16(0x837C + NODE_SPRITE))
        assertEquals(0xFFFF, m.ds.u16(RACE_GALLERY_LOADED))
    }

    /** `ov4:DF58`: the victory parade loads the gallery alone. */
    @Test
    fun loadGalleryLeavesTheRaceAlone() {
        val ready = ready() ?: return
        val src = Recorder(GameAssets.strategic(ready))
        val ds = ovlDs(ready)
        val m = GameMachine(ds, GameAssets.boot(ready), strategic = src)
        val before = ds.bytes.copyOf()
        val g = loadGallery(m)
        assertEquals(listOf("RACEEST.CBM", "GALLERY1.CBM", "RACE2HDR.LZW", "RACE2DAT.LZW"), src.asked)
        val changed = before.indices.filter { before[it] != ds.bytes[it] }
        assertEquals(listOf(0x026C, 0x026D, 0xC364, 0xC365), changed)
        freeGallery(ds)
        assertEquals(0, ds.u16(RACE_GALLERY_LOADED))
        // Slot 3 is evicted when the map comes back; the assets keep their own picture.
        m.pictures.ensure(0)
        assertFailsWith<IllegalStateException> { m.pictures.raceEst }
        assertEquals(320 to 70, size(g.raceEst))
    }

    // ------------------------------------------------------------------ OVL0 tables

    /** Values as `tools/race.py tables` / `tables-verify` read them from OVL0. */
    @Test
    fun ovl0RaceTables() {
        val ds = ovlDs(ready() ?: return)
        assertEquals(listOf(4, 10, 1, 15), ds.wordsAt(RACE_COLORS, 4))
        assertEquals(listOf(40, 30, 20), ds.bytesAt(T_HORSE, 3))
        assertEquals(listOf(20, 33, 50), ds.bytesAt(T_RAM, 3))
        assertEquals(listOf(1, 2, 3), ds.bytesAt(T_ODDS, 3))
        assertEquals(listOf(5, 10, 20), ds.bytesAt(T_COST, 3))
        assertEquals(listOf(10, 15, 20), ds.bytesAt(T_C, 3))
        assertEquals(listOf(8, 4, 0, -2), ds.signedAt(T_PLACE_S, 4))
        assertEquals(
            listOf(10, 15, 20, 25, 30, 35, 40, 45, 50, 55, 55, 60, 65, 70, 75, 75, 75, 75, 75, 75),
            ds.bytesAt(T_TURNLOSS, 20),
        )
        assertEquals(
            listOf(
                42, 0, 45, 31, 42, 31, 45, 46, -4, 31, -1, 46,
                -4, 0, -1, 31, 0, -2, 41, -1, 0, 47, 41, 48,
            ),
            ds.wordsAt(T_RECTS, 24),
        )
        assertEquals(listOf(0, 0, 41, 31), ds.wordsAt(T_HIT_H, 4))
        assertEquals(listOf(0, 31, 41, 46), ds.wordsAt(T_HIT_C, 4))
        assertEquals(listOf(28, 24, 20), ds.bytesAt(T_BODY_SPRITE, 3))
        assertEquals(listOf(46, 39, 32), ds.bytesAt(T_WRECK_SPRITE, 3))
        assertEquals(listOf(0x8054, 0x8046, 0x8038), List(3) { ds.u16(T_WRECK_OFFS + 2 * it) })
        assertEquals(listOf(0, 61, 319, 170), ds.wordsAt(RACE_VIEW_RECT, 4))
        assertEquals(listOf(0, 0, 319, 199), ds.wordsAt(RACE_FULL_RECT, 4))
        assertEquals(listOf(0, 130), ds.wordsAt(RACE_EST_POS, 2))
        // The pose index runs past the 5 thresholds to 8, over the brazier word at 8418.
        assertEquals(listOf(0, 1, 32, 33, 34, 0, 0, 0, 76), ds.signedAt(PARADE_THRESH, 9))
        assertEquals(listOf(6, 6, 213, 6, 213, 117, 6, 117), ds.wordsAt(RACE_CARD_XY, 8))
        assertEquals(95, ds.s8(RACE_SKILL_BASE))
        assertEquals(0xFFFF, ds.u16(RACE_LAST_ROLL_TURN))
        assertEquals(listOf(160, 100), listOf(ds.u16(MOUSE_PREV_X), ds.u16(MOUSE_PREV_Y)))
        assertEquals(List(16) { (0xFFFF shl (15 - it)) and 0xFFFF }, List(16) { ds.u16(DUST_CLIP_MASK + 2 * it) })
        assertEquals("You don't have enough Talents", ds.cstr(ds.u16(RACE_MSG_PTRS)))
        assertEquals("You can only do that once", ds.cstr(ds.u16(RACE_MSG_PTRS + 2 * 13)))
        assertEquals("You Have Not Bet\nRace Anyway?", ds.cstr(RACE_YESNO_BET))
        assertEquals(
            listOf("Race what type of Chariot?", "How Shall We Prepare?", "What Will You Bet?", "What Skulduggery?"),
            listOf(MENU_CHARIOT, MENU_PREP, MENU_BET, MENU_SKUL).map { ds.cstr(MenuDesc(ds, it).title) },
        )
    }

    /** `ov4:D904..D91E`: frames by `mul`, offsets by `cbw`. Values from the listing's `ovl0_data:8b04..8ba5`. */
    @Test
    fun medicsTables() {
        val ds = ovlDs(ready() ?: return)
        assertEquals((0..20) + listOf(6, 4, 5, 2, 3, 0, 1), ds.bytesAt(MED_SEQ0_FRAMES, 28))
        assertEquals((0..16) + listOf(21, 22, 23, 24, 27, 28, 25, 26, 25), ds.bytesAt(MED_SEQ1_FRAMES, 26))
        val shared = listOf(
            -19, 11, -17, 9, -10, 9, -9, 5, 0, 4, 1, 2, 1, -1, 1, -1, 2, -2, 4, -5, 4, -2, 4, 2,
            4, -1, 4, -1, 4, -1, 4, -1, 1, -1,
        )
        assertEquals(
            shared + listOf(-6, -2, -7, -4, -9, -2, -9, -1, 1, -1, 0, -2, 1, -4, 1, -4, 3, -8, 7, -4, 8, -7),
            ds.signedAt(MED_SEQ0_XY, 56),
        )
        assertEquals(
            shared + listOf(3, -2, 1, -4, -1, -2, 0, -1, 4, 1, 4, -4, 7, 0, 9, -3, 15, -5),
            ds.signedAt(MED_SEQ1_XY, 52),
        )
    }

    @Test
    fun trackWaypoints() {
        val ds = ovlDs(ready() ?: return)
        val gap = listOf(-1, -1)
        val expected = listOf(
            120, 25, 109, 25, 108, 26, 107, 26, 106, 27, 105, 28, 105, 29, 104, 30, 104, 34, 105, 35, 105, 36, 106, 37,
            107, 38, 108, 38, 109, 39, 270, 39, 271, 38, 272, 38, 273, 37, 274, 36, 274, 35, 275, 34, 275, 30, 274, 29,
            274, 28, 273, 27, 272, 26, 271, 26, 270, 25, 266, 25,
        ) + gap + listOf(263, 25, 260, 25) + gap + listOf(257, 25, 240, 25) + gap + listOf(237, 25) + gap +
            listOf(234, 25) + gap + listOf(231, 25, 225, 25) + gap + listOf(222, 25, 208, 25) + gap +
            listOf(205, 25, 204, 25) + gap + listOf(201, 25, 195, 25) + gap + listOf(192, 25, 186, 25) + gap +
            listOf(183, 25, 182, 25) + gap + listOf(179, 25, 162, 25) + gap + listOf(159, 25, 150, 25) + gap +
            listOf(147, 25) + gap + listOf(144, 25) + gap + listOf(141, 25, 123, 25) + gap
        assertEquals(144, expected.size)
        assertEquals(expected, ds.wordsAt(RACE_WAYPOINTS, 144))
    }

    // ------------------------------------------------------------------ the track walk

    private fun TrackTable.points() = xs.zip(ys)

    /** The game's own table: 368 (x, y) words at `[DS:C308]`, dumped at the first frame of three recordings. */
    @Test
    fun trackMatchesTheGamesHeapTable() {
        val ready = ready() ?: return
        val re = TestData.reDirOrSkip() ?: return
        val ds = ovlDs(ready)
        val track = buildTrackTable(ds)
        for (path in listOf("slice7/race1", "slice14/race3", "slice19/race7")) {
            val dump = capture(re, "$path/frame0.bin")
            val heap = dump.u16(RACE_TRACK_PTR)
            assertEquals(List(368) { dump.s16(heap + 4 * it) to dump.s16(heap + 4 * it + 2) }, track.points(), path)
            assertEquals(dump.bytesAt(RACE_POS, 16), ds.bytesAt(RACE_POS, 16), path)
        }
    }

    @Test
    fun trackShapeOnRealWaypoints() {
        val track = buildTrackTable(ovlDs(ready() ?: return))
        assertEquals(368, track.xs.size)
        assertEquals(368, track.ys.size)
        // A long segment repeats the corner it starts from.
        assertEquals(listOf(120 to 25, 120 to 25, 119 to 25), track.points().take(3))
        assertEquals(listOf(-1 to -1, -1 to -1), track.points().takeLast(2))
        assertEquals(32, track.points().count { it == -1 to -1 })
    }

    /** Every branch of `ov4:CC19..CD8E` on hand-walked points. */
    @Test
    fun trackWalkBranches() {
        val ds = DsImage()
        val way = listOf(
            10 to 5, // one point: the previous x starts at 10 + 1
            13 to 5, // x up, 10 again
            12 to 6, // both within 1: the point itself
            12 to 3, // y down, 6 again
            12 to 5, // y up, 3 again
            15 to 9, // x wins over y, all at the new y
            -1 to -1,
            20 to 9, // restarts here: no walk from 15
            18 to 9, // x down, 20 again
            -1 to -1,
            -1 to -1,
            -1 to 7, // only x marks a gap
            30 to 9,
        ) + List(58) { 30 to 9 } + (309 to 9)
        assertEquals(72, way.size)
        way.forEachIndexed { i, (x, y) -> ds.w16(RACE_WAYPOINTS + 4 * i, x); ds.w16(RACE_WAYPOINTS + 4 * i + 2, y) }
        ds.w16(RACE_TRACK_PTR, 0x1234)
        ds.w16(RACE_FIN, 0x5678)

        val gap = List(2) { -1 to -1 }
        val expected = listOf(10 to 5) + (10..13).map { it to 5 } + (12 to 6) + listOf(6, 5, 4, 3).map { 12 to it } +
            (3..5).map { 12 to it } + (12..15).map { it to 9 } + gap + (20 to 9) + listOf(20, 19, 18).map { it to 9 } +
            gap + gap + gap + List(59) { 30 to 9 } + (30..309).map { it to 9 }
        assertEquals(368, expected.size)
        assertEquals(expected, buildTrackTable(ds).points())

        assertEquals(List(8) { 0xDC }, ds.wordsAt(RACE_POS, 8))
        assertEquals(0x1234, ds.u16(RACE_TRACK_PTR))
        assertEquals(0x5678, ds.u16(RACE_FIN))
    }

    // ------------------------------------------------------------------ assignSprites

    private fun nodes(ds: DsImage, chariot: Int): List<Int> {
        fun walk(p: Int): List<Int> =
            if (p == 0) emptyList() else listOf(p) + walk(ds.u16(p + NODE_CHILD)) + walk(ds.u16(p + NODE_NEXT))
        return walk(ds.u16(RACE_TREES + 2 * chariot))
    }

    private fun DsImage.scrambleNodes(nodes: List<Int>) = nodes.forEach {
        w16(it + NODE_SPRITE, 0x5A5A)
        w16(it + NODE_VISIBLE, 0x5A5A)
    }

    /** `slice17/panels/race-cards.bin`: DS at the prep cards, after `ov4:BC15` and before `ov4:BBAD` changes the nodes. */
    @Test
    fun assignSpritesRestoresTheCardsDump() {
        val re = TestData.reDirOrSkip() ?: return
        val dump = capture(re, "slice17/panels/race-cards.bin")
        assertEquals(0xD018, dump.u16(RACE_SHEET_PTR))
        val ds = DsImage(dump.bytes.copyOf())
        for (i in 0..3) {
            assertEquals(12, nodes(ds, i).size)
            ds.scrambleNodes(nodes(ds, i))
        }
        assignSprites(ds)
        assertContentEquals(dump.bytes, ds.bytes)
    }

    /** Another heap base: every node but the body and wreck (1 and 9), which `ov4:BBAD` sets per chariot type. */
    @Test
    fun assignSpritesFollowsTheSheetPointer() {
        val re = TestData.reDirOrSkip() ?: return
        val dump = capture(re, "slice18/panels/race-gallop.bin")
        assertEquals(0xD14A, dump.u16(RACE_SHEET_PTR))
        val ds = DsImage(dump.bytes.copyOf())
        for (i in 0..3) ds.scrambleNodes(nodes(ds, i))
        assignSprites(ds)
        for (i in 0..3) nodes(ds, i).forEachIndexed { k, p ->
            assertEquals(dump.u16(p + NODE_VISIBLE), ds.u16(p + NODE_VISIBLE), "chariot $i node $k")
            if (k != 1 && k != 9) assertEquals(dump.u16(p + NODE_SPRITE), ds.u16(p + NODE_SPRITE), "chariot $i node $k")
        }
    }

    private fun smallTrees() = DsImage().apply {
        // 0x1000 -> next 0x1040; its child 0x1010 -> next 0x1020: child before next, the counter runs on.
        w16(0x1000 + NODE_NEXT, 0x1040); w16(0x1000 + NODE_CHILD, 0x1010); w16(0x1010 + NODE_NEXT, 0x1020)
        w16(RACE_TREES, 0x1000)
        w16(RACE_TREES + 2, 0x1080) // the counter starts over for each chariot
        w16(RACE_TREES + 6, 0x10C0) // roots of 0 are skipped
        w16(RACE_SPRITE_SETS, 0x2000); w16(RACE_SPRITE_SETS + 2, 0x2000); w16(RACE_SPRITE_SETS + 6, 0x2010)
        listOf(1, 200, 3, 4).forEachIndexed { i, v -> w8(0x2000 + i, v) }
        w8(0x2010, 9)
        listOf(0xFFFF, 0, 0x1234, 1).forEachIndexed { i, v -> w16(RACE_NODE_VISIBLE + 2 * i, v) }
    }

    @Test
    fun assignSpritesWalksChildrenBeforeSiblings() {
        val ds = smallTrees().apply { w16(RACE_SHEET_PTR, 0xF600) }
        assignSprites(ds)
        val at = listOf(0x1000, 0x1010, 0x1020, 0x1040, 0x1080, 0x10C0)
        // 200 * 14 = 2800 wraps past FFFF.
        assertEquals(listOf(0xF60E, 0x00F0, 0xF62A, 0xF638, 0xF60E, 0xF67E), at.map { ds.u16(it + NODE_SPRITE) })
        assertEquals(listOf(0xFFFF, 0, 0x1234, 1, 0xFFFF, 0xFFFF), at.map { ds.u16(it + NODE_VISIBLE) })
        assertEquals(0xF600, ds.u16(RACE_SHEET_PTR))
    }

    @Test
    fun assignSpritesSeedsOnlyAnEmptySheetPointer() {
        val ds = smallTrees()
        assignSprites(ds)
        assertEquals(0xD000, ds.u16(RACE_SHEET_PTR))
        assertEquals(0xD00E, ds.u16(0x1000 + NODE_SPRITE))
    }

    // ------------------------------------------------------------------ accessors

    /** Chariot 2's record is `C2E2..C2F3`; its signed fields are those ov4 reads with `cbw`, `imul`, `jle` or `jg`. */
    @Test
    fun chariotFieldsHaveTheListingsOffsetsAndSigns() {
        val ds = DsImage()
        for (k in 0 until 0x12) ds.w8(0xC2E2 + k, 0xF0 + k % 16)
        assertEquals(0xF1F0, ds.raceAcc(2))
        assertEquals(0xF5F4, ds.raceAct(2))
        assertEquals(0xF6 - 256, ds.raceLap(2))
        assertEquals(listOf(0xF7, 0xF8, 0xF9, 0xFA, 0xFB), with(ds) { listOf(raceProv(2), raceType(2), raceTop(2), raceSpd(2), raceVel(2)) })
        assertEquals(0xFC - 256, ds.raceSkid(2))
        assertEquals(listOf(0xFD, 0xFE), listOf(ds.raceState(2), ds.raceOrder(2)))
        assertEquals(listOf(0xFF - 256, 0xF0 - 256), listOf(ds.raceCdmg(2), ds.raceHorse(2)))
        assertEquals(0xF1, ds.raceWrk(2))
    }

    @Test
    fun settersWriteTheFieldTheyRead() {
        val ds = DsImage()
        ds.setRaceAcc(3, 0x0102); ds.setRaceAct(3, 0x0506); ds.setRaceLap(3, 7); ds.setRaceProv(3, 8)
        ds.setRaceType(3, 9); ds.setRaceTop(3, 10); ds.setRaceSpd(3, 11); ds.setRaceVel(3, 12); ds.setRaceSkid(3, 13)
        ds.setRaceState(3, 14); ds.setRaceOrder(3, 15); ds.setRaceCdmg(3, 16); ds.setRaceHorse(3, 17); ds.setRaceWrk(3, 18)
        assertEquals(listOf(2, 1, 0, 0, 6, 5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18), ds.bytesAt(0xC2F4, 18))

        ds.setRacePrevPos(3, 0x111); ds.setRacePos(3, 0x122); ds.setRaceFin(3, 0xFFFF); ds.setRaceRegen(3, 0x144)
        ds.setRaceLat(3, -2); ds.setRaceVy(3, -0x16)
        assertEquals(listOf(0x111, 0x122), listOf(ds.u16(0xC316), ds.u16(0xC318)))
        assertEquals(listOf(0xFFFF, 0x144), listOf(ds.u16(0xC320), ds.u16(0xC32A)))
        assertEquals(listOf(0xFFFE, 0xFFEA), listOf(ds.u16(0xC340), ds.u16(0xC342)))
        assertEquals(listOf(0x111, 0x122, 0xFFFF, 0x144), listOf(ds.racePrevPos(3), ds.racePos(3), ds.raceFin(3), ds.raceRegen(3)))
        assertEquals(listOf(-2, -0x16), listOf(ds.raceLat(3), ds.raceVy(3)))
    }
}
