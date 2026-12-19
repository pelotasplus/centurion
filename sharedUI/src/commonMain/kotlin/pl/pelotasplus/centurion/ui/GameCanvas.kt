package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.render.Framebuffer

expect fun uploadFramebuffer(framebuffer: Framebuffer, palette: Palette): ImageBitmap

/**
 * Draws [framebuffer] stretched to 4:3, letterboxed on black, nearest-neighbour.
 * Bump [frameVersion] when the framebuffer or palette changed in place.
 */
@Composable
fun GameCanvas(framebuffer: Framebuffer, palette: Palette, modifier: Modifier = Modifier, frameVersion: Long = 0L) {
    val image = remember(framebuffer, palette, frameVersion) { uploadFramebuffer(framebuffer, palette) }
    Canvas(modifier) {
        drawRect(Color.Black)
        val dst = CanvasMapping.destRect(size.width, size.height)
        if (dst.isEmpty) return@Canvas
        drawImage(
            image,
            srcSize = IntSize(framebuffer.width, framebuffer.height),
            dstOffset = IntOffset(dst.left.toInt(), dst.top.toInt()),
            dstSize = IntSize(dst.width.toInt(), dst.height.toInt()),
            filterQuality = FilterQuality.None,
        )
    }
}
