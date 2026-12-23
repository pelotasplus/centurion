package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.boot.BootAssets
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.timing.GameScheduler

/** Data-free [GameSession]s for shell tests. */
object TestSessions {
    val assets = object : BootAssets {
        private val pic = Picture(1, 1, 0, 0, 0, 0, ByteArray(1), true)
        override val cmap = ByteArray(750)
        override val places = ByteArray(66 * 20)
        override val romulus = pic
        override val title = pic
        override val world = pic
        override val mmenu = emptyList<Picture>()
        override val init = emptyList<Picture>()
        override val init2 = emptyList<Picture>()
    }

    /** DS with the shipped keypad table and mouse range only. */
    fun keypadDs(): DsImage = DsImage().apply {
        listOf(0x0A, 0x08, 0x09, 0x04, 0x02, 0x80, 0x01, 0x01, 0x06, 0x04, 0x05).forEachIndexed { i, b -> w8(0xA6 + i, b) }
        w16(0xBA, 0xFFFF); w16(0xC0, 0x13F); w16(0xC2, 0xC7)
    }

    /** An idle script over [ds]. */
    fun session(ds: () -> DsImage = ::DsImage, music: MusicPlayer = MusicPlayer.silent()): GameSession = GameSession(
        LoadResult.Ready(emptyMap()),
        BootOptions(biosTicks = 4),
        machineFactory = { _, _ -> GameMachine(ds(), assets) },
        script = { idle() },
        music = music,
    )

    private suspend fun GameScheduler.idle(): Nothing {
        while (true) nextTick()
    }
}
