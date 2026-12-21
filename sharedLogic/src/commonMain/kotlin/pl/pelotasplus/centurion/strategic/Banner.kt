package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.state.cstr

/** MNEGO names: "rome.cbm", "sky?.cbm" (digit at +3), "negbg?.cbm" (+5), "negfg?.cbm" (+5). */
private const val ROME = 0x5881
private const val SKY = 0x58DA
private const val NEGBG = 0x58CE
private const val NEGFG = 0x58C2

/** Per province: sky threshold, background letter offset. */
private const val SKY_ODDS = 0x58A6
private const val BG_KIND = 0x588A

/** `708A`: [scenery] into the back buffer; the target stays back. */
fun banner(m: GameMachine, p: Int) {
    m.gfx.targetBack()
    scenery(m, p)
}

/**
 * `70BA`: into the current target, Italia (p 0) is ROME.CBM, any other province a sky strip, an optional sky
 * (rand(100) >= `58A6[p]`), its background and foreground. Then [bannerEdge] (`71B1`), on every path.
 */
fun scenery(m: GameMachine, p: Int) {
    val ds = m.ds
    val gfx = m.gfx
    fun draw(at: Int, y: Int) = gfx.sprite(CbmDecoder.decode(m.strategic.mnego(ds.cstr(at)), m.tables), 0, y)
    if (p == 0) {
        draw(ROME, 0)
    } else {
        val r = m.rng.next(100)
        ds.w16(FILL_COLOUR, if (ds.u16(0x9B26) == 2) 0x17 else 0x0B)
        gfx.fill(0, 0, 0x13F, 0x1F)
        if (ds.u8(SKY_ODDS + p) <= r) {
            ds.w8(SKY + 3, '0'.code + m.rng.next(4))
            draw(SKY, 0)
        }
        ds.w8(NEGBG + 5, 'A'.code + ds.u8(BG_KIND + p))
        draw(NEGBG, 0)
        ds.w8(NEGFG + 5, '@'.code + p)
        draw(NEGFG, 0x1F)
    }
    bannerEdge(m)
}

/** `71BB`: the two lines under the banner, their left ends in the ground colour `6344`. */
fun bannerEdge(m: GameMachine) {
    val ds = m.ds
    val gfx = m.gfx
    ds.w16(FILL_COLOUR, 0)
    gfx.hline(1, 0x3F, 0x13F)
    ds.w16(FILL_COLOUR, 8)
    gfx.hline(2, 0x40, 0x13F)
    ds.w16(FILL_COLOUR, ds.u16(GROUND_COLOUR))
    gfx.putPixel(0, 0x3F)
    gfx.putPixel(0, 0x40)
    gfx.putPixel(1, 0x40)
}
