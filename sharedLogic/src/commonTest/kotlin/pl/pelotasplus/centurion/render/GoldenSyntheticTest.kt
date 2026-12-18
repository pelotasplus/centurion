package pl.pelotasplus.centurion.render

import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture
import kotlin.test.Test
import kotlin.test.assertEquals

/** The golden pipeline (picture -> blit -> toArgb) on synthetic data, no game files. */
class GoldenSyntheticTest {
    // table 1: nibble n -> CMAP 10 + n
    private val tables = PaletteTables(listOf(IntArray(16), IntArray(16) { 10 + it }))

    // CMAP i -> (i, 2i, 3i) six-bit, all other entries black
    private val palette = Palette.parseCmap(ByteArray(750).also { raw ->
        for (i in 10..15) { raw[i * 3] = i.toByte(); raw[i * 3 + 1] = (2 * i).toByte(); raw[i * 3 + 2] = (3 * i).toByte() }
    })

    // 4x2, key nibble 3
    private val picture = Picture(4, 2, 1, 1, key = 3, tableIndex = 1, pixels = byteArrayOf(0, 1, 2, 3, 3, 4, 5, 0), usesPaletteTable = true)

    @Test
    fun blitsKeyedPictureAtHotspot() {
        val fb = Framebuffer()
        fb.clear(7)
        Blitter.draw(fb, picture, 101, 51, tables)
        val expected = mapOf(
            (100 to 50) to 10, (101 to 50) to 11, (102 to 50) to 12, (103 to 50) to 7,
            (100 to 51) to 7, (101 to 51) to 14, (102 to 51) to 15, (103 to 51) to 10,
        )
        for (y in 0 until 200) for (x in 0 until 320)
            assertEquals(expected[x to y] ?: 7, fb.get(x, y), "($x,$y)")
    }

    @Test
    fun opaqueBlitConvertsThroughPalette() {
        val fb = Framebuffer()
        Blitter.draw(fb, picture, 1, 1, tables, transparent = false)
        val argb = fb.toArgb(palette)
        fun rgb(i: Int) = (0xFF shl 24) or (((i shl 2) or (i shr 4)) shl 16) or
            (((2 * i shl 2) or (2 * i shr 4)) shl 8) or ((3 * i shl 2) or (3 * i shr 4))
        assertEquals(listOf(10, 11, 12, 13).map(::rgb), argb.slice(0..3))
        assertEquals(listOf(13, 14, 15, 10).map(::rgb), argb.slice(320..323))
        assertEquals(0xFF000000.toInt(), argb[4])
        assertEquals(0xFF000000.toInt(), argb[63_999])
    }
}
