package pl.pelotasplus.centurion.render

import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RenderTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    // table 0: nibble n -> 100 + n; table 1: nibble n -> 200 + n
    private val tables = PaletteTables(listOf(IntArray(16) { 100 + it }, IntArray(16) { 200 + it }))

    private fun palette(): Palette = Palette.parseCmap(ByteArray(750).also {
        it[249 * 3] = 16; it[249 * 3 + 1] = 63; it[249 * 3 + 2] = 1
    })

    @Test
    fun rejectsNonPositiveDimensions() {
        assertFailsWith<IllegalArgumentException> { Framebuffer(0, 10) }
        assertFailsWith<IllegalArgumentException> { Framebuffer(10, -1) }
    }

    @Test
    fun clearSetGetAndBounds() {
        val fb = Framebuffer()
        fb.clear(7)
        assertTrue(fb.pixels.all { it == 7.toByte() })
        fb.set(319, 199, 249)
        assertEquals(249, fb.get(319, 199))
        fb.set(-1, 0, 5); fb.set(320, 0, 5); fb.set(0, 200, 5); fb.set(0, -1, 5)
        assertEquals(0, fb.get(-1, 0))
        assertEquals(0, fb.get(320, 0))
        assertEquals(0, fb.get(0, 200))
        assertEquals(7, fb.get(0, 0))
        assertEquals(64000, fb.pixels.size)
    }

    @Test
    fun toArgbMasksSignedBytes() {
        val fb = Framebuffer(2, 1)
        fb.set(1, 0, 249)
        val argb = fb.toArgb(palette())
        assertEquals(0xFF000000.toInt(), argb[0])
        assertEquals(0xFF41FF04.toInt(), argb[1])
    }

    @Test
    fun fillInclusiveClippedAndInverted() {
        val fb = Framebuffer(10, 10)
        fb.fill(-5, 8, 2, 20, 3)
        for (y in 0 until 10) for (x in 0 until 10)
            assertEquals(if (x <= 2 && y >= 8) 3 else 0, fb.get(x, y), "($x,$y)")
        fb.clear()
        fb.fill(5, 5, 4, 6, 9)
        fb.fill(5, 5, 6, 4, 9)
        assertTrue(fb.pixels.all { it == 0.toByte() })
        fb.fill(Int.MIN_VALUE, Int.MIN_VALUE, Int.MAX_VALUE, Int.MAX_VALUE, 1)
        assertTrue(fb.pixels.all { it == 1.toByte() })
    }

    @Test
    fun blitTableIndexedWithHotspotAndKey() {
        val fb = Framebuffer()
        val pic = Picture(2, 2, hotX = 1, hotY = 0, key = 1, tableIndex = 1, pixels = bytes(1, 2, 3, 1), usesPaletteTable = true)
        fb.clear(9)
        Blitter.draw(fb, pic, 10, 20, tables)
        assertEquals(9, fb.get(9, 20))
        assertEquals(202, fb.get(10, 20))
        assertEquals(203, fb.get(9, 21))
        assertEquals(9, fb.get(10, 21))
        Blitter.draw(fb, pic, 10, 20, tables, transparent = false)
        assertEquals(201, fb.get(9, 20))
        assertEquals(201, fb.get(10, 21))
    }

    @Test
    fun blitNegativeHotYMovesDown() {
        val fb = Framebuffer(8, 8)
        Blitter.draw(fb, Picture(1, 1, hotX = 0, hotY = -3, key = -1, tableIndex = 0, pixels = bytes(5), usesPaletteTable = true), 2, 1, tables)
        assertEquals(105, fb.get(2, 4))
    }

    @Test
    fun keyIsCheckedBeforeMapping() {
        // Nibbles 1 and 2 both map to 50; only the key nibble 1 is skipped.
        val collide = PaletteTables(listOf(IntArray(16) { if (it == 1 || it == 2) 50 else it }))
        val fb = Framebuffer(2, 1).also { it.clear(9) }
        Blitter.draw(fb, Picture(2, 1, 0, 0, key = 1, tableIndex = 0, pixels = bytes(1, 2), usesPaletteTable = true), 0, 0, collide)
        assertEquals(listOf(9, 50), listOf(fb.get(0, 0), fb.get(1, 0)))
    }

    @Test
    fun rawIgnoresKey() {
        val fb = Framebuffer(1, 1).also { it.clear(9) }
        Blitter.draw(fb, Picture(1, 1, 0, 0, key = 0, tableIndex = 0, pixels = bytes(0), usesPaletteTable = false), 0, 0, tables)
        assertEquals(0, fb.get(0, 0))
    }

    @Test
    fun blitIgnoresEmptyOrNegativeSize() {
        val fb = Framebuffer(4, 4)
        Blitter.draw(fb, Picture(0, 2, 0, 0, 0, 0, ByteArray(0), true), 0, 0, tables)
        Blitter.draw(fb, Picture(-1, 2, 0, 0, 0, 0, ByteArray(0), true), 0, 0, tables)
        Blitter.draw(fb, Picture(2, -1, 0, 0, 0, 0, ByteArray(0), true), 0, 0, tables)
        assertTrue(fb.pixels.all { it == 0.toByte() })
    }

    @Test
    fun blitClipsAnyCoordinates() {
        val fb = Framebuffer(4, 4)
        val pic = Picture(2, 2, hotX = 0, hotY = 0, key = 0, tableIndex = 0, pixels = bytes(5, 6, 7, 8), usesPaletteTable = true)
        Blitter.draw(fb, pic, -1, -1, tables)
        assertEquals(108, fb.get(0, 0))
        assertEquals(0, fb.get(1, 0))
        Blitter.draw(fb, pic, 3, 3, tables)
        assertEquals(105, fb.get(3, 3))
        for (c in listOf(Int.MIN_VALUE, -100_000, 100_000, Int.MAX_VALUE))
            Blitter.draw(fb, pic, c, c, tables)
        val hot = Picture(2, 2, hotX = -5, hotY = Int.MIN_VALUE + 1, key = 0, tableIndex = 0, pixels = bytes(5, 6, 7, 8), usesPaletteTable = true)
        Blitter.draw(fb, hot, Int.MAX_VALUE, Int.MAX_VALUE, tables)
    }

    @Test
    fun blitRawWritesCmapIndicesOpaque() {
        val fb = Framebuffer(4, 4)
        fb.clear(9)
        val pic = Picture(2, 2, hotX = 0, hotY = 0, key = -1, tableIndex = 0, pixels = bytes(0, 249, 17, 0), usesPaletteTable = false)
        Blitter.draw(fb, pic, 1, 1, tables)
        assertEquals(0, fb.get(1, 1))
        assertEquals(249, fb.get(2, 1))
        assertEquals(17, fb.get(1, 2))
        assertEquals(0, fb.get(2, 2))
        assertEquals(9, fb.get(0, 0))
    }
}
