package pl.pelotasplus.centurion.ui

/** A phone's or tablet's browser; not a laptop whose screen can also be touched. */
actual fun platformTouchControls(): Boolean = fingerFirst()

@OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
private fun fingerFirst(): Boolean = js("window.matchMedia('(pointer: coarse)').matches")
