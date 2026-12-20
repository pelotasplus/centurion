package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.Rng
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** `708A`/`70BA` banner and `71BB` edge on [SyntheticMap] with the shipped names and tables (map-new.bin). */
class BannerTest {
    private class Recording : StrategicAssets {
        val names = mutableListOf<String>()
        override val mapCbm = PictureCacheTest.CBM_2X1
        override val newGame: ByteArray get() = error("unused")
        override fun mnego(name: String) = PictureCacheTest.CBM_2X1.also { names += name }
    }

    private val src = Recording()

    private fun machine(): GameMachine {
        val ds = SyntheticMap.ds()
        ds.strcpy(0x5881, "rome.cbm")
        ds.strcpy(0x58DA, "sky0.cbm")
        ds.strcpy(0x58CE, "negbgA.cbm")
        ds.strcpy(0x58C2, "negfgA.cbm")
        ds.w8(0x58A6 + 4, 40)
        ds.w8(0x588A + 4, 1)
        ds.w16(0x9B26, 2)
        ds.w16(0x6344, 116)
        return GameMachine(ds, SyntheticBoot.assets(), MusicSink.None, src)
    }

    /** First seed (a, 0) whose `next(100)` satisfies [ok]. */
    private fun seedWhere(ok: (Int) -> Boolean): Pair<Int, Int> {
        val rng = Rng(DsImage())
        for (a in 0..0xFFFF) {
            rng.seed(a, 0)
            if (ok(rng.next(100))) return a to 0
        }
        error("no seed")
    }

    private fun after(seed: Pair<Int, Int>, draws: Int): Pair<Int, Int> =
        Rng(DsImage()).apply { seed(seed.first, seed.second); repeat(draws) { next(1) } }.state()

    private fun GameMachine.seed(s: Pair<Int, Int>) = rng.seed(s.first, s.second)

    @Test
    fun italiaDrawsRomeWithoutRng() {
        val m = machine()
        m.rng.seed(0x1B0F, 0xE6F9)
        banner(m, 0)
        assertEquals(listOf("rome.cbm"), src.names)
        assertEquals(0x1B0F to 0xE6F9, m.rng.state())
        assertSame(m.display.back, m.display.target)
    }

    @Test
    fun skyWhenRollReachesThreshold() {
        val m = machine()
        val s = seedWhere { it >= 40 }
        m.seed(s)
        banner(m, 4)
        assertEquals(3, src.names.size)
        assertTrue(Regex("sky[0-3]\\.cbm").matches(src.names[0]), src.names[0])
        assertEquals(listOf("negbgB.cbm", "negfgD.cbm"), src.names.drop(1))
        assertEquals(after(s, 2), m.rng.state())
        assertEquals(0x17, m.display.back.get(5, 5))
        assertSame(m.display.back, m.display.target)
    }

    @Test
    fun noSkyBelowThreshold() {
        val m = machine()
        val s = seedWhere { it < 40 }
        m.seed(s)
        banner(m, 4)
        assertEquals(listOf("negbgB.cbm", "negfgD.cbm"), src.names)
        assertEquals(after(s, 1), m.rng.state())
    }

    /** `70F5`: colour 0x0B when `9B26` is not 2. */
    @Test
    fun skyColourWithoutVga() {
        val m = machine()
        m.ds.w16(0x9B26, 1)
        banner(m, 4)
        assertEquals(0x0B, m.display.back.get(5, 5))
    }

    @Test
    fun edgeUnderBanner() {
        for (p in listOf(0, 4)) {
            val m = machine()
            banner(m, p)
            val back = m.display.back
            assertEquals(8, back.get(2, 0x40), "p $p")
            assertEquals(0, back.get(1, 0x3F), "p $p")
            assertEquals(listOf(116, 116, 116), listOf(back.get(0, 0x3F), back.get(0, 0x40), back.get(1, 0x40)), "p $p")
        }
    }
}
