package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.battle.BattleAssets
import pl.pelotasplus.centurion.battle.TacticsTable
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.render.Blitter
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY
import pl.pelotasplus.centurion.strategic.strategic
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BattleDataTest {
    @Test
    fun batlArchiveAndTactics() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
        val assets = GameAssets.strategic(ready)

        val tacticsRaw = assets.batlBlock("TACTICS.LZW")
        assertEquals(TacticsTable.EXPECTED_SIZE, tacticsRaw.size)
        val tactics = TacticsTable(tacticsRaw)
        assertEquals(37, tactics.rowCount)
        val expectedRow0 = listOf(
            0xCE, 0xCE, 0xCE, 0xCE, 0xCE, 0xCE, 0xCE, 0xCE,
            0xCE, 0xCE, 0xCE, 0xCE, 0xCE, 0xCE, 0xCE, 0xCD, 0x80,
        )
        assertEquals(expectedRow0, List(TacticsTable.ROW_SIZE) { slot -> tactics.order(0x000, slot) })

        assertEquals(80, assets.batlSprites("EE").size)
        assertEquals(74, assets.batlSprites("RG").size)
        assertEquals(72, assets.batlSprites("RC").size)
        assertEquals(45, assets.batlSprites("RI").size)
        assertEquals(74, assets.batlSprites("BG").size)
        assertEquals(45, assets.batlSprites("BI").size)
    }

    @Test
    fun battleAssetsLoadDesertAndBarbarian() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
        val assets = GameAssets.strategic(ready)
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL"))
        val tables = PaletteTables.fromDs(ds)

        // Sentinel values at HEAP_TACTICS (0xD900) and TACTICS_PTR (0x76EA) to verify BattleAssets.load never writes them.
        ds.w16(0x76EA, 0xBEEF)
        ds.w8(0xD900, 0x5A)
        ds.w8(0xD900 + TacticsTable.EXPECTED_SIZE - 1, 0xA5)

        // Case 1: Carthago (nation 1, non-barbarian) in Asia (province 9, desert terrain = 1).
        ds.w16(BATTLE_ENEMY, 1)
        val desert = BattleAssets.load(ds, tables, assets, province = 9)
        assertEquals(1, ds.u8(0xA926))
        assertEquals(11, ds.u8(0xC2A6))
        assertEquals(12, ds.u8(0xC2A7))
        assertEquals(1, ds.u8(0x7256))
        assertEquals(0xBEEF, ds.u16(0x76EA))
        assertEquals(0x5A, ds.u8(0xD900))
        assertEquals(0xA5, ds.u8(0xD900 + TacticsTable.EXPECTED_SIZE - 1))

        val romanInf0 = assertNotNull(desert.spriteFor(0x000))
        val enemyInf0 = assertNotNull(desert.spriteFor(0x0BF))
        val redCount = romanInf0.pixels.count { (it.toInt() and 0xFF) == 4 }
        assertTrue(redCount > 0, "Roman RI[0] should contain colour-4 pixels")
        assertEquals(0, enemyInf0.pixels.count { (it.toInt() and 0xFF) == 4 })
        for (i in romanInf0.pixels.indices) {
            val expected = if ((romanInf0.pixels[i].toInt() and 0xFF) == 4) 1 else romanInf0.pixels[i].toInt() and 0xFF
            assertEquals(expected, enemyInf0.pixels[i].toInt() and 0xFF, "pixel $i")
        }
        val enemyGen0 = assertNotNull(desert.spriteFor(0x134))
        assertEquals(19, enemyGen0.width)
        assertEquals(16, enemyGen0.height)

        val expectedDesert = Framebuffer().also {
            Blitter.draw(it, CbmDecoder.decode(assets.batl("DESERT.CBM"), tables), 0, 0, tables)
        }
        assertContentEquals(expectedDesert.pixels, desert.field.pixels)

        // Case 2: Alpes (nation 11, barbarian) in Alpes (province 11, terrain = 0).
        ds.w16(BATTLE_ENEMY, 11)
        val barb = BattleAssets.load(ds, tables, assets, province = 11)
        assertEquals(0, ds.u8(0xA926))
        assertEquals(9, ds.u8(0xC2A6))
        assertEquals(10, ds.u8(0xC2A7))
        assertEquals(8, ds.u8(0x7256))
        assertEquals(0xBEEF, ds.u16(0x76EA))
        assertEquals(0x5A, ds.u8(0xD900))
        assertEquals(0xA5, ds.u8(0xD900 + TacticsTable.EXPECTED_SIZE - 1))

        // Barbarian uses BG (19x17, key=13) and BI (23x17, key=13) for enemy sheets.
        val barbGen0 = assertNotNull(barb.spriteFor(0x134))
        assertEquals(19, barbGen0.width)
        assertEquals(17, barbGen0.height)
        assertEquals(13, barbGen0.key)
        val barbInf0 = assertNotNull(barb.spriteFor(0x0BF))
        assertEquals(23, barbInf0.width)
        assertEquals(17, barbInf0.height)
        assertEquals(13, barbInf0.key)

        val expectedNoWater = Framebuffer().also {
            Blitter.draw(it, CbmDecoder.decode(assets.batl("BATTLENW.CBM"), tables), 0, 0, tables)
        }
        val expectedGrass = Framebuffer().also {
            Blitter.draw(it, CbmDecoder.decode(assets.batl("BATTLENW.CBM"), tables), 0, 0, tables)
            Blitter.draw(it, CbmDecoder.decode(assets.batl("WATER.CBM"), tables), 0, 0, tables)
        }
        assertFalse(expectedNoWater.pixels.contentEquals(barb.field.pixels), "WATER.CBM must be composited")
        assertContentEquals(expectedGrass.pixels, barb.field.pixels)
    }
}
