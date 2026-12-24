package pl.pelotasplus.centurion.ui

import androidx.compose.ui.input.pointer.PointerIcon

/** Whether the platform always draws on a graphics card: see [LocalDrawsOnGpu]. */
internal expect val platformDrawsOnGpu: Boolean

/** Shown over the game, which draws a pointer of its own. */
internal expect val platformCanvasPointer: PointerIcon
