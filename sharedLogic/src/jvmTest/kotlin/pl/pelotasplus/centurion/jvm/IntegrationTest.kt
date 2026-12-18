package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.archive.BlockCodec
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.RawPictureDecoder
import pl.pelotasplus.centurion.picture.SpriteSheetDecoder
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.text.FontLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** End-to-end over the validated manifest bytes, the same path the app takes. */
class IntegrationTest {
    private val names = listOf("CENT", "MINIT", "MMAP", "BATL", "MGLAD", "MNAVAL", "MNEGO", "MRACE", "NAVL")

    @Test
    fun validatedGameDataDecodesEverything() {
        val dir = TestData.dataDirOrSkip() ?: return
        val result = GameDataLoader.validate(TestData.source(dir))
        val files = assertIs<LoadResult.Ready>(result, (result as? LoadResult.Invalid)?.message).files
        val archives = names.associateWith { Archive.parse(files.getValue("$it.DIR"), files.getValue("$it.DAT")) }
        val ds = OvlDgroup.load(files.getValue("OVL0.OVL"))
        val tables = PaletteTables.fromDs(ds)
        val records = archives.values.flatMap { a -> a.records.map { a to it } }

        val packed = records.filter { (_, r) -> r.flags != 0 && !r.name.endsWith(".CBM", ignoreCase = true) }
        packed.forEach { (a, r) -> BlockCodec.decodePacked(a.stored(r.name)) }
        val cbm = records.filter { (_, r) -> r.name.endsWith(".CBM", ignoreCase = true) }
        cbm.forEach { (a, r) -> CbmDecoder.decode(a.stored(r.name), tables) }
        var sprites = 0
        val pairs = records.filter { (_, r) -> r.name.endsWith("HDR.LZW", ignoreCase = true) }
        for ((a, r) in pairs) {
            val dat = a.stored(r.name.dropLast(7) + "DAT.LZW")
            sprites += SpriteSheetDecoder.decode(BlockCodec.decodePacked(a.stored(r.name)), BlockCodec.decodePacked(dat)).size
        }
        val palette = Palette.parseCmap(archives.getValue("CENT").stored("CMAP.BIN"))
        val raw = listOf("MINIT" to "WORLD.LZW", "NAVL" to "GALLEYS.LZW").map { (arc, block) ->
            RawPictureDecoder.decode(BlockCodec.decodePacked(archives.getValue(arc).stored(block))).pixels.size
        }
        val fonts = listOf(FontLoader.FONT0_DESCRIPTOR_DS, FontLoader.FONT1_DESCRIPTOR_DS).map { FontLoader.load(ds, it).height }

        val summary = mapOf(
            "records" to records.size, "packed" to packed.size, "cbm" to cbm.size, "tables" to tables.count,
            "colors" to (0 until Palette.SIZE).map(palette::rgb).size, "spritePairs" to pairs.size, "sprites" to sprites,
        )
        println("IntegrationTest: $summary raw=$raw fontHeights=$fonts")
        assertEquals(
            mapOf("records" to 213, "packed" to 130, "cbm" to 82, "tables" to 33, "colors" to 250, "spritePairs" to 38, "sprites" to 979),
            summary,
        )
        assertEquals(listOf(64_000, 64_000), raw)
        assertEquals(listOf(8, 6), fonts)
    }
}
