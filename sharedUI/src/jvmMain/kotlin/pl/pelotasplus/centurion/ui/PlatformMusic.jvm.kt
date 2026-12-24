package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.data.LoadResult

/** The desktop app brings its own: [desktopMusic]. */
internal actual fun platformMusic(data: LoadResult): MusicPlayer = MusicPlayer.silent()
