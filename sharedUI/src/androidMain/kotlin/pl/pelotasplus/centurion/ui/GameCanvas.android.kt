package pl.pelotasplus.centurion.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.toArgb

actual fun uploadFramebuffer(framebuffer: Framebuffer, palette: Palette): ImageBitmap =
    Bitmap.createBitmap(framebuffer.toArgb(palette), framebuffer.width, framebuffer.height, Bitmap.Config.ARGB_8888)
        .asImageBitmap()

/** Shaders need Android 13. */
internal actual fun DrawScope.drawByShader(image: ImageBitmap, between: IntSize, dst: IntRect): Boolean = false
