package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveStorage

/**
 * In-memory stub for Wasm/browser targets; persistent browser IndexedDB/localStorage and mobile
 * app-private file storage are out of scope in Plan 3f and deferred to Phase 7 when those targets
 * replace placeholder `App()`.
 */
actual fun platformSaveStorage(): SaveStorage = MemorySaveStorage()
