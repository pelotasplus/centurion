package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.archive.BlockCodec
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.picture.SpriteSheetDecoder

interface StrategicAssets {
    /** MMAP/MAP.CBM stored block (header + LZSS). */
    val mapCbm: ByteArray
    /** CENT/NEWGAME.LZW decoded, 1780 bytes. */
    val newGame: ByteArray

    /** MNEGO stored block [name] (CBM, case-insensitive). */
    fun mnego(name: String): ByteArray = error("no MNEGO")

    /** MNEGO block [name] unpacked (`TEXT?.LZW`, `SCOUT.LZW`). */
    fun mnegoBlock(name: String): ByteArray = BlockCodec.decodePacked(mnego(name))

    /** `163B`: MNEGO sprite set `<prefix>HDR.LZW` + `<prefix>DAT.LZW` ("LOVE1", "LOVE2", "TAB"). */
    fun mnegoSprites(prefix: String): List<Picture> =
        SpriteSheetDecoder.decode(mnegoBlock("${prefix}HDR.LZW"), mnegoBlock("${prefix}DAT.LZW"))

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
    val mnego = archive("MNEGO")
    return object : StrategicAssets {
        override val mapCbm = map
        override val newGame = newGame
        override fun mnego(name: String) = mnego.stored(name)
    }
}
