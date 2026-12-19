package pl.pelotasplus.centurion.machine

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.picture.Rgb

/** VGA DAC: 256 six-bit `(r,g,b)` entries. */
class VgaDac private constructor(private val rgb: IntArray) {
    var version = 0L
        private set

    /** `017f:01B6` (ports `0x3C8/0x3C9`); the DAC keeps the low 6 bits. */
    fun set(index: Int, r: Int, g: Int, b: Int) {
        val o = (index and 0xFF) * 3
        rgb[o] = r and 0x3F
        rgb[o + 1] = g and 0x3F
        rgb[o + 2] = b and 0x3F
        version++
    }

    fun get(index: Int): Triple<Int, Int, Int> = (index * 3).let { Triple(rgb[it], rgb[it + 1], rgb[it + 2]) }

    /**
     * `017f:9772` (`INT 10h AX=1012h BX=0 CX=256`): 0..249 from CMAP; 250..255 = 0 (Q-BOOT-09).
     * Masks to 6 bits like the hardware DAC; [Palette.parseCmap] rejects out-of-range bytes instead.
     */
    fun loadCmap(raw: ByteArray) {
        if (raw.size != Palette.SIZE * 3) throw ArchiveFormatException("CMAP is ${raw.size} bytes, expected ${Palette.SIZE * 3}")
        rgb.fill(0)
        for (i in raw.indices) rgb[i] = raw[i].toInt() and 0x3F
        version++
    }

    fun toPalette(): Palette = Palette(List(256) { i ->
        fun c(v: Int) = (v shl 2) or (v shr 4)
        Rgb(c(rgb[i * 3]), c(rgb[i * 3 + 1]), c(rgb[i * 3 + 2]))
    })

    companion object {
        /**
         * DAC before CMAP (the question). 0..15 = IBM VGA mode-13h EGA colours (verified only 0/7/8/15,
         * `captures/slice15/screens/01-prompt-raw.png`); 16..255 = 0 (real BIOS ramp/cube not modelled, never drawn).
         */
        fun biosDefault(): VgaDac = VgaDac(IntArray(256 * 3)).also { dac ->
            EGA.forEachIndexed { i, v -> dac.rgb[i] = v }
        }

        private val EGA = intArrayOf(
            0, 0, 0, 0, 0, 42, 0, 42, 0, 0, 42, 42, 42, 0, 0, 42, 0, 42, 42, 21, 0, 42, 42, 42,
            21, 21, 21, 21, 21, 63, 21, 63, 21, 21, 63, 63, 63, 21, 21, 63, 21, 63, 63, 63, 21, 63, 63, 63,
        )
    }
}
