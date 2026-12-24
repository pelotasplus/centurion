package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.render.Framebuffer

expect fun uploadFramebuffer(framebuffer: Framebuffer, palette: Palette): ImageBitmap

/** The whole multiple of [src] that is shrunk to [dst]; null if [dst] is one itself, and nothing needs smoothing. */
internal fun prescale(dst: IntSize, src: IntSize): IntSize? {
    if (dst.width % src.width == 0 && dst.height % src.height == 0) return null
    fun up(dst: Int, src: Int) = (dst + src - 1) / src * src
    return IntSize(up(dst.width, src.width), up(dst.height, src.height))
}

/** Whether the window draws on the graphics card; asked at each draw, as it may change. The desktop's window knows; elsewhere the platform does. */
val LocalDrawsOnGpu = staticCompositionLocalOf { { platformDrawsOnGpu } }

/**
 * Draws [image] into [dst] as [EnlargedImage] does, but without the bitmap in between. Only for a graphics card: without
 * one it is several times slower. False, and nothing drawn, where the platform cannot.
 */
internal expect fun DrawScope.drawByShader(image: ImageBitmap, between: IntSize, dst: IntRect): Boolean

/** An image enlarged with sharp edges, once for each image and size. Up to 46 MB on a 5K screen, so the bitmap is used again. */
internal class EnlargedImage {
    private var from: ImageBitmap? = null
    private var enlarged: ImageBitmap? = null

    /** For tests. */
    var made = 0
        private set

    fun of(image: ImageBitmap, size: IntSize): ImageBitmap {
        val old = enlarged?.takeIf { it.width == size.width && it.height == size.height }
        if (old != null && from === image) return old
        val target = old ?: ImageBitmap(size.width, size.height, hasAlpha = false)
        Canvas(target).drawImageRect(
            image,
            srcSize = IntSize(image.width, image.height),
            dstSize = size,
            paint = Paint().apply { filterQuality = FilterQuality.None },
        )
        enlarged = target
        from = image
        made++
        return target
    }

    /** Enlarged to [between] and shrunk smoothly into [dst]. */
    fun DrawScope.draw(image: ImageBitmap, between: IntSize, dst: IntRect) = drawImage(
        of(image, between), srcSize = between, dstOffset = dst.topLeft, dstSize = dst.size, filterQuality = FilterQuality.Low,
    )
}

/**
 * Draws [framebuffer] stretched to 4:3, letterboxed on black, its rows and columns as even as the size allows (Q-VIDEO-01).
 * Bump [frameVersion] when the framebuffer or palette changed in place.
 */
@Composable
fun GameCanvas(framebuffer: Framebuffer, palette: Palette, modifier: Modifier = Modifier, frameVersion: Long = 0L) {
    val image = remember(framebuffer, palette, frameVersion) { uploadFramebuffer(framebuffer, palette) }
    val enlarged = remember { EnlargedImage() }
    val onGpu = LocalDrawsOnGpu.current
    Canvas(modifier) {
        drawRect(Color.Black)
        val dst = CanvasMapping.destRect(size.width, size.height)
        if (dst.isEmpty) return@Canvas
        val src = IntSize(framebuffer.width, framebuffer.height)
        val place = IntRect(IntOffset(dst.left.toInt(), dst.top.toInt()), IntSize(dst.width.toInt(), dst.height.toInt()))
        val between = prescale(place.size, src)
        if (between != null) {
            if (!onGpu() || !drawByShader(image, between, place)) with(enlarged) { draw(image, between, place) }
        } else {
            drawImage(image, srcSize = src, dstOffset = place.topLeft, dstSize = place.size, filterQuality = FilterQuality.None)
        }
    }
}
