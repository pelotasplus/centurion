package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import kotlin.test.Test
import kotlin.test.assertEquals

/** MNEGO TEXT blocks (chani L2183–2193): `04B8` copy and `6501` variant pick. */
class NegoTextTest {
    /** "a~b", "c": offsets 6, 0x0A, 0x0C. */
    private val text = NegoText(byteArrayOf(0x06, 0, 0x0A, 0, 0x0C, 0, 0x61, 0x7E, 0x62, 0, 0x63, 0))

    private fun pick(n: Int, a: Int, b: Int): Triple<String, DsImage, Rng> {
        val ds = DsImage()
        val rng = Rng(ds).apply { seed(a, b) }
        return Triple(text.pick(ds, rng, n), ds, rng)
    }

    @Test
    fun parse() {
        assertEquals(2, text.count)
        assertEquals("a~b", text.raw(0))
        assertEquals("c", text.raw(1))
    }

    @Test
    fun pickVariants() {
        // rand(3) 0 → r 1: one pass cuts at the first '~'.
        pick(0, 0xF729, 0x75A9).let { (s, ds, rng) ->
            assertEquals("a", s)
            assertEquals(0x1E54 to 0x32A4, rng.state())
            assertEquals(0, ds.u8(MESSAGE + 1))
            assertEquals("a", ds.cstr(MESSAGE))
        }
        // rand(3) 1 → r 2.
        pick(0, 0x1B0F, 0xE6F9).let { (s, ds, rng) ->
            assertEquals("b", s)
            assertEquals(0x3B22 to 0x4654, rng.state())
            assertEquals(0, ds.u8(MESSAGE + 1))
        }
        // rand(3) 2 → r 3: variant min(3, 2) − 1.
        pick(0, 0x1FAD, 0x37D3).let { (s, ds, rng) ->
            assertEquals("b", s)
            assertEquals(0xEFC8 to 0x011A, rng.state())
            assertEquals(0, ds.u8(MESSAGE + 1))
            assertEquals("b", ds.cstr(MESSAGE + 2))
        }
    }

    @Test
    fun pickOneVariant() {
        val (s, ds, rng) = pick(1, 0xF729, 0x75A9)
        assertEquals("c", s)
        assertEquals("c", ds.cstr(MESSAGE))
        assertEquals(0x1E54 to 0x32A4, rng.state())
    }

    @Test
    fun Q_NEGO_03_noString() {
        assertEquals("", text.raw(2))
        assertEquals("", text.raw(200))
        // A stale byte in AC60 must be overwritten by the empty copy.
        val ds = DsImage().apply { w8(MESSAGE, 0x7A) }
        val rng = Rng(ds).apply { seed(0xF729, 0x75A9) }
        val s = text.pick(ds, rng, 2)
        assertEquals("", s)
        assertEquals("", ds.cstr(MESSAGE))
        assertEquals(0x1E54 to 0x32A4, rng.state())
    }

    @Test
    fun copyNoDraw() {
        val ds = DsImage()
        val rng = Rng(ds).apply { seed(0xF729, 0x75A9) }
        assertEquals("a~b", text.copy(ds, 0))
        assertEquals("a~b", ds.cstr(MESSAGE))
        assertEquals(0xF729 to 0x75A9, rng.state())
    }
}
