package pl.pelotasplus.centurion.naval

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.strategic.StrategicAssets

/** Sprite bounding metrics used headlessly by `ov5:CF7F` (`shipRect`). */
data class HullBounds(val width: Int, val height: Int, val hotspotX: Int, val hotspotY: Int)

/**
 * Sea duel visual and collision assets (`ov5:BF50..C104` & `ov5:D658..D735`, VGA path, `Q-NAVAL-09`):
 * - [galleys]: `NAVL/GALLEYS.LZW` (64,000 raw 8bpp VGA palette indices, 320×200)
 * - [oars]: `[0]` = `NAVL/OARS1` (56 sprites), `[1]` = `NAVL/OARS2` (56 sprites)
 * - [hulls]: `[0]` = `MNAVAL/SML` (16), `[1]` = `MNAVAL/MED` (16), `[2]` = `MNAVAL/LRG` (16)
 * - [bombs]: `MNAVAL/BOMBS` (66 sprites: `0..31` pots 16×2, `32..47` arrows, `48..50` fire, `51..57` splash, `58..65` hooks)
 * - [smoke]: `MNAVAL/SMOK` (3 sprites)
 * - [flag]: `MNAVAL/FLAG` (4 sprites)
 * - [collide]: `MNAVAL/COLLIDE.LZW` (816 bytes)
 * - [sink]: `[0]` = `MNAVAL/SSINK` (22), `[1]` = `MNAVAL/MSINK` (27), `[2]` = `MNAVAL/LSINK` (24)
 * - [shark]: `MNAVAL/SHARK` (8 sprites)
 */
class NavalAssets(
    val galleys: ByteArray,
    val oars: List<List<Picture>>,
    val hulls: List<List<Picture>>,
    val bombs: List<Picture>,
    val smoke: List<Picture>,
    val flag: List<Picture>,
    val collide: CollideTable,
    val sink: List<List<Picture>>,
    val shark: List<Picture>,
) {
    init {
        require(bombs.size >= ARROW_BOMBS_END) {
            "MNAVAL/BOMBS has ${bombs.size} sprites, expected at least $ARROW_BOMBS_END (32..47 for arrow bounds)"
        }
    }

    val hullBounds: List<List<HullBounds>> = hulls.map { sheet ->
        sheet.map { HullBounds(it.width, it.height, it.hotX, it.hotY) }
    }

    /** Arrow volley sprite bounds (`MNAVAL/BOMBS[32..47]`), used by `ov5:D11B` (`hitArrow`) rect pre-check. */
    val arrowBounds: List<HullBounds> = bombs.subList(ARROW_BOMBS_START, ARROW_BOMBS_END).map {
        HullBounds(it.width, it.height, it.hotX, it.hotY)
    }

    /** Oar sprite bounds (`NAVL/OARS1` & `NAVL/OARS2`), used by `ov5:D97C` (`shipAndOarsRect`) in wreck turns. */
    val oarBounds: List<List<HullBounds>> = oars.map { sheet ->
        sheet.map { HullBounds(it.width, it.height, it.hotX, it.hotY) }
    }

    companion object {
        const val GALLEYS_SIZE = 64_000
        const val ARROW_BOMBS_START = 32
        const val ARROW_HEADINGS = 16
        const val ARROW_BOMBS_END = ARROW_BOMBS_START + ARROW_HEADINGS

        /** `ov5:BF50..C0E1` & `ov5:D658..D735` (VGA path, `Q-NAVAL-09`). */
        fun load(strategic: StrategicAssets): NavalAssets {
            val galleys = strategic.navlBlock("GALLEYS.LZW")
            if (galleys.size != GALLEYS_SIZE) {
                throw ArchiveFormatException("GALLEYS.LZW is ${galleys.size} bytes, expected $GALLEYS_SIZE")
            }
            return NavalAssets(
                galleys = galleys,
                oars = listOf(
                    strategic.navlSprites("OARS1"),
                    strategic.navlSprites("OARS2"),
                ),
                hulls = listOf(
                    strategic.mnavalSprites("SML"),
                    strategic.mnavalSprites("MED"),
                    strategic.mnavalSprites("LRG"),
                ),
                bombs = strategic.mnavalSprites("BOMBS"),
                smoke = strategic.mnavalSprites("SMOK"),
                flag = strategic.mnavalSprites("FLAG"),
                collide = CollideTable(strategic.mnavalBlock("COLLIDE.LZW")),
                sink = listOf(
                    strategic.mnavalSprites("SSINK"),
                    strategic.mnavalSprites("MSINK"),
                    strategic.mnavalSprites("LSINK"),
                ),
                shark = strategic.mnavalSprites("SHARK"),
            )
        }
    }
}
