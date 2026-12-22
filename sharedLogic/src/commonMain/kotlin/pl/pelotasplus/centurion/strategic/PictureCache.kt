package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.DsImage

/**
 * Picture cache, DS:0250: five 8-byte slots (`0..4`), handle at `+4` (`0` = not loaded).
 * Models slot 0 (`DS:0250`, `"map.cbm"`), slot 3 (`DS:0268`, `"raceest.cbm"`, `ov4:BDC3`) and slot 4 (`DS:0270`,
 * `"arenabtm.cbm"`, `ov3:B103`).
 * VGA keeps the picture expanded to CMAP indices (`88A7`), drawn opaque like `8790`.
 */
class PictureCache(private val ds: DsImage, private val tables: PaletteTables, private val src: StrategicAssets) {
    private var mapPic: Picture? = null
    private var raceEstPic: Picture? = null
    private var arenaBtmPic: Picture? = null

    /** Slot 0's expanded picture; throws while its handle is 0 (never loaded, or evicted since the last [ensure]). */
    val map: Picture get() = mapPic?.takeIf { loaded(0) } ?: error("picture cache slot 0 not loaded")

    /** Slot 3's expanded picture (`MRACE/RACEEST.CBM`); throws while its handle is 0, like [map]. */
    val raceEst: Picture get() = raceEstPic?.takeIf { loaded(3) } ?: error("picture cache slot 3 not loaded")

    /** Slot 4's expanded picture (`MGLAD/ARENABTM.CBM`); throws while its handle is 0, like [map]. */
    val arenaBtm: Picture get() = arenaBtmPic?.takeIf { loaded(4) } ?: error("picture cache slot 4 not loaded")

    fun loaded(slot: Int): Boolean = ds.u16(handle(slot)) != 0

    /**
     * `017f:13A8`: load on first use; when already loaded (`DS:0254 + 8*slot != 0`), returns early leaving
     * handles untouched (`13B8..13C2`). When loading an unloaded slot on VGA (`DS:9B26 != 4`, `13CE..13EE`),
     * zeroes every other slot handle `k != slot` in `0..4` and writes `0xFFFF` to `DS:0254 + 8*slot`.
     * An evicted slot's getter throws until its next [ensure], which reuses the privately kept decoded [Picture].
     */
    fun ensure(slot: Int) {
        when (slot) {
            0 -> if (mapPic == null) mapPic = expand(CbmDecoder.decode(src.mapCbm, tables))
            3 -> if (raceEstPic == null) raceEstPic = expand(CbmDecoder.decode(src.mrace("RACEEST.CBM"), tables))
            4 -> if (arenaBtmPic == null) arenaBtmPic = expand(CbmDecoder.decode(src.mglad("ARENABTM.CBM"), tables))
            else -> throw IllegalArgumentException("picture cache slot $slot not modelled")
        }
        if (!loaded(slot)) {
            ds.w16(handle(slot), 0xFFFF)
            if (ds.u16(0x9B26) != 4) {
                for (k in 0..4) if (k != slot) ds.w16(handle(k), 0)
            }
        }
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
