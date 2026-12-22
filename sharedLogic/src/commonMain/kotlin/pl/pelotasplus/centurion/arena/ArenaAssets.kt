package pl.pelotasplus.centurion.arena

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.cstr

/** Pictures of the whole show: `COLOSEUM.CBM` (320×200), `ARENABTM.CBM` (320×74), `SHOW` (7 sprites), `ARENA` (4). */
class ShowAssets(val coloseum: Picture, val arenaBtm: Picture, val show: List<Picture>, val arena: List<Picture>)

/**
 * `ov3:B0FB..B176`, in the original's order. `ARENABTM` is taken right after `ensure(4)`: the cache drops it when
 * another slot loads. `CN4A..D.LZW` (songs 4..7) belong to the audio plan.
 */
fun loadShow(m: GameMachine): ShowAssets {
    m.pictures.ensure(4)
    val arenaBtm = m.pictures.arenaBtm
    val coloseum = CbmDecoder.decode(m.strategic.mglad("COLOSEUM.CBM"), m.tables)
    val show = m.strategic.mgladSprites("SHOW")
    val arena = m.strategic.mgladSprites("ARENA")
    return ShowAssets(coloseum, arenaBtm, show, arena)
}

/** The sprites of the player's gladiator [p] and of the opponent [o]. */
class FighterSprites(val p: List<Picture>, val o: List<Picture>)

/** `ov3:B245..B284`: the sprite sets of the two bought men, by body: `RMAN`, `RWIMP` / `LMAN`, `LWIMP`, `LCAT0..2`. */
fun loadFighters(m: GameMachine): FighterSprites {
    val ds = m.ds
    fun set(names: Int, index: Int) = m.strategic.mgladSprites(ds.cstr(ds.u16(names + 2 * ds.manBody(ds.u8(index)))))
    val p = set(ARENA_P_SETS, ARENA_P_INDEX)
    val o = set(ARENA_O_SETS, ARENA_O_INDEX)
    return FighterSprites(p, o)
}
