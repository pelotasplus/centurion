package pl.pelotasplus.centurion.render

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.machine.Display
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.text.FontLoader
import pl.pelotasplus.centurion.text.TextLayout
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GfxTest {
    private val tables = PaletteTables(List(33) { t -> IntArray(16) { (t * 16 + it) and 0xFF } })

    // Font descriptor at 0x9B56: 'A' width 4, 'B' width 6, extra 1, height 8, leading 3; glyph rows all 0x80.
    private fun ds(): DsImage = DsImage().apply {
        w16(0x9B56, 0x200); w16(0x9B58, 0x300); w16(0x9B5A, 0x400)
        w8(0x9B5C, 8); w8(0x9B5D, 3); w8(0x9B5E, 1); w8(0x9B5F, 0)
        w8(0x200 + 33, 4); w8(0x200 + 34, 6)
        for (g in 33..34) repeat(8) { w8(0x400 + g * 8 + it, 0x80) }
        w16(0x9B24, 0xFFFF)
        w16(0xC0DA, 0); w16(0xC0DC, 0); w16(0xC0DE, 319); w16(0xC0E0, 199)
    }

    private fun gfx(d: DsImage = ds()) = Gfx(d, Display(), tables)

    private fun inked(fb: Framebuffer): Map<Pair<Int, Int>, Int> = buildMap {
        for (y in 0 until fb.height) for (x in 0 until fb.width) fb.get(x, y).let { if (it != 0) put(x to y, it) }
    }

    private fun rect(x1: Int, y1: Int, x2: Int, y2: Int, c: Int) = buildMap {
        for (y in y1..y2) for (x in x1..x2) put(x to y, c)
    }

    @Test
    fun cstrAndPtrStr() {
        val d = DsImage().apply {
            "Rome".forEachIndexed { i, c -> w8(0x1000 + i, c.code) }
            w8(0x1010, 0xE9); w8(0x1011, 'a'.code)
            w16(0x2000, 0x1010); w16(0x2002, 0x1000)
            w8(0xFFFE, 'X'.code); w8(0xFFFF, 'Y'.code); w8(0, 'Z'.code); w8(1, 0)
        }
        assertEquals("Rome", d.cstr(0x1000))
        assertEquals("\u00E9a", d.ptrStr(0x2000, 0))
        assertEquals("Rome", d.ptrStr(0x2000, 1))
        assertEquals("XYZ", d.cstr(0xFFFE))
        assertEquals(0xFFFF, DsImage(ByteArray(DsImage.SIZE) { 'q'.code.toByte() }).cstr(5).length)
    }

    @Test
    fun measureStopsAtNewlineAndSkipsControls() {
        val f = FontLoader.load(ds(), 0x9B56)
        assertEquals(5, TextLayout.measure(f, "A\nBBB"))
        assertEquals(12, TextLayout.measure(f, "A\u0001B\u0000B"))
        assertEquals(1, TextLayout.measure(f, " "))
        assertEquals(12, TextLayout.measure(f, "A\u00E9B\u0080"))
    }

    @Test
    fun rectTruncatesHalvesAndCountsLines() {
        val f = FontLoader.load(ds(), 0x9B56)
        // widest "AB" = 12 -> ±6; 3 lines * 11 = 33 -> ±16
        assertContentEquals(intArrayOf(94, 84, 106, 116), TextLayout.rect(f, "A\nAB", 100, 100, 1, 0))
        // minWidth 13 wins -> ±6; empty string: extraLines only
        assertContentEquals(intArrayOf(94, 95, 106, 105), TextLayout.rect(f, "", 100, 100, 1, 13))
        // odd widest 5 -> ±2
        assertContentEquals(intArrayOf(98, 95, 102, 105), TextLayout.rect(f, "A", 100, 100, 0, 0))
        // 017f:8C9F skips a leading newline without counting a line
        assertContentEquals(intArrayOf(98, 95, 102, 105), TextLayout.rect(f, "\nA", 100, 100, 0, 0))
    }

    @Test
    fun drawCentredCentresEachLine() {
        val g = gfx()
        g.ds.w8(0x9B69, 0x13); g.ds.w8(0x9B6A, 0x42) // nibble 3, table 2
        g.textCentred("A\nBB", 50, 10)
        val c = 2 * 16 + 3
        val expected = rect(48, 10, 48, 17, c) + rect(43, 21, 43, 28, c) + rect(50, 21, 50, 28, c)
        assertEquals(expected, inked(g.display.screen))
    }

    @Test
    fun fillSwapsInvertedCornersWhen9B24Set() {
        val g = gfx()
        g.ds.w16(0x9AFA, 7)
        g.fill(10, 10, 5, 5)
        assertEquals(rect(5, 5, 10, 10, 7), inked(g.display.screen))
    }

    @Test
    fun fillWithout9B24DrawsNothingForInvertedCorners() {
        val g = gfx()
        g.ds.w16(0x9B24, 0); g.ds.w16(0x9AFA, 7)
        g.fill(10, 10, 5, 5)
        assertEquals(emptyMap(), inked(g.display.screen))
        g.fill(5, 5, 6, 6)
        assertEquals(rect(5, 5, 6, 6, 7), inked(g.display.screen))
    }

    @Test
    fun fillClipsToDsRectangle() {
        val g = gfx()
        g.ds.w16(0xC0DE, 0x13F); g.ds.w16(0xC0E0, 3); g.ds.w16(0xC0DA, 2); g.ds.w16(0x9AFA, 9)
        g.fill(0, 0, 400, 10)
        assertEquals(rect(2, 0, 319, 3, 9), inked(g.display.screen))
    }

    @Test
    fun fillXorModeAndTarget() {
        val g = gfx()
        g.display.target = g.display.back
        g.ds.w16(0x9AFA, 0x0F)
        g.fill(0, 0, 1, 0)
        g.ds.w16(0x9AFA, 0x4003)
        g.fill(1, 0, 2, 0)
        assertEquals(mapOf((0 to 0) to 0x0F, (1 to 0) to 0x0C, (2 to 0) to 3), inked(g.display.back))
        assertEquals(emptyMap(), inked(g.display.screen))
    }

    @Test
    fun bevelMatches3134() {
        val g = gfx()
        g.bevel(0, 0, 9, 9, 7)
        val grid = (0..9).map { y -> (0..9).map { x -> g.display.screen.get(x, y) } }
        val expected = listOf(
            "FFFFFFFFFF",
            "8FFFFFFFF8",
            "8877777788",
            "8878888788",
            "8878778788",
            "8878778788",
            "8878888788",
            "8877777788",
            "8000000008",
            "0000000000",
        ).map { r -> r.map { it.digitToInt(16) } }
        assertEquals(expected, grid)
        assertEquals(0x0F, g.ds.u16(0x9AFA))
    }

    @Test
    fun bevelWithoutFillKeepsInterior() {
        val g = gfx()
        g.display.screen.clear(5)
        g.bevel(0, 0, 9, 9, 0xFFFF)
        assertEquals(5, g.display.screen.get(2, 2))
        assertEquals(8, g.display.screen.get(3, 3))
        // 017f:313C compares a word, so -1 is FFFFh too.
        g.bevel(0, 0, 9, 9, -1)
        assertEquals(5, g.display.screen.get(2, 2))
    }

    @Test
    fun carvedFrameFillsWithPanelColourThenSprites() {
        val g = gfx()
        g.ds.w16(0x6346, 0x1A)
        val sprites = List(4) { k -> Picture(1, 1, hotX = -k, hotY = 0, key = 9, tableIndex = 1, pixels = byteArrayOf(2), usesPaletteTable = true) }
        g.carvedFrame(10, 20, sprites)
        assertEquals(0x1A, g.ds.u16(0x9AFA))
        val fb = g.display.screen
        assertEquals(0x1A, fb.get(14, 23)); assertEquals(0x1A, fb.get(10 + 0x92, 20 + 0x71))
        assertEquals(0, fb.get(10 + 0x93, 20 + 0x71)); assertEquals(0, fb.get(14, 22))
        assertEquals(listOf(18, 18, 18, 18), (0..3).map { fb.get(10 + it, 20) })
    }

    @Test
    fun copyBackCopiesInclusiveRectangle() {
        val g = gfx()
        g.display.back.clear(4)
        g.copyBack(1, 2, 3, 4)
        assertEquals(rect(1, 2, 3, 4, 4), inked(g.display.screen))
    }

    @Test
    fun textUsesDsColourAndSpriteUsesTables() {
        val g = gfx()
        g.ds.w8(0x9B69, 0xF5); g.ds.w8(0x9B6A, 0xC1) // nibble 5, table 1
        g.text("A", 3, 4)
        assertEquals(rect(3, 4, 3, 11, 21), inked(g.display.screen))
        g.sprite(Picture(1, 1, 0, 0, key = 9, tableIndex = 3, pixels = byteArrayOf(1), usesPaletteTable = true), 0, 0)
        assertEquals(49, g.display.screen.get(0, 0))
    }

    @Test
    fun copyBackClipsOutOfBoundsRectangle() {
        val g = gfx()
        g.display.back.clear(4)
        g.copyBack(-5, -5, 1, 1)
        g.copyBack(318, 198, 500, 500)
        assertEquals(rect(0, 0, 1, 1, 4) + rect(318, 198, 319, 199, 4), inked(g.display.screen))
    }

    @Test
    fun copyWithinClipsXAndY() {
        val g = gfx()
        val fb = g.display.screen
        for (x in 0..3) fb.set(x, 0, x + 1)
        // Left-clipped source (-2..3) to dx=10 skips 2 pixels -> copies x=0..3 to dx=12..15.
        g.copyWithin(-2, 0, 3, 0, 10, 1)
        assertEquals(listOf(0, 0, 1, 2, 3, 4), (10..15).map { fb.get(it, 1) })
        // Right-clipped destination (x=0..3 to dx=318) writes only 318..319 without wrapping onto row 2.
        g.copyWithin(0, 0, 3, 0, 318, 1)
        assertEquals(listOf(1, 2), listOf(fb.get(318, 1), fb.get(319, 1)))
        assertEquals(0, fb.get(0, 2))
    }

    @Test
    fun fillXorWithout9B24ClipsToFramebuffer() {
        val g = gfx()
        g.ds.w16(0x9B24, 0); g.ds.w16(0x9AFA, 0x4003)
        g.fill(-3, -3, 1, 0)
        g.fill(319, 199, 400, 300)
        assertEquals(rect(0, 0, 1, 0, 3) + rect(319, 199, 319, 199, 3), inked(g.display.screen))
    }

    @Test
    fun bevelPartlyOffScreenDrawsVisiblePart() {
        val g = gfx()
        g.bevel(-4, -4, 5, 5, 7)
        assertEquals(8, g.display.screen.get(5, 0))
        assertEquals(0, g.display.screen.get(0, 5))
        assertEquals(7, g.display.screen.get(0, 0))
        g.bevel(310, 190, 400, 300, 0xFFFF)
        assertEquals(0x0F, g.display.screen.get(315, 190))
    }
    private fun clip(g: Gfx, x1: Int, y1: Int, x2: Int, y2: Int) {
        g.ds.w16(0xC0DA, x1); g.ds.w16(0xC0DC, y1); g.ds.w16(0xC0DE, x2); g.ds.w16(0xC0E0, y2)
    }

    @Test
    fun spriteClipsToDsRect() {
        val g = gfx()
        clip(g, 0, 0, 5, 5)
        g.sprite(Picture(10, 10, 0, 0, key = 0, tableIndex = 0, pixels = ByteArray(100) { 1 }, usesPaletteTable = false), -3, -3)
        assertEquals(rect(0, 0, 5, 5, 1), inked(g.display.screen))
    }

    @Test
    fun clipRectIsNullWhen9B24Clear() {
        val g = gfx()
        assertEquals(IntRect(0, 0, 319, 199), g.clipRect())
        g.ds.w16(0x9B24, 0)
        assertEquals(null, g.clipRect())
    }

    @Test
    fun textClipsAtX2() {
        val g = gfx()
        clip(g, 0, 0, 10, 199)
        g.ds.w8(0x9B69, 0x01); g.ds.w8(0x9B6A, 0)
        // 'A' advances 5: ink columns 3, 8, 13; 13 is past x2 = 10
        g.text("AAA", 3, 4)
        assertEquals(rect(3, 4, 3, 11, 1) + rect(8, 4, 8, 11, 1), inked(g.display.screen))
    }

    @Test
    fun getPixelRowMinusOneReadsRowZero_Q_MAP_01() {
        val g = gfx()
        g.display.screen.set(5, 0, 0x2A)
        assertEquals(0x2A, g.getPixel(5, -1))
        assertEquals(g.getPixel(5, 0), g.getPixel(5, -1))
    }

    @Test
    fun getPixelOutsideRowsOrBufferReadsZero() {
        val g = gfx()
        g.display.screen.clear(7)
        assertEquals(0, g.getPixel(0, 200))
        assertEquals(0, g.getPixel(0, -2))
        assertEquals(0, g.getPixel(-1, 0))
        assertEquals(0, g.getPixel(320, 199))
        // offset rowTable(y) + x is linear: x = 320 on row 0 reads row 1, column 0
        g.display.screen.set(0, 1, 3)
        assertEquals(3, g.getPixel(320, 0))
    }

    @Test
    fun putPixelUsesColourAndClip() {
        val g = gfx()
        clip(g, 2, 2, 5, 5)
        g.display.screen.set(3, 3, 0x0F)
        g.display.screen.set(4, 4, 0x0F)
        g.ds.w16(0x9AFA, 0x4009) // 832A: high byte 0x40 -> xor es:[di], al
        g.putPixel(1, 3)
        g.putPixel(3, 6)
        g.putPixel(3, 3)
        g.ds.w16(0x9AFA, 0x2009) // other high byte -> mov es:[di], al
        g.putPixel(4, 4)
        assertEquals(mapOf((3 to 3) to 0x06, (4 to 4) to 9), inked(g.display.screen))
    }

    @Test
    fun saveToBackThenCopyBackRestoresScreen() {
        val g = gfx()
        for (i in g.display.screen.pixels.indices) g.display.screen.pixels[i] = (i * 7).toByte()
        val before = g.display.screen.pixels.copyOf()
        g.saveToBack(10, 20, 30, 40)
        g.ds.w16(0x9AFA, 0x55)
        g.fill(0, 0, 319, 199)
        g.copyBack(10, 20, 30, 40)
        for (y in 0 until 200) for (x in 0 until 320) {
            val inside = x in 10..30 && y in 20..40
            assertEquals(if (inside) before[y * 320 + x].toInt() and 0xFF else 0x55, g.display.screen.get(x, y))
        }
        assertEquals(0, g.display.back.get(9, 20))
    }

    @Test
    fun targetBackRoutesFillToBack() {
        val g = gfx()
        g.ds.w16(0x9AFA, 6)
        g.targetBack()
        g.fill(0, 0, 1, 1)
        assertEquals(rect(0, 0, 1, 1, 6), inked(g.display.back))
        assertEquals(emptyMap(), inked(g.display.screen))
        g.targetScreen()
        g.fill(2, 2, 2, 2)
        assertEquals(rect(2, 2, 2, 2, 6), inked(g.display.screen))
    }

    /** Fresh [SyntheticBoot] DS with font 0 copied to `9B56` as Init does, ink nibble 15, full-screen clip. */
    private fun bootGfx(): Gfx {
        val d = SyntheticBoot.ds()
        d.bytes.copyInto(d.bytes, Gfx.FONT_DS, SyntheticBoot.FONT0_DS, SyntheticBoot.FONT0_DS + 10)
        d.w8(0x9B69, 0x0F); d.w16(0xC0DE, 319); d.w16(0xC0E0, 199)
        return Gfx(d, Display(), PaletteTables.fromDs(d))
    }

    private fun assertSamePixels(a: (Gfx) -> Unit, b: (Gfx) -> Unit) {
        val ga = bootGfx().also(a)
        val gb = bootGfx().also(b)
        assertTrue(inked(ga.display.screen).isNotEmpty())
        assertContentEquals(gb.display.screen.pixels, ga.display.screen.pixels)
    }

    /** 017f:8C3A: x_right - measure (8C58), then 899C. */
    @Test
    fun textRightAnchorsRightEdge() {
        val w = TextLayout.measure(bootGfx().font(), "Ab")
        assertEquals(10, w)
        assertSamePixels({ it.textRight("Ab", 100, 10) }, { it.text("Ab", 100 - w, 10) })
    }

    /** 017f:8AC8 / 8A9E: A022 ltoa base 10 (signed, '-'), then 8C3A / 899C. */
    @Test
    fun numberRightAndLeftUseDecimal() {
        assertSamePixels({ it.numberRight(1234, 100, 10) }, { it.textRight("1234", 100, 10) })
        assertSamePixels({ it.numberLeft(-5, 40, 20) }, { it.text("-5", 40, 20) })
    }
}
