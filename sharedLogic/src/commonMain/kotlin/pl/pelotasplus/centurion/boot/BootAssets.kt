package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.archive.BlockCodec
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.picture.RawPictureDecoder
import pl.pelotasplus.centurion.picture.SpriteSheetDecoder
import pl.pelotasplus.centurion.state.OvlDgroup

interface BootAssets {
    /** CENT/CMAP.BIN, 750 bytes. */
    val cmap: ByteArray
    /** CENT/PLACES.LZW decoded: 66 records of 20 bytes. */
    val places: ByteArray
    val romulus: Picture
    val title: Picture
    /** MINIT/WORLD.LZW, raw 320x200. */
    val world: Picture
    val mmenu: List<Picture>
    val init: List<Picture>
    val init2: List<Picture>
}

object GameAssets {
    fun boot(ready: LoadResult.Ready): BootAssets {
        fun archive(name: String) = Archive.parse(ready.files.getValue("$name.DIR"), ready.files.getValue("$name.DAT"))
        val cent = archive("CENT")
        val minit = archive("MINIT")
        val tables = PaletteTables.fromDs(OvlDgroup.load(ready.files.getValue("OVL0.OVL")))
        fun packed(a: Archive, name: String) = BlockCodec.decodePacked(a.stored(name))
        fun sheet(a: Archive, prefix: String) = SpriteSheetDecoder.decode(packed(a, "${prefix}HDR.LZW"), packed(a, "${prefix}DAT.LZW"))
        return Loaded(
            cmap = cent.stored("CMAP.BIN"),
            places = packed(cent, "PLACES.LZW"),
            romulus = CbmDecoder.decode(minit.stored("ROMULUS.CBM"), tables),
            title = CbmDecoder.decode(minit.stored("TITLE.CBM"), tables),
            world = RawPictureDecoder.decode(packed(minit, "WORLD.LZW")),
            mmenu = sheet(cent, "MMENU"),
            init = sheet(minit, "INIT"),
            init2 = sheet(minit, "INIT2"),
        )
    }

    private class Loaded(
        override val cmap: ByteArray,
        override val places: ByteArray,
        override val romulus: Picture,
        override val title: Picture,
        override val world: Picture,
        override val mmenu: List<Picture>,
        override val init: List<Picture>,
        override val init2: List<Picture>,
    ) : BootAssets
}
