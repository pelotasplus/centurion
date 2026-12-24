package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.data.LoadResult

/** The player for the songs in the game's files; silent where there is none. Its owner closes it. */
internal expect fun platformMusic(data: LoadResult): MusicPlayer
