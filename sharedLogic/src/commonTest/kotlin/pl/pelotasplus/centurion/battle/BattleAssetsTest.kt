package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.picture.SpriteSheetDecoder
import pl.pelotasplus.centurion.render.Framebuffer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BattleAssetsTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    private fun header(
        width: Int,
        hotX: Int,
        hotY: Int,
        bpr: Int,
        height: Int,
        key: Int,
        pal: Int,
        offPlus2: Int,
    ) = bytes(
        width and 0xFF, width shr 8,
        hotX and 0xFF, (hotX shr 8) and 0xFF,
        hotY and 0xFF, (hotY shr 8) and 0xFF,
        bpr, height, key, pal,
        offPlus2 and 0xFF, offPlus2 shr 8,
        0, 0,
    )

    @Test
    fun spriteSheetDecoderRemapsNibble4() {
        // 2x1 sprite: key = 2, pixels = [4, 2] packed as 0x42.
        val hdr = header(width = 2, hotX = 0, hotY = 0, bpr = 1, height = 1, key = 2, pal = 27, offPlus2 = 2)
        val dat = bytes(0x42)

        val unremapped = SpriteSheetDecoder.decode(hdr, dat).single()
        assertEquals(2, unremapped.key)
        assertContentEquals(bytes(4, 2), unremapped.pixels)

        val remap4To8 = ByteArray(16) { it.toByte() }.also { it[4] = 8 }
        val remapped4 = SpriteSheetDecoder.decode(hdr, dat, remap4To8).single()
        assertEquals(2, remapped4.key)
        assertContentEquals(bytes(8, 2), remapped4.pixels)

        // 017f:85E8..85F5 remaps Picture.key as well as pixel nibbles, masked to 4 bits (0..15).
        val remapKeyAndHighBits = ByteArray(16) { it.toByte() }.also {
            it[2] = 0xF7.toByte()
            it[4] = 0xA1.toByte()
        }
        val remappedKey = SpriteSheetDecoder.decode(hdr, dat, remapKeyAndHighBits).single()
        assertEquals(7, remappedKey.key)
        assertContentEquals(bytes(1, 7), remappedKey.pixels)

        assertFailsWith<IllegalArgumentException> {
            SpriteSheetDecoder.decode(hdr, dat, ByteArray(15))
        }
    }

    @Test
    fun isBarbarianMatchesOv2Ranges() {
        val expected = (11..14).toSet() + (23..26).toSet()
        for (nation in -1..27) {
            if (nation in expected) {
                assertTrue(BattleAssets.isBarbarian(nation), "nation $nation should be barbarian")
            } else {
                assertFalse(BattleAssets.isBarbarian(nation), "nation $nation should not be barbarian")
            }
        }
    }

    @Test
    fun spriteForResolvesDescendingTable() {
        fun sheet(tag: Int, count: Int): List<Picture> = List(count) { idx ->
            Picture(1, 1, tag, idx, 0, 0, byteArrayOf(0), usesPaletteTable = true)
        }
        val entries = listOf(
            BattleAssets.SheetEntry(0x17E, sheet(0x17E, 80)),
            BattleAssets.SheetEntry(0x134, sheet(0x134, 74)),
            BattleAssets.SheetEntry(0x0EC, sheet(0x0EC, 72)),
            BattleAssets.SheetEntry(0x0BF, sheet(0x0BF, 45)),
            BattleAssets.SheetEntry(0x075, sheet(0x075, 74)),
            BattleAssets.SheetEntry(0x02D, sheet(0x02D, 72)),
            BattleAssets.SheetEntry(0x000, sheet(0x000, 45)),
        )
        val assets = BattleAssets(Framebuffer(1, 1), entries, TacticsTable(ByteArray(TacticsTable.ROW_SIZE)))

        assertNull(assets.spriteFor(-1))
        for (e in entries) {
            val first = assets.spriteFor(e.firstPicture)
            assertSame(e.sprites.first(), first, "first of 0x${e.firstPicture.toString(16)}")
            val last = assets.spriteFor(e.firstPicture + e.sprites.size - 1)
            assertSame(e.sprites.last(), last, "last of 0x${e.firstPicture.toString(16)}")
        }
        // Adjacent boundary checks: 0x02C -> Roman RI[44], 0x02D -> Roman RC[0], etc.
        assertEquals(0x000, assets.spriteFor(0x02C)?.hotX)
        assertEquals(44, assets.spriteFor(0x02C)?.hotY)
        assertEquals(0x02D, assets.spriteFor(0x02D)?.hotX)
        assertEquals(0, assets.spriteFor(0x02D)?.hotY)
        assertEquals(0x17E, assets.spriteFor(0x1CD)?.hotX)
        assertEquals(79, assets.spriteFor(0x1CD)?.hotY)
        assertNull(assets.spriteFor(0x1CE))
    }
}
