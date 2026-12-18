package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.render.Blitter
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.OvlDgroup
import java.awt.image.BufferedImage
import java.io.File
import java.io.IOException
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Compares RGB (alpha ignored) with a golden PNG; null when equal, else the failure. Only 8-bit sRGB
 * (RGB, RGBA, indexed) is accepted: getRGB would gamma-convert gray or rescale 16-bit samples.
 */
fun compareGolden(actualArgb: IntArray, expectedPngPath: String, width: Int = 320, height: Int = 200): String? {
    val file = File(expectedPngPath)
    if (!file.isFile) return "missing: $expectedPngPath"
    val img = try {
        ImageIO.read(file)
    } catch (e: IOException) {
        return "unreadable: $expectedPngPath: ${e.message}"
    } ?: return "not a PNG: $expectedPngPath"
    val cm = img.colorModel
    if (!cm.colorSpace.isCS_sRGB || cm.componentSize.any { it != 8 }) return "unsupported image type ${img.type}: need 8-bit sRGB"
    if (img.width != width || img.height != height) return "size ${img.width}x${img.height} expected=${width}x$height"
    require(actualArgb.size == width * height) { "actual has ${actualArgb.size} pixels, expected ${width * height}" }
    val expectedRgb = img.getRGB(0, 0, width, height, null, 0, width)
    for (i in expectedRgb.indices) {
        val e = expectedRgb[i] and 0xFFFFFF
        val a = actualArgb[i] and 0xFFFFFF
        if (e != a) return "${i % width},${i / width} expected=0x%06x actual=0x%06x".format(e, a)
    }
    return null
}

class GoldenRenderTest {
    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

    private fun tempPng(argb: IntArray, w: Int, h: Int): File {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, w, h, argb, 0, w) }
        return File.createTempFile("golden", ".png").apply { deleteOnExit(); ImageIO.write(img, "png", this) }
    }

    @Test
    fun compareGoldenAcceptsIdenticalIgnoringAlpha() {
        val argb = IntArray(6) { 0xFF000000.toInt() or (it * 0x102030) }
        val png = tempPng(argb, 3, 2)
        assertNull(compareGolden(IntArray(6) { argb[it] and 0xFFFFFF }, png.path, 3, 2))
    }

    @Test
    fun compareGoldenReportsFirstDifference() {
        val argb = IntArray(6) { 0xFF000000.toInt() or (it * 0x102030) }
        val png = tempPng(argb, 3, 2)
        argb[4] = 0xFF123456.toInt()
        assertEquals("1,1 expected=0x4080c0 actual=0x123456", compareGolden(argb, png.path, 3, 2))
    }

    @Test
    fun compareGoldenRejectsWrongSize() {
        val png = tempPng(IntArray(6), 3, 2)
        assertEquals("size 3x2 expected=2x3", compareGolden(IntArray(6), png.path, 2, 3))
    }

    @Test
    fun compareGoldenRejectsGray() {
        val img = BufferedImage(3, 2, BufferedImage.TYPE_BYTE_GRAY)
        val png = File.createTempFile("golden", ".png").apply { deleteOnExit(); ImageIO.write(img, "png", this) }
        assertEquals("unsupported image type ${BufferedImage.TYPE_BYTE_GRAY}: need 8-bit sRGB", compareGolden(IntArray(6), png.path, 3, 2))
    }

    @Test
    fun compareGoldenAcceptsIndexed() {
        val img = BufferedImage(3, 2, BufferedImage.TYPE_BYTE_INDEXED).apply { setRGB(1, 1, 0xFFFFFF) }
        val png = File.createTempFile("golden", ".png").apply { deleteOnExit(); ImageIO.write(img, "png", this) }
        assertNull(compareGolden(IntArray(6) { if (it == 4) 0xFFFFFF else 0 }, png.path, 3, 2))
    }

    @Test
    fun compareGoldenReportsMissingFile() {
        val path = File(System.getProperty("java.io.tmpdir"), "no-such-golden-${System.nanoTime()}.png").path
        assertEquals("missing: $path", compareGolden(IntArray(6), path, 3, 2))
    }

    @Test
    fun romulusMatchesGolden() {
        val dir = TestData.dataDirOrSkip() ?: return
        fun archive(name: String) = Archive.parse(TestData.readGameFile(dir, "$name.DIR"), TestData.readGameFile(dir, "$name.DAT"))
        val cmap = Palette.parseCmap(archive("CENT").stored("CMAP.BIN"))
        val tables = PaletteTables.fromDs(OvlDgroup.load(TestData.readGameFile(dir, "OVL0.OVL")))
        val pic = CbmDecoder.decode(archive("MINIT").stored("ROMULUS.CBM"), tables)
        val fb = Framebuffer()
        Blitter.draw(fb, pic, 0, 0, tables, transparent = false)
        val argb = fb.toArgb(cmap)
        assertNull(compareGolden(argb, File(goldenDir, "romulus.png").path))
        println("ROMULUS: %,d/%,d pixels equal".format(Locale.ROOT, argb.size, argb.size))
    }
}
