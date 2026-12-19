package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.archive.BlockCodec
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.LoadResult

interface StrategicAssets {
    /** MMAP/MAP.CBM stored block (header + LZSS). */
    val mapCbm: ByteArray
    /** CENT/NEWGAME.LZW decoded, 1780 bytes. */
    val newGame: ByteArray

    /** No strategic data (boot-only machines); any access throws. */
    object Missing : StrategicAssets {
        override val mapCbm: ByteArray get() = error("no strategic assets")
        override val newGame: ByteArray get() = error("no strategic assets")
    }
}

fun GameAssets.strategic(ready: LoadResult.Ready): StrategicAssets {
    fun archive(name: String) = Archive.parse(ready.files.getValue("$name.DIR"), ready.files.getValue("$name.DAT"))
    val map = archive("MMAP").stored("MAP.CBM")
    val newGame = BlockCodec.decodePacked(archive("CENT").stored("NEWGAME.LZW"))
    return object : StrategicAssets {
        override val mapCbm = map
        override val newGame = newGame
    }
}
