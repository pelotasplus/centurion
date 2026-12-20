package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import kotlin.test.Test
import kotlin.test.assertEquals

/** `6DE5..6E8A`, the plunder after "yes", and `33F2..3421`, the spectacle after the Games box, on a synthetic DS. */
class MoneyTest {
    private val p = 4

    /** Province [p] with the shipped strings `DS:57F4`, `5812`, `5834` (listing ovl0_data:57F4..584E). */
    private fun state(
        status: Int, popularity: Int, unrest: Int, plunder: Int = 0, wealth: Int = 0, treasury: Int = 0,
    ): GameState {
        val s = GameState(DsImage(ByteArray(0x10000)))
        s.ds.strcpy(0x57F4, "You plunder the province for ")
        s.ds.strcpy(0x5812, "\ntalents.  The natives are upset.")
        s.ds.strcpy(0x5834, "There's nothing\nto plunder")
        s.ds.w8(GameState.PROVINCES + 32 * p + 0x19, status)
        s.popularity = popularity
        s.setUnrest(p, unrest)
        s.setPlunder(p, plunder)
        s.setWealth(p, wealth)
        s.treasury = treasury
        return s
    }

    private val GameState.plunderTotal get() = ds.u16(GameState.PLUNDER_TOTAL) + (ds.u16(GameState.PLUNDER_TOTAL + 2) shl 16)

    /** Status 1: `6DF6` pop shr 1, `6DFA..6E08` min(unrest, 0x32) shl 1; `6E32..6E3C`; `6E49`, `6E4D`; `57F4` + t + `5812`. */
    @Test
    fun plunderOccupied() {
        val s = state(status = 1, popularity = 100, unrest = 40, plunder = 30, wealth = 60, treasury = 20)
        val text = s.plunderEffect(p)
        assertEquals("You plunder the province for 30\ntalents.  The natives are upset.", text)
        assertEquals(listOf(50, 80, 50, 30, 30, 0), listOf(s.popularity, s.unrest(p), s.treasury, s.plunderTotal, s.wealth(p), s.plunder(p)))
    }

    /** Any other status: `6E10` pop shr 2, `6E14..6E22` min(unrest, 0x19) shl 2. */
    @Test
    fun plunderOtherStatus() {
        val s = state(status = 4, popularity = 100, unrest = 40, plunder = 30)
        s.plunderEffect(p)
        assertEquals(25 to 100, s.popularity to s.unrest(p))
    }

    /** `6DFE` `jle` is signed: -10 stays, shl 1 -> 0xEC. */
    @Test
    fun negativeUnrest() {
        val s = state(status = 1, popularity = 100, unrest = -10)
        s.plunderEffect(p)
        assertEquals(0xEC, s.ds.u8(GameState.PROVINCES + 32 * p + 0x12))
    }

    /** `6E38..6E3C`: `add C09A, ax` / `adc C09C, dx`. */
    @Test
    fun plunderTotalCarries() {
        val s = state(status = 1, popularity = 100, unrest = 40, plunder = 0x20)
        s.ds.w16(GameState.PLUNDER_TOTAL, 0xFFF0)
        s.plunderEffect(p)
        assertEquals(0x0010 to 1, s.ds.u16(GameState.PLUNDER_TOTAL) to s.ds.u16(GameState.PLUNDER_TOTAL + 2))
    }

    /** Q-PANEL-04: popularity and unrest go before `6E40` tests t; t = 0 -> `5834`, wealth and treasury kept. */
    @Test
    fun Q_PANEL_04_plunderNothing() {
        val s = state(status = 1, popularity = 100, unrest = 40, plunder = 0, wealth = 60, treasury = 20)
        assertEquals("There's nothing\nto plunder", s.plunderEffect(p))
        assertEquals(listOf(50, 80, 20, 60, 0), listOf(s.popularity, s.unrest(p), s.treasury, s.wealth(p), s.plunderTotal))
    }

    /** Province [p] with unrest [u]; `0ED5`, `0ED6`, `0EDA`, `C100` as given. */
    private fun games(u: Int, ed5: Int = 0, ed6: Int = 0, eda: Int = 0x1234, c100: Int = 0, treasury: Int = 99): GameState {
        val s = GameState(DsImage(ByteArray(0x10000)))
        s.setUnrest(p, u)
        s.ds.w8(0x0ED5, ed5)
        s.ds.w8(0x0ED6, ed6)
        s.ds.w16(0x0EDA, eda)
        s.ds.w16(0xC100, c100)
        s.treasury = treasury
        return s
    }

    /** `33D4` u - 10; `3430` 3u then `343D` idiv 4; `3443` idiv 2; `3437` idiv 4. */
    @Test
    fun spectacleKinds() {
        assertEquals(listOf(30, 30, 20, 10), (0..3).map { k -> games(40).also { it.spectacle(p, k) }.unrest(p) })
    }

    /** `33F2..33FF`: signed `jge 1`, else 1, then the byte. -8 idiv 2 = -4 -> 1. */
    @Test
    fun spectacleFloor() {
        assertEquals(1, games(5).also { it.spectacle(p, 0) }.unrest(p))
        assertEquals(1, games(-8).also { it.spectacle(p, 2) }.unrest(p))
    }

    /** `3401 inc word ptr [C100]` (`FF 06 00 C1`); the treasury is paid at `33E7`, not here. */
    @Test
    fun spectacleCountsAndKeepsTreasury() {
        val s = games(40, c100 = 0x00FF, treasury = 99)
        s.spectacle(p, 0)
        assertEquals(0x0100 to 99, s.ds.u16(0xC100) to s.treasury)
    }

    /** `3405 cmp byte [0ED5], 0Ah` / `jle`: signed; 20 -> 10, -20 (0xEC) stays. */
    @Test
    fun spectacleCapsED5() {
        assertEquals(10, games(40, ed5 = 20).also { it.spectacle(p, 0) }.ds.u8(0x0ED5))
        assertEquals(0xEC, games(40, ed5 = -20).also { it.spectacle(p, 0) }.ds.u8(0x0ED5))
    }

    /** `3411..341F`: `0ED6` == p -> word `0EDA` = 0, `0ED6` = 0; else both kept. */
    @Test
    fun spectacleClearsDemand() {
        val hit = games(40, ed6 = p).also { it.spectacle(p, 0) }
        assertEquals(0 to 0, hit.ds.u16(0x0EDA) to hit.ds.u8(0x0ED6))
        val miss = games(40, ed6 = p + 1).also { it.spectacle(p, 0) }
        assertEquals(0x1234 to p + 1, miss.ds.u16(0x0EDA) to miss.ds.u8(0x0ED6))
    }

    /** `34CB..34D6`: word treasury - 0x32, then `15D2` = `154A` = 0xFFFF; neighbours untouched. */
    @Test
    fun buyAmphitheatre() {
        val s = GameState(DsImage(ByteArray(0x10000)))
        s.treasury = 60
        s.ds.w16(0x154C, 0x1234)
        s.buyAmphitheatre()
        assertEquals(listOf(10, 0xFFFF, 0xFFFF, 0x1234), listOf(s.treasury, s.ds.u16(0x154A), s.ds.u16(0x15D2), s.ds.u16(0x154C)))
    }
}
