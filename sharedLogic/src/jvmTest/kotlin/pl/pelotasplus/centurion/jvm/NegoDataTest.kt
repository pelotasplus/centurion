package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.LOW
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.NEGO_ACCEPT
import pl.pelotasplus.centurion.strategic.NEGO_MATRIX
import pl.pelotasplus.centurion.strategic.NEGO_OPTIONS
import pl.pelotasplus.centurion.strategic.NEGO_POPULARITY
import pl.pelotasplus.centurion.strategic.NEGO_RANK
import pl.pelotasplus.centurion.strategic.NEGO_ROW
import pl.pelotasplus.centurion.strategic.NEGO_MENU
import pl.pelotasplus.centurion.strategic.NegoText
import pl.pelotasplus.centurion.strategic.negoAction
import pl.pelotasplus.centurion.strategic.negoMenu
import pl.pelotasplus.centurion.strategic.nextState
import pl.pelotasplus.centurion.strategic.writeNegoMenu
import pl.pelotasplus.centurion.strategic.StrategicAssets
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * MNEGO TEXT?/SCOUT blocks (chani L2183–2193, `tools/nego.py`), sprite sets (`tools/cndat.py`) and the talk tables in
 * the handoff DS (`tools/nego.py tables` / `play`).
 */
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

    private fun state(): GameState? = mapHandoff()?.m?.ds?.let { GameState(it) }

    /** States after picking menu [items] (1-based) from [start]. */
    private fun GameState.walk(p: Int, band: Int, weaker: Boolean, start: Int, vararg items: Int): List<Int> {
        var st = start
        return items.map { st = nextState(p, negoMenu(p, st).codes[it - 1], band, weaker); st }
    }

    /** Item [item] of [st] is Low; the state it leads to. */
    private fun GameState.low(p: Int, st: Int, item: Int = 1): Int {
        val code = negoMenu(p, st).codes[item - 1]
        assertEquals(LOW, ds.negoAction(code))
        return nextState(p, code, 2, false)
    }

    @Test
    fun armeniaGates() {
        val ds = state()?.ds ?: return
        assertEquals(1, ds.u8(NEGO_RANK + 20))
        assertEquals(20, ds.u8(NEGO_POPULARITY + 20))
        assertEquals(1, ds.u8(NEGO_ACCEPT + 20))
        assertEquals(0x42A0, ds.u16(NEGO_OPTIONS + 40))
        assertEquals(0x44E2, ds.u16(NEGO_MATRIX + 40))
        assertEquals(11, ds.u8(NEGO_ROW + 20))
    }

    @Test
    fun armeniaPaths() {
        val s = state() ?: return
        assertEquals(48, s.negoMenu(20, 1).codes[1])
        assertEquals(22, s.negoMenu(20, 5).codes[2])
        assertEquals(listOf(4, 5, 9), s.walk(20, 2, true, 1, 2, 1, 3))
        assertEquals(listOf(4, 5, 8), s.walk(20, 2, false, 1, 2, 1, 3))
        assertEquals(2, s.low(20, 8))
        assertEquals(listOf(12), s.walk(20, 1, false, 1, 2))
        assertEquals(2, s.negoMenu(20, 12).count)
    }

    @Test
    fun labels() {
        val s = state() ?: return
        val menu = MenuDesc(s.ds, NEGO_MENU)
        s.writeNegoMenu(s.negoMenu(20, 1))
        assertEquals(3, menu.count)
        assertEquals(listOf("Friendly", "Diplomatic", "Aggressive"), (0..2).map { menu.label(it) })
        assertEquals("FDA".map { it.code }, (0..2).map { menu.hotkey(it) })
        s.writeNegoMenu(s.negoMenu(20, 8))
        assertEquals(listOf("Low", "Medium", "High"), (0..2).map { menu.label(it) })
    }

    @Test
    fun Q_NEGO_02_band3Data() {
        val s = state() ?: return
        assertEquals(listOf(10), s.walk(20, 3, false, 1, 2))
        assertEquals(listOf(4), s.walk(20, 2, false, 1, 2))
        assertEquals(2, s.negoMenu(15, 1).codes[0])
        assertEquals(listOf(46), s.walk(15, 3, true, 1, 1))
    }

    @Test
    fun scythiaRefuses() {
        val s = state() ?: return
        assertEquals(0, s.ds.u8(NEGO_ACCEPT + 25))
        assertEquals(listOf(9, 12), s.walk(25, 2, false, 1, 3, 3))
        assertEquals(3, s.low(25, 12))
    }

    /** Aegyptus, band 2, not weaker: the captures' choices. */
    @Test
    fun queenPaths() {
        val s = state() ?: return
        assertEquals(listOf(4, 8, 13), s.walk(2, 2, false, 1, 1, 1, 3))
        assertEquals(2, s.low(2, 13))
        assertEquals(listOf(16, 20), s.walk(2, 2, false, 15, 1, 1))
        assertEquals(listOf(22), s.walk(2, 2, false, 20, 2))
        assertEquals(listOf(17), s.walk(2, 2, false, 15, 2))
        assertEquals(listOf(18), s.walk(2, 2, false, 15, 3))
        assertEquals(listOf(19), s.walk(2, 2, false, 16, 2))
        s.negoMenu(2, 20).let {
            assertContentEquals(intArrayOf(59, 60, 61), it.codes)
            assertEquals(2, it.count)
        }
    }
}
