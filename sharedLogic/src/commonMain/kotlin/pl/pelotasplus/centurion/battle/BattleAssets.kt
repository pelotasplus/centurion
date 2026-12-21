package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.render.Blitter
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY
import pl.pelotasplus.centurion.strategic.StrategicAssets

/**
 * Land battle visual and tactic assets (`ov2:BB97..BD45` + `BEDF`, VGA path, `Q-LAND-06`):
 * composited 320×200 terrain [field], 7 descending sprite [sheets] (`DS:727E..72C3`), and [tactics].
 */
class BattleAssets(
    val field: Framebuffer,
    val sheets: List<SheetEntry>,
    val tactics: TacticsTable,
) {
    data class SheetEntry(val firstPicture: Int, val sprites: List<Picture>)

    /** `ov2:BADE..BB0B`: finds the first descending entry with `firstPicture <= pictureIndex`. */
    fun spriteFor(pictureIndex: Int): Picture? {
        val entry = sheets.firstOrNull { it.firstPicture <= pictureIndex } ?: return null
        return entry.sprites.getOrNull(pictureIndex - entry.firstPicture)
    }

    companion object {
        private const val BATTLE_TERRAIN = 0xA926
        private const val BATTLE_SONGS = 0xC2A6
        private const val REMAP_TABLE = 0x7252
        private const val ENEMY_COLOURS = 0x7262

        /** `ov2:BC9B..BCB5`: barbarian nations (`11..14` and `23..26`). */
        fun isBarbarian(nation: Int): Boolean = nation in 11..14 || nation in 23..26

        /**
         * `ov2:BB97..BD45` + `BEDF` (VGA path): sets `DS:A926`, battle songs `DS:C2A6..C2A7`, and
         * colour-4 remap `DS:7256 = DS:7262[nation]`, then loads terrain, all 7 sprite sheets, and `TACTICS.LZW`.
         * Does NOT write `HEAP_TACTICS` (`0xD900`) or `DS:76EA`, leaving captured DS heaps untouched.
         */
        fun load(ds: DsImage, tables: PaletteTables, assets: StrategicAssets, province: Int): BattleAssets {
            val terrain = ds.u8(GameState.PROVINCES + 32 * province + 0x0D)
            ds.w8(BATTLE_TERRAIN, terrain)

            val field = Framebuffer()
            if (terrain == 1) {
                Blitter.draw(field, CbmDecoder.decode(assets.batl("DESERT.CBM"), tables), 0, 0, tables)
            } else {
                Blitter.draw(field, CbmDecoder.decode(assets.batl("BATTLENW.CBM"), tables), 0, 0, tables)
                Blitter.draw(field, CbmDecoder.decode(assets.batl("WATER.CBM"), tables), 0, 0, tables)
            }

            val nation = ds.u16(BATTLE_ENEMY)
            val barb = isBarbarian(nation)
            ds.w8(BATTLE_SONGS, if (barb) 9 else 11)
            ds.w8(BATTLE_SONGS + 1, if (barb) 10 else 12)

            ds.w8(REMAP_TABLE + 4, ds.u8(ENEMY_COLOURS + nation))
            val remap = ByteArray(16) { ds.u8(REMAP_TABLE + it).toByte() }

            val sheets = listOf(
                SheetEntry(0x17E, assets.batlSprites("EE")),
                SheetEntry(0x134, assets.batlSprites(if (barb) "BG" else "RG", remap)),
                SheetEntry(0x0EC, assets.batlSprites("RC", remap)),
                SheetEntry(0x0BF, assets.batlSprites(if (barb) "BI" else "RI", remap)),
                SheetEntry(0x075, assets.batlSprites("RG")),
                SheetEntry(0x02D, assets.batlSprites("RC")),
                SheetEntry(0x000, assets.batlSprites("RI")),
            )

            val tactics = TacticsTable(assets.batlBlock("TACTICS.LZW"))
            return BattleAssets(field, sheets, tactics)
        }
    }
}
