package pl.pelotasplus.centurion.picture

import pl.pelotasplus.centurion.archive.ArchiveFormatException

data class Rgb(val r: Int, val g: Int, val b: Int)

/** CENT/CMAP.BIN: 250 six-bit VGA DAC triples, expanded as `(v shl 2) or (v shr 4)`. */
class Palette(private val colors: List<Rgb>) {
    fun rgb(index: Int): Rgb = colors[index]

    fun argb(index: Int): Int = rgb(index).let { (0xFF000000L or (it.r.toLong() shl 16) or (it.g.toLong() shl 8) or it.b.toLong()).toInt() }

    companion object {
        const val SIZE = 250

        fun parseCmap(raw: ByteArray): Palette {
            if (raw.size != SIZE * 3) throw ArchiveFormatException("CMAP is ${raw.size} bytes, expected ${SIZE * 3}")
            fun c(i: Int): Int {
                val v = raw[i].toInt() and 0xFF
                if (v > 63) throw ArchiveFormatException("CMAP component $i is $v, above 63")
                return (v shl 2) or (v shr 4)
            }
            return Palette(List(SIZE) { Rgb(c(it * 3), c(it * 3 + 1), c(it * 3 + 2)) })
        }
    }
}
