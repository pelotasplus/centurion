package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Negotiation rules `6058..627B`, `600F`, `64C5` on a synthetic DS. */
class NegoRulesTest {
    private val s = GameState(DsImage(ByteArray(0x10000)))
    private val ds = s.ds

    private fun prov(p: Int, off: Int) = GameState.PROVINCES + 32 * p + off

    /** `6085` `cmp byte, 4Bh; jle`: signed; `6058` 8-bit `div`. */
    @Test
    fun bandSigned() {
        assertEquals(2, negoBand(100, 10))
        assertEquals(1, negoBand(100, 76))
        assertEquals(2, negoBand(100, 75))
        assertEquals(2, negoBand(100, 0x80))
        assertEquals(0, negoBand(33, 90))
        assertEquals(0, negoBand(34, 90))
    }

    @Test
    fun Q_NEGO_02_band3() {
        assertEquals(2, negoBand(101, 10))
        assertEquals(3, negoBand(102, 10))
        assertEquals(3, negoBand(125, 10))
        assertEquals(2, negoBand(125, 76))
        assertEquals(7, negoBand(255, 10))
    }

    /** `60BF..60C3` `cmp`/`ja`, `60C8..60CC` `cmp`/`jbe`: unsigned. */
    @Test
    fun opening() {
        ds.w8(NEGO_RANK + 20, 1)
        ds.w8(NEGO_POPULARITY + 20, 20)
        fun at(rank: Int, pop: Int): Int {
            s.rank = rank
            s.popularity = pop
            return s.opening(20)
        }
        assertEquals(0, at(0, 100))
        assertEquals(0, at(1, 19))
        assertEquals(1, at(1, 20))
        assertEquals(1, at(0xFF, 0xFF))
    }

    @Test
    fun menuCount() {
        ds.w16(NEGO_OPTIONS + 40, 0x42A0)
        listOf(4, 5, 0x3D, 8, 48, 19, 0x3D, 4, 5).forEachIndexed { i, b -> ds.w8(0x42A0 + i, b) }
        s.negoMenu(20, 0).let { assertContentEquals(intArrayOf(4, 5, 0x3D), it.codes); assertEquals(2, it.count) }
        s.negoMenu(20, 1).let { assertContentEquals(intArrayOf(8, 48, 19), it.codes); assertEquals(3, it.count) }
        s.negoMenu(20, 2).let { assertContentEquals(intArrayOf(0x3D, 4, 5), it.codes); assertEquals(2, it.count) }

        ds.w8(NEGO_ACTIONS + 8, 5)
        ds.w8(NEGO_ACTIONS + 48, 6)
        ds.w8(NEGO_ACTIONS + 19, 7)
        listOf(0x4028 + 10 to 0x1234, 0x4028 + 12 to 0x2345, 0x4028 + 14 to 0x3456, 0x4226 to 0x4567).forEach { (a, v) ->
            ds.w16(a, v)
        }
        listOf(0x404A + 5 to 'F'.code, 0x404A + 6 to 'D'.code, 0x404A + 7 to 'A'.code, 0x4149 to 'Z'.code).forEach { (a, v) ->
            ds.w8(a, v)
        }
        s.writeNegoMenu(s.negoMenu(20, 1))
        assertEquals(listOf(0x1234, 0x2345, 0x3456), (0..2).map { ds.u16(0x405C + 12 * it) })
        assertEquals(listOf('F'.code, 'D'.code, 'A'.code), (0..2).map { ds.u8(0x405E + 12 * it) })
        assertEquals(3, ds.u8(0x408E))

        ds.w8(NEGO_ACTIONS, 0xFF)
        s.writeNegoMenu(NegoMenu(intArrayOf(0, 48, 19), 2))
        assertEquals(0x4567, ds.u16(0x405C))
        assertEquals('Z'.code, ds.u8(0x405E))
        assertEquals(2, ds.u8(0x408E))
    }

