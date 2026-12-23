package pl.pelotasplus.centurion.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.toArgb

actual fun uploadFramebuffer(framebuffer: Framebuffer, palette: Palette): ImageBitmap {
    val argb = framebuffer.toArgb(palette)
    // BGRA_8888 little-endian bytes == ARGB ints.
    val bytes = ByteArray(argb.size * 4)
    for ((i, c) in argb.withIndex()) {
        bytes[i * 4] = c.toByte()
        bytes[i * 4 + 1] = (c shr 8).toByte()
        bytes[i * 4 + 2] = (c shr 16).toByte()
        bytes[i * 4 + 3] = (c ushr 24).toByte()
    }
    val info = ImageInfo(framebuffer.width, framebuffer.height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
    val bitmap = Bitmap()
    check(bitmap.installPixels(info, bytes, info.minRowBytes)) { "installPixels failed" }
    bitmap.setImmutable()
    return bitmap.asComposeImageBitmap()
}

/**
 * The smooth sample of the bitmap in between, without the bitmap: its two neighbours in each direction are the same game
 * pixel, or two that are blended. The halves keep the divisions away from whole numbers.
 * Null if it cannot be made here.
 */
private val prescaled: RuntimeEffect? by lazy {
    val code = """
        uniform shader game;
        uniform float2 shrink; // pixels in between for one on the screen
        uniform float2 times;  // pixels in between for one of the game
        half4 main(float2 at) {
            float2 between = at * shrink - 0.5;
            float2 first = floor((floor(between) + 0.5) / times);
            float2 second = floor((floor(between) + 1.5) / times);
            return game.eval(first + 0.5 + (second - first) * fract(between));
        }
    """.trimIndent()
    runCatching { RuntimeEffect.makeForShader(code) }.getOrNull()
}

internal actual fun DrawScope.drawByShader(image: ImageBitmap, between: IntSize, dst: IntRect): Boolean {
    val effect = prescaled ?: return false
    val source = Image.makeFromBitmap(image.asSkiaBitmap())
    val pixels = source.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE), null)
    val builder = RuntimeShaderBuilder(effect)
    builder.child("game", pixels)
    builder.uniform("shrink", between.width.toFloat() / dst.width, between.height.toFloat() / dst.height)
    builder.uniform("times", (between.width / image.width).toFloat(), (between.height / image.height).toFloat())
    val shader = builder.makeShader()
    val paint = Paint().apply { this.shader = shader }
    drawIntoCanvas {
        val canvas = it.skiaCanvas
        canvas.save()
        canvas.translate(dst.left.toFloat(), dst.top.toFloat())
        canvas.drawRect(Rect.makeWH(dst.width.toFloat(), dst.height.toFloat()), paint)
        canvas.restore()
    }
    for (used in listOf(paint, shader, builder, pixels, source)) used.close()
    return true
}
