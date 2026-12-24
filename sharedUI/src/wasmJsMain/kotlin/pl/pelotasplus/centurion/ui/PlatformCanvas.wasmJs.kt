package pl.pelotasplus.centurion.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.fromKeyword

/** WebGL. The bitmap in between would take over 100 ms for each frame. */
internal actual val platformDrawsOnGpu: Boolean = true

@OptIn(ExperimentalComposeUiApi::class)
internal actual val platformCanvasPointer: PointerIcon = PointerIcon.fromKeyword("none")
