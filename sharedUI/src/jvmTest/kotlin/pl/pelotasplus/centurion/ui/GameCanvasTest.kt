package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.picture.Rgb
import pl.pelotasplus.centurion.render.Framebuffer
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class GameCanvasTest {
    private val black = Rgb(0, 0, 0)
    private val white = Rgb(255, 255, 255)
    private val src = IntSize(320, 200)

    /** Color 0 is black, color 1 [one]. */
    private fun palette(one: Rgb = white) = Palette(List(Palette.SIZE) { if (it == 1) one else black })

    private inner class Host(w: Int, h: Int) : AutoCloseable {
        val screen = Framebuffer()
        var palette by mutableStateOf(palette())
        private var version by mutableStateOf(0L)
        val scene = ImageComposeScene(w, h, Density(1f)) { GameCanvas(screen, palette, Modifier.fillMaxSize(), version) }

        /** The colors of all pixels, row by row. */
        fun draw(): IntArray {
            version++
            Snapshot.sendApplyNotifications()
            return pixels(scene.render(version * 1_000_000))
        }

        override fun close() = scene.close()
    }

    private fun pixels(image: Image): IntArray {
        val bitmap = Bitmap.makeFromImage(image)
        return IntArray(image.width * image.height) { bitmap.getColor(it % image.width, it / image.width) and 0xFFFFFF }
    }

    private fun IntArray.brightness() = sumOf { (it and 0xFF).toLong() }

    /** The brightest and the darkest of [n] lines, each drawn alone, as a share of their mean. */
    private fun weights(w: Int, h: Int, n: Int, line: Framebuffer.(Int) -> Unit): ClosedFloatingPointRange<Double> = Host(w, h).use { host ->
        val sums = List(n) { host.screen.clear(); host.screen.line(it); host.draw().brightness() }
        (sums.min() / sums.average())..(sums.max() / sums.average())
    }

    private fun rows(w: Int, h: Int) = weights(w, h, 200) { fill(0, it, 319, it, 1) }
    private fun columns(w: Int, h: Int) = weights(w, h, 320) { fill(it, 0, it, 199, 1) }

    @Test
    fun everyRowHasTheSameWeightAt960x720() {
        val rows = rows(960, 720)
        println("row weights at 960x720: $rows")
        assertTrue(rows.start >= 0.975 && rows.endInclusive <= 1.025, "$rows")
    }

    @Test
    fun exactMultiplesStaySharp() = Host(1600, 1200).use { host ->
        for (y in 0 until 200) for (x in 0 until 320) host.screen.set(x, y, (x + y) % 2)
        assertEquals(setOf(0, 0xFFFFFF), host.draw().toSet())
    }

    @Test
    fun aTinyWindowDoesNotCrash() {
        for ((w, h) in listOf(1 to 1, 2 to 2, 7 to 300, 300 to 7, 200 to 150)) Host(w, h).use { it.draw() }
    }

    @Test
    fun prescaleRoundsUpToWholeMultiples() {
        assertNull(prescale(IntSize(1600, 1200), src))
        assertNull(prescale(IntSize(320, 200), src))
        assertEquals(IntSize(960, 800), prescale(IntSize(960, 720), src))
        assertEquals(IntSize(1280, 1000), prescale(IntSize(1280, 960), src))
        assertEquals(IntSize(1280, 1000), prescale(IntSize(961, 801), src))
        assertEquals(src, prescale(IntSize(4, 3), src))
        assertEquals(IntSize(3840, 3000), prescale(IntSize(3840, 2880), src), "a 5K screen")
    }

    /** Where the pointer expects it. */
    @Test
    fun thePictureFillsItsPlaceToTheEdge() {
        for ((w, h) in listOf(960 to 720, 1000 to 720, 961 to 903, 640 to 480)) Host(w, h).use { host ->
            host.screen.fill(0, 0, 319, 199, 1)
            val rect = CanvasMapping.destRect(w.toFloat(), h.toFloat())
            val drawn = host.draw()
            for (y in 0 until h) for (x in 0 until w) {
                val inside = x >= rect.left && x < rect.right && y >= rect.top && y < rect.bottom
                assertEquals(if (inside) 0xFFFFFF else 0, drawn[y * w + x], "${w}x$h at $x,$y")
            }
        }
    }

    /** Fades and the animated colors change the palette alone. */
    @Test
    fun everyFrameShowsItsPictureAndPalette() = Host(960, 720).use { host ->
        host.screen.fill(0, 0, 319, 199, 1)
        for (color in listOf(Rgb(200, 0, 0), Rgb(100, 0, 0), Rgb(0, 0, 50))) {
            host.palette = palette(color)
            assertEquals(setOf((color.r shl 16) or color.b), host.draw().toSet())
        }
        host.screen.clear()
        assertEquals(setOf(0), host.draw().toSet(), "drawn in place")
    }

    @Test
    fun aNewSizeShowsTheWholePicture() = Host(960, 720).use { host ->
        host.screen.fill(0, 0, 319, 199, 1)
        host.draw()
        for ((w, h) in listOf(1280 to 960, 640 to 480, 1600 to 1200)) {
            host.scene.constraints = Constraints.fixed(w, h)
            assertTrue(host.draw().take(640).all { it == 0xFFFFFF }, "${w}x$h")
        }
    }

    /** The window on a graphics card draws by shader; all other tests here see the bitmap. */
    @Test
    fun theShaderDrawsWhatTheBitmapWouldGive() {
        val random = Random(1)
        val colors = Palette(List(Palette.SIZE) { Rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)) })
        val screen = Framebuffer().apply { for (i in pixels.indices) pixels[i] = random.nextInt(Palette.SIZE).toByte() }
        val image = uploadFramebuffer(screen, colors)
        for ((w, h) in listOf(960 to 720, 961 to 721, 640 to 480, 1280 to 960, 2979 to 2234, 200 to 150)) {
            val size = IntSize(w, h)
            val dst = IntRect(IntOffset(3, 5), size)
            fun draw(how: DrawScope.() -> Unit): IntArray {
                val scene = ImageComposeScene(w + 6, h + 10, Density(1f)) { Canvas(Modifier.fillMaxSize()) { how() } }
                return try { pixels(scene.render(0)) } finally { scene.close() }
            }
            val between = prescale(size, src)!!
            val shader = draw { assertTrue(drawByShader(image, between, dst)) }
            val bitmap = draw { with(EnlargedImage()) { draw(image, between, dst) } }
            fun worst(shift: Int) = shader.indices.maxOf { abs((shader[it] shr shift and 0xFF) - (bitmap[it] shr shift and 0xFF)) }
            val difference = maxOf(worst(0), worst(8), worst(16))
            println("shader and bitmap at ${w}x$h: $difference of 255 apart at most")
            assertTrue(difference <= 2, "${w}x$h: $difference")
        }
    }

    /** Asked for each frame: the window may fall back to drawing without the graphics card. */
    @Test
    fun theCanvasAsksHowToDraw() {
        var onGpu = true
        var asked = 0
        val screen = Framebuffer().apply { fill(0, 0, 319, 199, 1) }
        var version by mutableStateOf(0L)
        val scene = ImageComposeScene(960, 720, Density(1f)) {
            CompositionLocalProvider(LocalDrawsOnGpu provides { asked++; onGpu }) { GameCanvas(screen, palette(), Modifier.fillMaxSize(), version) }
        }
        try {
            for (on in listOf(true, false)) {
                onGpu = on
                val before = asked
                version++
                Snapshot.sendApplyNotifications()
                assertEquals(setOf(0xFFFFFF), pixels(scene.render(version * 1_000_000)).toSet(), "gpu $on")
                assertTrue(asked > before)
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun theEnlargedPictureIsMadeOncePerImageAndSize() {
        val enlarged = EnlargedImage()
        val (a, b) = List(2) { ImageBitmap(320, 200) }
        val big = enlarged.of(a, IntSize(960, 800))
        assertEquals(960 to 800, big.width to big.height)
        assertEquals(1, enlarged.made)
        assertSame(big, enlarged.of(a, IntSize(960, 800)))
        assertEquals(1, enlarged.made)
        assertSame(big, enlarged.of(b, IntSize(960, 800)), "the memory is used again")
        assertEquals(2, enlarged.made)
        assertNotSame(big, enlarged.of(b, IntSize(1280, 1000)))
        assertEquals(3, enlarged.made)
    }
}
