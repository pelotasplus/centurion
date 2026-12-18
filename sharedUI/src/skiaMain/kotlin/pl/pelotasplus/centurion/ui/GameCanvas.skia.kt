package pl.pelotasplus.centurion.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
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
