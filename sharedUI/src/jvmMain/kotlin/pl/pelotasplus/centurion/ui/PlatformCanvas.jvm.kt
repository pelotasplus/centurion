package pl.pelotasplus.centurion.ui

import androidx.compose.ui.input.pointer.PointerIcon

/** The window knows, and provides it. */
internal actual val platformDrawsOnGpu: Boolean = false

internal actual val platformCanvasPointer: PointerIcon = PointerIcon.Default
