package pl.pelotasplus.centurion.race

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.DsImage

/** Stands in for the `RACE` sheet's DOS heap address when `DS:C2BC` is 0 (captures have `D018`, `D132`, `D14A`...). */
private const val SHEET_BASE = 0xD000

/** Sprite descriptor size (`mul 0Eh`, `ov4:BCB4`). */
internal const val SPRITE_SIZE = 14

/** Gallery and parade pictures: `GALLERY1.CBM` (320×130), `RACEEST.CBM` (320×70), `RACE2` (25 sprites). */
class GalleryAssets(val gallery1: Picture, val raceEst: Picture, val race2: List<Picture>)

/**
 * `ov4:BDA4`: the gallery's pictures, for the race and, alone, for the victory parade (`ov4:DF64`).
 * `RACEEST` is taken right after `ensure(3)`: the cache drops it when another slot loads.
 */
fun loadGallery(m: GameMachine): GalleryAssets {
    m.pictures.ensure(3)
    val raceEst = m.pictures.raceEst
    val gallery1 = m.mraceCbm("GALLERY1.CBM")
    val race2 = m.strategic.mraceSprites("RACE2")
    m.ds.w16(RACE_GALLERY_LOADED, 0xFFFF)
    return GalleryAssets(gallery1, raceEst, race2)
}

/** `ov4:C2C2`. */
fun freeGallery(ds: DsImage) = ds.w16(RACE_GALLERY_LOADED, 0)

/**
 * Race pictures (`ov4:BC15`, `BDA4`, `C310`): `CIRCUS.CBM` (320×61), [gallery], `RACE` (92 sprites), `LAPS` (4),
 * `MED` (30). `MRACE/GALLERY2.CBM` is never loaded by ov4. `CN3A.LZW` (song 2) and `CN3B.LZW` (song 3) belong to the
 * audio plan.
 */
class RaceAssets(
    val circus: Picture,
    val gallery: GalleryAssets,
    val race: List<Picture>,
    val laps: List<Picture>,
    val med: List<Picture>,
) {
    companion object {
        /** In the original's order: `ov4:C2F1`, `C2FD`, `C31C`. */
        fun load(m: GameMachine): RaceAssets {
            val race = m.strategic.mraceSprites("RACE")
            val laps = m.strategic.mraceSprites("LAPS")
            val med = m.strategic.mraceSprites("MED")
            assignSprites(m.ds)
            val gallery = loadGallery(m)
            return RaceAssets(m.mraceCbm("CIRCUS.CBM"), gallery, race, laps, med)
        }
    }
}

private fun GameMachine.mraceCbm(name: String) = CbmDecoder.decode(strategic.mrace(name), tables)

/**
 * `ov4:BC75..BCF1`: points the sprite trees at the `RACE` sheet and resets each node's visible word, nothing else.
 * A chariot's nodes are numbered parent, children, next sibling. A `DS:C2BC` already set (a capture's, or the last
 * race's) is kept.
 */
internal fun assignSprites(ds: DsImage) {
    if (ds.u16(RACE_SHEET_PTR) == 0) ds.w16(RACE_SHEET_PTR, SHEET_BASE)
    val sheet = ds.u16(RACE_SHEET_PTR)
    for (i in 0..3) {
        val sprites = ds.u16(RACE_SPRITE_SETS + 2 * i)
        var n = 0
        fun walk(first: Int) {
            var node = first
            while (node != 0) {
                ds.w16(node + NODE_SPRITE, sheet + SPRITE_SIZE * ds.u8(sprites + n))
                ds.w16(node + NODE_VISIBLE, ds.u16(RACE_NODE_VISIBLE + 2 * n))
                n++
                walk(ds.u16(node + NODE_CHILD))
                node = ds.u16(node + NODE_NEXT)
            }
        }
        walk(ds.u16(RACE_TREES + 2 * i))
    }
}

/**
 * `ov4:BBAD`: chariot [i] becomes a type [type]: its first node after the root shows the body, the next holds the
 * wreck, hidden.
 */
internal fun setChariotSprites(ds: DsImage, i: Int, type: Int) {
    val sheet = ds.u16(RACE_SHEET_PTR)
    val body = ds.u16(ds.u16(RACE_TREES + 2 * i) + NODE_NEXT)
    val wreck = ds.u16(body + NODE_NEXT)
    ds.w16(body + NODE_SPRITE, sheet + SPRITE_SIZE * ds.u8(T_BODY_SPRITE + type))
    ds.w16(wreck + NODE_SPRITE, sheet + SPRITE_SIZE * ds.u8(T_WRECK_SPRITE + type))
    ds.w16(wreck + NODE_OFFS, ds.u16(T_WRECK_OFFS + 2 * type))
    ds.w16(body + NODE_VISIBLE, 0xFFFF)
    ds.w16(wreck + NODE_VISIBLE, 0)
}
