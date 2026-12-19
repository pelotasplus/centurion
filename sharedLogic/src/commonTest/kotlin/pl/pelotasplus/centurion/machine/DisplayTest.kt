package pl.pelotasplus.centurion.machine

import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertSame

class DisplayTest {
    private fun cmap(vararg entries: Pair<Int, Triple<Int, Int, Int>>) = ByteArray(750).also { raw ->
        for ((i, c) in entries) {
            raw[i * 3] = c.first.toByte()
            raw[i * 3 + 1] = c.second.toByte()
            raw[i * 3 + 2] = c.third.toByte()
        }
    }

    @Test
    fun biosDefaultMatchesQuestionGreys() {
        val p = VgaDac.biosDefault().toPalette()
        assertEquals(0xFF000000.toInt(), p.argb(0))
        assertEquals(0xFFAAAAAA.toInt(), p.argb(7))
        assertEquals(0xFF555555.toInt(), p.argb(8))
        assertEquals(0xFFFFFFFF.toInt(), p.argb(15))
        assertEquals(Triple(0, 0, 0), VgaDac.biosDefault().get(16))
    }

    @Test
    fun loadCmapInstallsEntries() {
        val dac = VgaDac.biosDefault()
        dac.loadCmap(cmap(0 to Triple(63, 0, 0), 166 to Triple(28, 52, 48), 249 to Triple(1, 2, 3)))
        assertEquals(Triple(63, 0, 0), dac.get(0))
        assertEquals(Triple(28, 52, 48), dac.get(166))
        assertEquals(Triple(1, 2, 3), dac.get(249))
        assertEquals(Triple(0, 0, 0), dac.get(7))
    }

    @Test
    fun qBoot09Dac250To255AreZeroAfterCmap() {
        val dac = VgaDac.biosDefault()
        repeat(256) { dac.set(it, 63, 63, 63) }
        dac.loadCmap(cmap())
        for (i in 250..255) assertEquals(Triple(0, 0, 0), dac.get(i))
    }

    @Test
    fun loadCmapRejectsWrongLength() {
        assertFailsWith<ArchiveFormatException> { VgaDac.biosDefault().loadCmap(ByteArray(768)) }
    }

    @Test
    fun setMasksAndBumpsVersion() {
        val dac = VgaDac.biosDefault()
        val v0 = dac.version
        dac.set(162, 32, 56, 56)
        assertEquals(Triple(32, 56, 56), dac.get(162))
        assertNotEquals(v0, dac.version)
        val v1 = dac.version
        dac.loadCmap(cmap())
        assertNotEquals(v1, dac.version)
        dac.set(1, 0xFF, 0x40, 0x7F)
        assertEquals(Triple(63, 0, 63), dac.get(1))
    }

    @Test
    fun toPaletteExpandsSixBit() {
        val dac = VgaDac.biosDefault()
        dac.set(200, 63, 32, 1)
        val p = dac.toPalette()
        assertEquals(0xFFFF8204.toInt(), p.argb(200))
        assertEquals(0xFF000000.toInt(), p.argb(255))
    }

    @Test
    fun displayStartsOnScreenWithBiosDac() {
        val d = Display()
        assertSame(d.screen, d.target)
        assertNotEquals(d.screen, d.back)
        assertEquals(64_000, d.back.pixels.size)
        assertEquals(0xFFAAAAAA.toInt(), d.dac.toPalette().argb(7))
    }

    @Test
    fun setWrapsIndexTo8Bits() {
        val dac = VgaDac.biosDefault()
        dac.set(256, 1, 2, 3)
        assertEquals(Triple(1, 2, 3), dac.get(0))
    }

    @Test
    fun toPaletteHas256Entries() {
        val p = VgaDac.biosDefault().toPalette()
        p.rgb(255)
        assertFailsWith<IndexOutOfBoundsException> { p.rgb(256) }
    }

    @Test
    fun framebufferRendersThroughDacPalette() {
        val dac = VgaDac.biosDefault()
        dac.set(200, 63, 0, 0)
        val fb = Framebuffer(2, 1)
        fb.set(0, 0, 200)
        fb.set(1, 0, 15)
        assertEquals(listOf(0xFFFF0000.toInt(), 0xFFFFFFFF.toInt()), fb.toArgb(dac.toPalette()).toList())
    }
}
