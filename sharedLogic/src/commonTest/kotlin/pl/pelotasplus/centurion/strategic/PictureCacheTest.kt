package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.state.DsImage
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 017f:13A8 slot 0 and the 88A7 in-place expansion (chani "THE PICTURE CACHE"). */
class PictureCacheTest {
    private val t = IntArray(16) { 100 + it }
    private val tables = PaletteTables(listOf(t))

    private val cbm = CBM_2X1

    companion object {
        /** 2x1 CBM: width 2, hot 0,0, bpr 1, height 1, key 0, palette 0, size 1; LZSS one literal [b]. */
        fun cbm2x1(b: Int) = byteArrayOf(2, 0, 0, 0, 0, 0, 1, 1, 0, 0, 1, 0, 0, 0, 0x01, b.toByte())
        val CBM_2X1 = cbm2x1(0x88)
    }

    private class Src(private val cbm: ByteArray) : StrategicAssets {
        var reads = 0
        override val mapCbm: ByteArray get() = cbm.also { reads++ }
        override val newGame: ByteArray get() = error("unused")
    }

    @Test
    fun Q_GFX_01_lastPixelReadsItsOverwrittenByte() {
        val ds = DsImage()
        val src = Src(cbm)
        val cache = PictureCache(ds, tables, src)
        assertFalse(cache.loaded(0))
        cache.ensure(0)
        assertTrue(cache.loaded(0))
        assertEquals(0xFFFF, ds.u16(0x0254))
        val p = cache.map
        assertEquals(2, p.width)
        assertEquals(1, p.height)
        assertEquals(-1, p.key)
        assertFalse(p.usesPaletteTable)
        assertContentEquals(listOf(t[8], t[t[8] and 15]), p.pixels.map { it.toInt() and 0xFF })
        cache.ensure(0)
        assertEquals(1, src.reads)
    }

    /** 0x8A: high nibble 8 is pixel 0 and overwrites the byte; last = t[t[8] & 15], not t[t[10] & 15] or t[10]. */
    @Test
    fun Q_GFX_01_lastPixelUsesTheHighNibble() {
        val p = PictureCache(DsImage(), tables, Src(cbm2x1(0x8A))).apply { ensure(0) }.map
        assertContentEquals(listOf(t[8], t[t[8] and 15]), p.pixels.map { it.toInt() and 0xFF })
    }

    /** 13A8 returns early when the slot's handle is already set. */
    @Test
    fun ensureKeepsAnExistingHandle() {
        val ds = DsImage()
        val cache = PictureCache(ds, tables, Src(cbm))
        cache.ensure(0)
        ds.w16(0x0254, 0x1234)
        cache.ensure(0)
        assertEquals(0x1234, ds.u16(0x0254))
    }

    @Test
    fun loadedReadsTheSlotHandle() {
        val ds = DsImage()
        val cache = PictureCache(ds, tables, Src(cbm))
        ds.w16(0x0250 + 8 * 2 + 4, 1)
        assertTrue(cache.loaded(2))
        assertFalse(cache.loaded(1))
    }

    /** `ov3:B103`: slot 4 (`DS:0270`) is `MGLAD/ARENABTM.CBM`; loading it clears the other handles (`13DA..13EC`). */
    @Test
    fun slot4LoadsAndEvictsTheOthers() {
        val asked = mutableListOf<String>()
        val src = object : StrategicAssets {
            override val mapCbm = CBM_2X1
            override val newGame: ByteArray get() = error("unused")
            override fun mglad(name: String) = cbm2x1(0x8A).also { asked += name }
        }
        val ds = DsImage()
        val cache = PictureCache(ds, tables, src)
        assertFailsWith<IllegalStateException> { cache.arenaBtm }
        cache.ensure(0)
        for (k in 1..3) ds.w16(0x0254 + 8 * k, 0x1111)
        cache.ensure(4)
        assertTrue(cache.loaded(4))
        assertFalse(cache.loaded(0))
        assertEquals(listOf(0, 0, 0, 0, 0xFFFF), List(5) { ds.u16(0x0254 + 8 * it) })
        assertFailsWith<IllegalStateException> { cache.map }
        // Q-GFX-01, as in the other slots.
        assertContentEquals(listOf(t[8], t[t[8] and 15]), cache.arenaBtm.pixels.map { it.toInt() and 0xFF })
        cache.ensure(0)
        assertFailsWith<IllegalStateException> { cache.arenaBtm }
        cache.ensure(4)
        assertEquals(listOf("ARENABTM.CBM"), asked)
    }

    @Test
    fun missingThrows() {
        assertFailsWith<IllegalStateException> { StrategicAssets.Missing.mapCbm }
        assertFailsWith<IllegalStateException> { StrategicAssets.Missing.newGame }
        assertFailsWith<IllegalStateException> { StrategicAssets.Missing.mglad("ARENABTM.CBM") }
        assertFailsWith<IllegalStateException> { PictureCache(DsImage(), tables, Src(cbm)).map }
    }
}
