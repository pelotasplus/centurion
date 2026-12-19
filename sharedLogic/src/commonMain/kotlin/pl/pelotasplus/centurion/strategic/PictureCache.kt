package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.DsImage

/**
 * Picture cache, DS:0250: five 8-byte slots, handle at +4 (0 = not loaded). Only slot 0 (MAP.CBM) in 3a.
 * VGA keeps the picture expanded to CMAP indices (`88A7`), drawn opaque like `8790`.
 */
class PictureCache(private val ds: DsImage, private val tables: PaletteTables, private val src: StrategicAssets) {
    private var picture: Picture? = null

    /** Slot 0's expanded picture, after [ensure]. */
    val map: Picture get() = picture ?: error("picture cache slot 0 not loaded")

    fun loaded(slot: Int): Boolean = ds.u16(handle(slot)) != 0

    /** `017f:13A8`: load on first use; a set handle is kept, a new one is modelled as 0xFFFF. */
    fun ensure(slot: Int) {
        require(slot == 0) { "picture cache slot $slot not modelled" }
        if (picture == null) picture = expand(CbmDecoder.decode(src.mapCbm, tables))
        if (!loaded(slot)) ds.w16(handle(slot), 0xFFFF)
    }

    private fun handle(slot: Int) = 0x0250 + 8 * slot + 4

    /**
     * `88A7` expands n packed bytes in place from offset n-1 of a 2n buffer; the last byte's first pixel
     * overwrites it before its low nibble is read (Q-GFX-01, faithful): last = t[t[hi] & 15].
     */
    private fun expand(p: Picture): Picture {
        require(p.width % 2 == 0) { "odd-width cached picture ${p.width} not modelled" }
        val pal = p.tableIndex
        val out = ByteArray(p.pixels.size) { tables.map(pal, p.pixels[it].toInt()).toByte() }
        val hi = p.pixels[out.size - 2].toInt()
        out[out.size - 1] = tables.map(pal, tables.map(pal, hi) and 15).toByte()
        return Picture(p.width, p.height, p.hotX, p.hotY, -1, pal, out, usesPaletteTable = false)
    }
}
