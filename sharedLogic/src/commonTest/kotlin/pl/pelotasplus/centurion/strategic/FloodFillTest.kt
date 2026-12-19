package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.Display
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import kotlin.test.Test
import kotlin.test.assertEquals

/** Listing `22EA`: scanline fill, 500-point ring, stops at x >= 319, skips pops with y >= 199 (Q-MAP-01). */
class FloodFillTest {
    private val tables = PaletteTables(List(33) { t -> IntArray(16) { (t * 16 + it) and 0xFF } })

    private fun gfx() = Gfx(DsImage(), Display(), tables)

    private fun Framebuffer.rect(x1: Int, y1: Int, x2: Int, y2: Int, c: Int) = fill(x1, y1, x2, y2, c)

    private fun count(fb: Framebuffer, c: Int) = fb.pixels.count { (it.toInt() and 0xFF) == c }

    @Test
    fun fillsA5x5Region() {
        val g = gfx()
        val fb = g.display.target
        fb.rect(10, 10, 14, 14, 6)
        fb.set(15, 12, 7) // neighbour of another colour stays
        val stats = g.floodFill(12, 12, 9)
        assertEquals(25, stats.written)
        assertEquals(25, count(fb, 9))
        assertEquals(0, count(fb, 6))
        assertEquals(7, fb.get(15, 12))
        assertEquals(9, g.ds.u16(0x9AFA))
    }

    @Test
    fun sameColourWritesNothing() {
        val g = gfx()
        g.display.target.rect(10, 10, 14, 14, 9)
        assertEquals(FloodStats(0, 0), g.floodFill(12, 12, 9))
        assertEquals(25, count(g.display.target, 9))
    }

    @Test
    fun column319IsNeverFilled_Q_MAP_01() {
        val g = gfx()
        val fb = g.display.target
        fb.rect(315, 10, 319, 12, 6)
        assertEquals(12, g.floodFill(316, 11, 9).written)
        for (y in 10..12) {
            for (x in 315..318) assertEquals(9, fb.get(x, y), "($x,$y)")
            assertEquals(6, fb.get(319, y), "(319,$y)")
        }
    }

    @Test
    fun row199IsNeverFilled_Q_MAP_01() {
        val g = gfx()
        val fb = g.display.target
        fb.rect(20, 197, 24, 199, 6)
        assertEquals(10, g.floodFill(22, 197, 9).written)
        for (x in 20..24) assertEquals(6, fb.get(x, 199))
    }
}