    /** `6209..620D` `cmp`/`ja`: unsigned. */
    @Test
    fun nextStateOffer() {
        ds.w8(NEGO_ACTIONS + 30, 14)
        ds.w8(NEGO_ACTIONS + 31, 15)
        ds.w8(NEGO_ACTIONS + 32, 16)
        fun at(accept: Int, code: Int): Int {
            ds.w8(NEGO_ACCEPT + 20, accept)
            return s.nextState(20, code, 2, false)
        }
        assertEquals(2, at(1, 30))
        assertEquals(3, at(1, 31))
        assertEquals(3, at(0, 30))
        assertEquals(2, at(3, 32))
        assertEquals(2, at(0x80, 32))
    }

    /** `6217..6230`: 16-bit `2·row·band`, 8-bit `add bl` of column and row. */
    @Test
    fun nextStateMatrix() {
        ds.w16(NEGO_MATRIX + 40, 0x5000)
        ds.w8(NEGO_ROW + 20, 11)
        ds.w8(NEGO_ACTIONS + 9, 5)
        ds.w8(NEGO_COLUMNS + 9, 2)
        ds.w8(NEGO_ACTIONS + 10, 5)
        ds.w8(NEGO_COLUMNS + 10, 250)
        listOf(0x5039 to 21, 0x502E to 22, 0x5044 to 23, 0x5005 to 24, 0x5105 to 25).forEach { (a, v) -> ds.w8(a, v) }
        assertEquals(21, s.nextState(20, 9, 2, true))
        assertEquals(22, s.nextState(20, 9, 2, false))
        assertEquals(23, s.nextState(20, 9, 3, false))
        assertEquals(24, s.nextState(20, 10, 0, true))
    }

    /** `609C..60B1`: 16-bit sums, `jnb` unsigned. */
    @Test
    fun Q_NEGO_04_weakerWraps() {
        fun weaker(inf: Int, cav: Int, nInf: Int, nCav: Int): Boolean {
            s.setInfantry(0, inf)
            s.setCavalry(0, cav)
            s.setNativeInfantry(20, nInf)
            s.setNativeCavalry(20, nCav)
            return s.weaker(0, 20)
        }
        assertTrue(weaker(65000, 1000, 5000, 0))
        assertFalse(weaker(1000, 0, 65000, 1000))
        assertFalse(weaker(5000, 0, 5000, 0))
        assertFalse(weaker(40000, 0, 1000, 0))
    }

    /** `625A..627B`: 16-bit adds, `626E..6272` `cmp`/`jnb` unsigned; `6251` 16-bit `inc`. */
    @Test
    fun Q_NEGO_04_allyManpowerWraps() {
        fun mp(mp: Int, inf: Int, cav: Int, cap: Int): Int {
            s.setManpower(20, mp)
            s.setNativeInfantry(20, inf)
            s.setNativeCavalry(20, cav)
            ds.w16(prov(20, 0x0A), cap)
            s.ally(20, 0)
            return s.manpower(20)
        }
        assertEquals(464, mp(0, 65000, 1000, 4500))
        assertEquals(2500, mp(100, 2000, 1000, 2500))
        assertEquals(3100, mp(100, 1000, 2000, 40000))
        ds.w16(ALLIANCES, 0xFFFF)
        s.ally(20, 0)
        assertEquals(0, ds.u16(ALLIANCES))
    }

    @Test
    fun ally() {
        s.setTurnsInStatus(20, 37)
        ds.w16(ALLIANCES, 4)
        s.ally(20, 0)
        assertEquals(1, s.tributeRate(20))
        assertEquals(1, s.tolerated(20))
        assertEquals(2, s.provinceStatus(20))
        assertEquals(0, s.turnsInStatus(20))
        assertEquals(5, ds.u16(ALLIANCES))
        s.ally(20, 2)
        assertEquals(3, s.tributeRate(20))
        assertEquals(3, s.tolerated(20))
    }

    @Test
    fun occupy() {
        ds.w8(GameState.TRIBUTE_POLICY, 1)
        s.setTurnsInStatus(20, 9)
        s.occupy(20)
        assertEquals(1, s.provinceStatus(20))
        assertEquals(0, s.turnsInStatus(20))
        assertEquals(1, s.tributeRate(20))
    }
}
