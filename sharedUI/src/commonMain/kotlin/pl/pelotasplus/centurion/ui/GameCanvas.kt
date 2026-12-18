package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.render.Framebuffer
import kotlin.math.roundToInt

expect fun uploadFramebuffer(framebuffer: Framebuffer, palette: Palette): ImageBitmap

/** Draws [framebuffer] stretched to 4:3, letterboxed on black, nearest-neighbour. */
@Composable
fun GameCanvas(framebuffer: Framebuffer, palette: Palette, modifier: Modifier = Modifier) {
    val image = remember(framebuffer, palette) { uploadFramebuffer(framebuffer, palette) }
    Canvas(modifier) {
        drawRect(Color.Black)
        val scale = minOf(size.width / 4f, size.height / 3f)
        val dst = Size(4f * scale, 3f * scale)
        if (dst.width < 1f || dst.height < 1f) return@Canvas
        val at = Offset((size.width - dst.width) / 2f, (size.height - dst.height) / 2f)
        drawImage(
            image,
            srcSize = IntSize(framebuffer.width, framebuffer.height),
            dstOffset = IntOffset(at.x.roundToInt(), at.y.roundToInt()),
            dstSize = IntSize(dst.width.roundToInt(), dst.height.roundToInt()),
            filterQuality = FilterQuality.None,
        )
    }
}
