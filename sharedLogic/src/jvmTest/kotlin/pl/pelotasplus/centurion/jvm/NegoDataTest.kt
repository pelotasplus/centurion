package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.strategic.NegoText
import pl.pelotasplus.centurion.strategic.StrategicAssets
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** MNEGO TEXT?/SCOUT blocks (chani L2183–2193, `tools/nego.py`) and sprite sets (`tools/cndat.py`). */
class NegoDataTest {
    private fun assets(): StrategicAssets? = TestData.dataDirOrSkip()?.let {
        GameAssets.strategic(assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(it))))
    }

    private fun StrategicAssets.text(name: String) = NegoText(mnegoBlock(name))

    @Test
    fun textAMatchesSlice0() {
        val a = assets() ?: return
        val block = a.mnegoBlock("TEXTA.LZW")
        TestData.reDirOrSkip()?.let { assertContentEquals(File(it, "captures/slice0/TEXTA.txt").readBytes(), block) }
        assertEquals(819, block.size)
        val t = NegoText(block)
        assertEquals(13, t.count)
        assertEquals("Hail, General! Do you seek a parley before the battle?", t.raw(1))
        val door = t.raw(0).split('~')
        assertEquals(3, door.size)
        assertEquals("Hannibal does not parley with junior officers.  Prepare for battle!", door[0])
        assertEquals("", t.raw(2))
    }

    @Test
    fun textTArmenia() {
        val t = assets()?.text("TEXTT.LZW") ?: return
        assertEquals(13, t.count)
        assertEquals(
            listOf(
                "Leave Armenia while you may!",
                "Be gone or feel the sting of our blades!",
                "Retreat or face certain defeat and death!",
            ),
            t.raw(0).split('~'),
        )
        assertEquals("Hail, commander.  You wish to have council?", t.raw(1))
        assertEquals("We are happy to be your allies.  Might Romans be part Armenian?", t.raw(2).split('~')[2])
    }

    @Test
    fun scout() {
        val t = assets()?.text("SCOUT.LZW") ?: return
        assertEquals(27, t.count)
        assertEquals("", t.raw(0))
        assertEquals(
            "Your scouts return from the rugged mountains of Armenia to report that the region is largely unpopulated.  " +
                "But Armenian forces meet your troops soon after penetrating the border.",
            t.raw(20),
        )
        assertEquals(
            "You arrive in Alexandria, the fabulous capital city of the Aegyptian Empire and home to the beautiful and " +
                "legendary Queen Cleopatra.",
            t.raw(2),
        )
        repeat(27) { assertTrue('~' !in t.raw(it), "SCOUT $it") }
    }

    @Test
    fun textCounts() {
        val a = assets() ?: return
        val counts = listOf(13, 21, 13, 15, 13, 14, 13, 14, 14, 13, 15, 15, 13, 13, 12, 12, 13, 12, 13, 13, 12, 14, 13, 13, 13, 13)
        assertEquals(counts, ('A'..'Z').map { a.text("TEXT$it.LZW").count })
    }

    @Test
    fun spriteSets() {
        val a = assets() ?: return
        // DS's own lower-case names (Archive is case-insensitive).
        val love1 = a.mnegoSprites("love1")
        assertEquals(16, love1.size)
        assertEquals(listOf(224, 96, 44, 6), love1.take(4).map { it.width })
        assertEquals(listOf(96, 319, 320, 238), a.mnegoSprites("LOVE2").map { it.width })
        assertEquals(listOf(200, 5, 6, 200, 98, 5, 8, 98), a.mnegoSprites("TAB").map { it.width })
    }
}
