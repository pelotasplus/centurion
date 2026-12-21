package pl.pelotasplus.centurion.render

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.machine.Display
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.text.FontLoader
import pl.pelotasplus.centurion.text.TextLayout
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GfxNavalPrimitivesTest {
    private val tables = PaletteTables(List(33) { t -> IntArray(16) { (t * 16 + it) and 0xFF } })

    /**
     * Synthetic DS with a font at `0x9B56` where `yOffsets[0] = 2`, height `7`, width `4`, extra `1`,
     * and digit glyphs ('0'..'9') inked on their leftmost column (`0x80`).
     */
    private fun fontDs(): DsImage = DsImage().apply {
        w16(Gfx.FONT_DS, 0x200)
        w16(Gfx.FONT_DS + 2, 0x300)
        w16(Gfx.FONT_DS + 4, 0x400)
        w8(Gfx.FONT_DS + 6, 7) // height (DS:9B5C)
        w8(Gfx.FONT_DS + 7, 2) // leading
        w8(Gfx.FONT_DS + 8, 1) // extra
        w8(Gfx.FONT_DS + 9, 0) // rowShift
        w8(0x300, 2) // yOffsets[0] = 2 (for ' ')
        for (ch in '0'..'9') {
            val idx = ch.code - 32
            w8(0x200 + idx, 4)
            w8(0x300 + idx, 1)
            repeat(7) { row -> w8(0x400 + idx * 7 + row, 0x80) }
        }
        w16(0x9B24, 0xFFFF)
        w16(0xC0DA, 0); w16(0xC0DC, 0); w16(0xC0DE, 319); w16(0xC0E0, 199)
        w16(0x9AFA, 0x05) // fill colour 5
        w8(0x9B69, 0x09) // text nibble 9
        w8(0x9B6A, 0x01) // palette table 1 -> 16 + 9 = 25
    }

    /** `017f:8AF2`: clears `[x .. x + w]` from `y + yOffsets[0]` to `+ fontH`, then draws left-aligned digits. */
    @Test
    fun numberLeftBoxClearsRightwardAndDrawsLeftAligned() {
        val ds = fontDs()
        val g = Gfx(ds, Display(), tables)
        g.display.screen.clear(0x33)

        val x = 40; val y = 20; val w = 25
        g.numberLeftBox(42L, x, y, w)

        val fb = g.display.screen
        val top = y + 2 // y + yOffsets[0]
        val bot = top + 7 // top + DS:9B5C
        val ink = 16 + 9
        // Cleared box covers [x..x+w] x [top..bot]; outside stays 0x33.
        assertEquals(0x33, fb.get(x - 1, top))
        assertEquals(0x33, fb.get(x + w + 1, top))
        assertEquals(0x33, fb.get(x + 2, top - 1))
        assertEquals(0x33, fb.get(x + 2, bot + 1))
        assertEquals(5, fb.get(x + w, top))
        assertEquals(5, fb.get(x + w, bot))
        // Left-aligned digits '4' at x, '2' at x + 5 (width 4 + extra 1), y + glyph yOffset (1).
        assertEquals(ink, fb.get(x, y + 1))
        assertEquals(ink, fb.get(x + 5, y + 1))
        // Compare against explicit fill + numberLeft.
        val ref = Gfx(fontDs(), Display(), tables)
        ref.display.screen.clear(0x33)
        ref.fill(x, top, x + w, bot)
        ref.numberLeft(42L, x, y)
        assertContentEquals(ref.display.screen.pixels, fb.pixels)
    }

    /** `017f:8B2C`: clears `[x - w .. x]` (not `[x .. x + w]`) from `y + yOffsets[0]` to `+ fontH`, then draws right-aligned digits. */
    @Test
    fun numberRightBoxClearsLeftwardAndDrawsRightAligned() {
        val ds = fontDs()
        val g = Gfx(ds, Display(), tables)
        g.display.screen.clear(0x33)

        val x = 144; val y = 187; val w = 25
        g.numberRightBox(42L, x, y, w)

        val fb = g.display.screen
        val top = y + 2 // y + yOffsets[0]
        val bot = top + 7 // top + DS:9B5C
        val ink = 16 + 9
        // Cleared box covers [x - w .. x] x [top .. bot], NOT [x .. x + w].
        assertEquals(0x33, fb.get(x - w - 1, top))
        assertEquals(0x33, fb.get(x + 1, top))
        assertEquals(0x33, fb.get(x + w, top))
        assertEquals(0x33, fb.get(x - 2, top - 1))
        assertEquals(0x33, fb.get(x - 2, bot + 1))
        assertEquals(5, fb.get(x - w, top))
        assertEquals(5, fb.get(x - w, bot))
        // Right-aligned "42": width = 2 * (4 + 1) = 10 -> starts at x - 10.
        val textW = TextLayout.measure(g.font(), "42")
        assertEquals(10, textW)
        assertEquals(ink, fb.get(x - textW, y + 1))
        assertEquals(ink, fb.get(x - textW + 5, y + 1))
        // Compare against explicit fill + numberRight.
        val ref = Gfx(fontDs(), Display(), tables)
        ref.display.screen.clear(0x33)
        ref.fill(x - w, top, x, bot)
        ref.numberRight(42L, x, y)
        assertContentEquals(ref.display.screen.pixels, fb.pixels)
    }

    /** `017f:67B6..67E3`: saves screen->back when `DS:9B26 == 2` or `DS:4F96 == 1`, else copies back->screen. */
    @Test
    fun saveBackOnVgaSelectsDirectionFromDsFlags() {
        // Case 1: VGA (DS:9B26 == 2, DS:4F96 == 0) -> screen -> back.
        val dsVga = DsImage().apply { w16(0x9B26, 2); w16(0x4F96, 0) }
        val gVga = Gfx(dsVga, Display(), tables)
        gVga.display.screen.clear(0x11)
        gVga.display.back.clear(0x22)
        gVga.saveBackOnVga()
        assertTrue(gVga.display.back.pixels.all { it == 0x11.toByte() })
        assertTrue(gVga.display.screen.pixels.all { it == 0x11.toByte() })

        // Case 2: DS:4F96 == 1 (DS:9B26 == 0) -> screen -> back.
        val dsFlag = DsImage().apply { w16(0x9B26, 0); w16(0x4F96, 1) }
        val gFlag = Gfx(dsFlag, Display(), tables)
        gFlag.display.screen.clear(0x44)
        gFlag.display.back.clear(0x55)
        gFlag.saveBackOnVga()
        assertTrue(gFlag.display.back.pixels.all { it == 0x44.toByte() })
        assertTrue(gFlag.display.screen.pixels.all { it == 0x44.toByte() })

        // Case 3: DS:9B26 == 0, DS:4F96 == 0 -> back -> screen.
        val dsCopy = DsImage().apply { w16(0x9B26, 0); w16(0x4F96, 0) }
        val gCopy = Gfx(dsCopy, Display(), tables)
        gCopy.display.screen.clear(0x66)
        gCopy.display.back.clear(0x77)
        gCopy.saveBackOnVga()
        assertTrue(gCopy.display.screen.pixels.all { it == 0x77.toByte() })
        assertTrue(gCopy.display.back.pixels.all { it == 0x77.toByte() })
    }

    /** `selectFont` copies exactly 10 bytes from descriptor address to `DS:9B56` (`Gfx.FONT_DS`). */
    @Test
    fun selectFontCopiesTenBytesToFontDs() {
        val ds = DsImage()
        val src = FontLoader.FONT1_DESCRIPTOR_DS
        val expected = byteArrayOf(0x12, 0x34, 0x56, 0x78, 0x9A.toByte(), 0xBC.toByte(), 0x09, 0x02, 0x01, 0x00)
        expected.forEachIndexed { i, b -> ds.w8(src + i, b.toInt() and 0xFF) }
        ds.w8(src + 10, 0xEE)
        ds.w8(Gfx.FONT_DS + 10, 0x5A)

        val g = Gfx(ds, Display(), tables)
        g.selectFont(src)

        assertContentEquals(expected, ds.bytes.copyOfRange(Gfx.FONT_DS, Gfx.FONT_DS + 10))
        assertEquals(0x5A, ds.u8(Gfx.FONT_DS + 10), "11th byte after FONT_DS must remain untouched")
    }

    /** `017f:5D29` / `5D20`: `playSong` deduplicates via `DS:3EEE`, `stopSong` resets `DS:3EEE = 0xFF`. */
    @Test
    fun playSongAndStopSongDeduplicateViaDs3eee() {
        val events = mutableListOf<String>()
        val sink = object : MusicSink {
            override fun play(song: Int) { events += "play:$song" }
            override fun stop() { events += "stop" }
        }
        val ds = SyntheticBoot.ds().apply { w8(GameMachine.CURRENT_SONG_DS, 0xFF) }
        val m = GameMachine(ds, SyntheticBoot.assets(), music = sink)

        m.playSong(13)
        m.playSong(13)
        assertEquals(listOf("play:13"), events)
        assertEquals(13, ds.u8(GameMachine.CURRENT_SONG_DS))

        // 8-bit truncation: 0x10D & 0xFF == 13 -> still deduped.
        m.playSong(0x10D)
        assertEquals(listOf("play:13"), events)

        m.stopSong()
        assertEquals(listOf("play:13", "stop"), events)
        assertEquals(0xFF, ds.u8(GameMachine.CURRENT_SONG_DS))

        m.playSong(13)
        assertEquals(listOf("play:13", "stop", "play:13"), events)
        assertEquals(13, ds.u8(GameMachine.CURRENT_SONG_DS))
    }
}
