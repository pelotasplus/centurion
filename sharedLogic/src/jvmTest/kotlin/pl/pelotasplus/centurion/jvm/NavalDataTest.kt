package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.naval.CollideTable
import pl.pelotasplus.centurion.naval.HullBounds
import pl.pelotasplus.centurion.naval.NavalAssets
import pl.pelotasplus.centurion.strategic.StrategicAssets
import pl.pelotasplus.centurion.strategic.strategic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class NavalDataTest {
    @Test
    fun missingStrategicThrowsOnMnavalAndNavl() {
        assertFailsWith<IllegalStateException> { StrategicAssets.Missing.mnaval("COLLIDE.LZW") }
        assertFailsWith<IllegalStateException> { StrategicAssets.Missing.navl("GALLEYS.LZW") }
    }

    @Test
    fun mnavalAndNavlArchivesAndNavalAssets() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))

        val mnavalArchive = Archive.parse(ready.files.getValue("MNAVAL.DIR"), ready.files.getValue("MNAVAL.DAT"))
        val navlArchive = Archive.parse(ready.files.getValue("NAVL.DIR"), ready.files.getValue("NAVL.DAT"))
        assertEquals(25, mnavalArchive.records.size)
        assertEquals(5, navlArchive.records.size)

        val assets = GameAssets.strategic(ready)

        // Decoded song sizes (MNAVAL/CN9A..CN9D, songs 13..16)
        assertEquals(550, assets.mnavalBlock("CN9A.LZW").size)
        assertEquals(1666, assets.mnavalBlock("CN9B.LZW").size)
        assertEquals(1842, assets.mnavalBlock("CN9C.LZW").size)
        assertEquals(2577, assets.mnavalBlock("CN9D.LZW").size)

        // Case-insensitive block lookup & exact decoded sizes for raw data blocks
        assertEquals(CollideTable.EXPECTED_SIZE, assets.mnavalBlock("collide.lzw").size)
        assertEquals(64_000, assets.navlBlock("galleys.lzw").size)

        val naval = NavalAssets.load(assets)

        assertEquals(64_000, naval.galleys.size)

        // Oars (NAVL/OARS1, OARS2)
        assertEquals(2, naval.oars.size)
        assertEquals(56, naval.oars[0].size)
        assertEquals(56, naval.oars[1].size)

        // Hulls (MNAVAL/SML, MED, LRG) and HullBounds
        assertEquals(3, naval.hulls.size)
        assertEquals(listOf(16, 16, 16), naval.hulls.map { it.size })
        assertEquals(3, naval.hullBounds.size)
        assertEquals(listOf(16, 16, 16), naval.hullBounds.map { it.size })
        assertEquals(HullBounds(13, 39, 6, 20), naval.hullBounds[0][0])
        assertEquals(HullBounds(43, 17, 18, 8), naval.hullBounds[1][4])
        assertEquals(HullBounds(45, 19, 25, 8), naval.hullBounds[2][12])

        // BOMBS (66 sprites: 0..31 pots, 32..47 arrows, 48..50 fire, 51..57 splash, 58..65 hooks)
        assertEquals(66, naval.bombs.size)
        assertEquals(Triple(4, 8, 1 to 2), Triple(naval.bombs[0].width, naval.bombs[0].height, naval.bombs[0].hotX to naval.bombs[0].hotY))
        assertEquals(Triple(10, 21, 4 to 20), Triple(naval.bombs[32].width, naval.bombs[32].height, naval.bombs[32].hotX to naval.bombs[32].hotY))
        assertEquals(Triple(17, 12, 9 to 5), Triple(naval.bombs[48].width, naval.bombs[48].height, naval.bombs[48].hotX to naval.bombs[48].hotY))
        assertEquals(Triple(3, 1, 1 to 0), Triple(naval.bombs[51].width, naval.bombs[51].height, naval.bombs[51].hotX to naval.bombs[51].hotY))
        assertEquals(Triple(4, 15, 1 to 14), Triple(naval.bombs[58].width, naval.bombs[58].height, naval.bombs[58].hotX to naval.bombs[58].hotY))
        assertEquals(Triple(13, 13, 11 to 11), Triple(naval.bombs[65].width, naval.bombs[65].height, naval.bombs[65].hotX to naval.bombs[65].hotY))

        // SMOK (3 sprites)
        assertEquals(3, naval.smoke.size)
        assertEquals(listOf(54 to 45, 60 to 51, 65 to 54), naval.smoke.map { it.width to it.height })
        assertEquals(listOf(27 to 22, 30 to 25, 32 to 27), naval.smoke.map { it.hotX to it.hotY })

        // FLAG (4 sprites), SINK (22, 27, 24 matching DS:994A), SHARK (8 sprites)
        assertEquals(4, naval.flag.size)
        assertEquals(listOf(22, 27, 24), naval.sink.map { it.size })
        assertEquals(8, naval.shark.size)

        // COLLIDE.LZW verified sample circles and bow offsets
        fun circles(kind: Int, heading: Int) = List(5) { c ->
            Triple(naval.collide.circleDx(kind, heading, c), naval.collide.circleDy(kind, heading, c), naval.collide.circleR(kind, heading, c))
        }
        fun bow(kind: Int, heading: Int) = naval.collide.bowDx(kind, heading) to naval.collide.bowDy(kind, heading)

        assertEquals(
            listOf(Triple(0, -10, 4), Triple(0, -2, 6), Triple(0, 5, 6), Triple(0, 13, 4), Triple(0, 1, 6)),
            circles(kind = 0, heading = 0),
        )
        assertEquals(0 to -20, bow(kind = 0, heading = 0))

        assertEquals(
            listOf(Triple(14, 0, 4), Triple(6, 0, 7), Triple(-4, 0, 7), Triple(-12, 0, 4), Triple(1, 0, 7)),
            circles(kind = 1, heading = 4),
        )
        assertEquals(24 to 0, bow(kind = 1, heading = 4))

        assertEquals(
            listOf(Triple(0, 14, 4), Triple(0, 5, 8), Triple(0, -5, 8), Triple(0, -13, 4), Triple(0, 0, 8)),
            circles(kind = 2, heading = 8),
        )
        assertEquals(0 to 25, bow(kind = 2, heading = 8))

        assertEquals(
            listOf(Triple(-14, 0, 4), Triple(-5, 0, 8), Triple(5, 0, 8), Triple(13, 0, 4), Triple(0, 0, 8)),
            circles(kind = 2, heading = 12),
        )
        assertEquals(-25 to 0, bow(kind = 2, heading = 12))
    }
}
