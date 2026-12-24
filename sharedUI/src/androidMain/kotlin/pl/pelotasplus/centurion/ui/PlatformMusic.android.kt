package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.data.LoadResult

internal actual fun platformMusic(data: LoadResult): MusicPlayer = MusicPlayer.silent()
