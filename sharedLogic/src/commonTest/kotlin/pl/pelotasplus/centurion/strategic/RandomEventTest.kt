package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Games demands `21A4`, the event effects `1FB0..2195` and the disease `1F88..205B` on a zeroed DS with the `0F02`
 * table (THE RANDOM EVENT) and the original box strings poked. RNG (`076B`): 1B0F/E6F9 → rand(100) 49, 50.
 */
class RandomEventTest {
    private val ds = DsImage(ByteArray(0x10000))
    private val s = GameState(ds)
    private val rng = Rng(ds)

    init {
        listOf(
            1 to 0, 1 to 0, 0 to 5, 1 to 0, 0 to 0, 0 to 0, 0 to 0, 1 to 0,
            0 to 0xFB, 0 to 0xFB, 0 to 0xFB, 0 to 0xFB, 0 to 0, 0 to 0, 0 to 5, 1 to 5, 0 to 0, 0 to 0, 0 to 0,
        ).forEachIndexed { n, (rep, prestige) -> ds.w8(EVENT_TABLE + 3 * n, rep); ds.w8(EVENT_TABLE + 3 * n + 1, prestige) }
        mapOf(4 to 0x80, 5 to 0x7F, 6 to 0xEC, 7 to 0xF6, 12 to 0xEC, 13 to 0xEC, 16 to 0x23, 17 to 0x19, 18 to 0x0F)
            .forEach { (n, money) -> ds.w8(EVENT_TABLE + 3 * n + 2, money) }
        for (p in 0 until 37) {
            ds.w16(PLACE_NAMES + 2 * p, NAMES + 16 * p)
            ds.strcpy(NAMES + 16 * p, "Place $p")
        }
        ds.strcpy(0x0FB2, "The governor of ")
        ds.strcpy(0x0FC3, "\nrequests that games be held to\nentertain the populace.  Rome's\nhonor is at stake, and you must\ncomply.")
        ds.w16(0x0F44, DISEASE_HEAD)
        ds.strcpy(DISEASE_HEAD, "A mysterious disease decimates your legion\nin ")
        ds.w16(0x0F46, DISEASE_TAIL)
        ds.strcpy(DISEASE_TAIL, ".  You lose every tenth man.")
        repeat(LEGION_SLOTS) { s.setLegionType(it, NONE) }
        rng.seed(0x1B0F, 0xE6F9)
    }

    /** The RNG state after [n] draws from 1B0F/E6F9. */
    private fun after(n: Int): Pair<Int, Int> {
        val r = Rng(DsImage(ByteArray(0x10000)))
        r.seed(0x1B0F, 0xE6F9)
        repeat(n) { r.next(1) }
        return r.state()
    }

    private fun money(n: Int, treasury: Int, income: Int = 0): Int {
        s.treasury = treasury
        s.applyEvent(n, income)
        return s.treasury
    }

    /** `1FCB..2191`: 0x80 half the income (`shr`), 0x7F all of it, negative floored at 0 (`jnb`), positive added; u16. */
    @Test
    fun eventMoneyEdges() {
        assertEquals(65521, money(4, 10, 50))
        assertEquals(70, money(5, 100, 30))
        assertEquals(0, money(6, 20))
        assertEquals(1, money(6, 21))
        assertEquals(29, money(16, 65530))
    }

    /** `1FB9..1FC1`: `7330(s8(0F03[3n]))`, floored at 0 and capped at 0x100. */
    @Test
    fun eventPrestige() {
        s.prestige = 3
        s.applyEvent(8, 0)
        assertEquals(0, s.prestige)
        s.prestige = 254
        s.applyEvent(14, 0)
        assertEquals(256, s.prestige)
    }

    private fun legion(k: Int, loc: Int, inf: Int, alive: Boolean = true) {
        s.setLegionType(k, if (alive) 0 else NONE)
        s.setLegionLoc(k, loc)
        s.setInfantry(k, inf)
    }

    /** Q-TURN-08: `rand(0)` (one draw) picks slot 0's place; `inf − inf/10` (999 → 900, not 899). */
    @Test
    fun Q_TURN_08_diseaseSlot0() {
        legion(0, 5, 1000)
        legion(3, 5, 999)
        legion(2, 7, 500)
        val text = s.disease(rng)
        assertEquals(listOf(900, 500, 900), listOf(0, 2, 3).map { s.infantry(it) })
        assertEquals("A mysterious disease decimates your legion\nin Place 5.  You lose every tenth man.", text)
        assertEquals(text, ds.cstr(MESSAGE))
        assertEquals(after(1), rng.state())
    }

    /** Q-TURN-08: slot 0 dead (`+0C` FF) still names the place: `ptr DS:5420`; dead slots there lose men too. */
    @Test
    fun Q_TURN_08_diseaseDeadSlot0() {
        legion(0, NONE, 1000, alive = false)
        legion(1, 4, 800)
        legion(5, NONE, 300, alive = false)
        ds.w16(0x5420, ds.u16(0x5224))
        val text = s.disease(rng)
        assertEquals(listOf(900, 800, 270), listOf(0, 1, 5).map { s.infantry(it) })
        assertEquals("A mysterious disease decimates your legion\nin " + ds.cstr(ds.u16(0x5420)) + ".  You lose every tenth man.", text)
        assertEquals("A mysterious disease decimates your legion\nin Place 1.  You lose every tenth man.", text)
    }

    /** `1F88..1FA0`: no legion alive → silent, no draw. */
    @Test
    fun diseaseNoLegion() {
        legion(0, 5, 1000, alive = false)
        assertNull(s.disease(rng))
        assertEquals(1000, s.infantry(0))
        assertEquals(after(0), rng.state())
    }

    /** Q-TURN-09: `2226`/`2283` show the governor's box for ED6 without its status; only draw b; ED4/ED5 +5. */
    @Test
    fun Q_TURN_09_lostProvinceDemand() {
        ds.w16(DEMAND, 0xFFFF)
        ds.w8(DEMAND_PROVINCE, 5)
        s.setProvinceStatus(5, 0)
        val text = s.demands(rng)
        assertEquals(
            "The governor of Place 5\nrequests that games be held to\nentertain the populace.  Rome's\nhonor is at stake, and you must\ncomply.",
            text,
        )
        assertEquals(text, ds.cstr(MESSAGE))
        assertEquals(after(1), rng.state())
        assertEquals(listOf(5, 5, 5), listOf(SHOW_ODDS, DEMAND_CHANCE, DEMAND_PROVINCE).map { ds.u8(it) })
        assertEquals(0xFFFF, ds.u16(DEMAND))
        assertEquals(0, ds.u16(SHOW_DEMAND))
    }

    /** `2226..2247`, `22BF`: no province 1..26 held → EDA 0, no box (Italia's status is not counted). */
    @Test
    fun demandsNoHeld() {
        ds.w16(DEMAND, 0xFFFF)
        s.setProvinceStatus(0, 1)
        assertNull(s.demands(rng))
        assertEquals(0, ds.u16(DEMAND))
        assertEquals(0, ds.u8(DEMAND_PROVINCE))
    }

    /** `2249..227F`: rand(held) picks among held provinces in index order. */
    @Test
    fun demandsPicksHeld() {
        ds.w16(DEMAND, 0xFFFF)
        for (p in listOf(3, 9, 20)) s.setProvinceStatus(p, 1)
        val pick = Rng(DsImage(ByteArray(0x10000))).run { seed(0x1B0F, 0xE6F9); next(100); next(3) }
        assertEquals(listOf(3, 9, 20)[pick], s.demands(rng).let { ds.u8(DEMAND_PROVINCE) })
        assertEquals(after(2), rng.state())
    }

    /** `220B`: Rome's show box only when Italia's status is 4; the demand stands either way; a (`21AC`, EDA only) still draws. */
    @Test
    fun demandsShow() {
        ds.strcpy(0x0F6E, "The people of Rome are bored.\nThe citizens demand a gladiator show.")
        ds.w16(SHOW_DEMAND, 0xFFFF)
        s.setProvinceStatus(0, 3)
        assertNull(s.demands(rng))
        s.setProvinceStatus(0, 4)
        assertEquals("The people of Rome are bored.\nThe citizens demand a gladiator show.", s.demands(rng))
        assertEquals(0xFFFF, ds.u16(SHOW_DEMAND))
        assertEquals(after(2), rng.state())
    }

    /** `21BA`/`21D4` byte `jge` against s8 ED4/ED5; `21E0..2201` min(s8 + 5, 100). */
    @Test
    fun demandsSigned() {
        ds.w8(DEMAND_CHANCE, 0xEC)
        assertNull(s.demands(rng))
        assertEquals(0, ds.u16(SHOW_DEMAND))
        assertEquals(0, ds.u16(DEMAND))
        assertEquals(5, ds.u8(SHOW_ODDS))
        assertEquals(0xF1, ds.u8(DEMAND_CHANCE))
        assertEquals(after(2), rng.state())
    }

    /** `21E7`: s8 + 5 capped at 100 (98 → 100). */
    @Test
    fun demandsOddsCap() {
        ds.w8(SHOW_ODDS, 98)
        ds.w8(DEMAND_CHANCE, 96)
        ds.w16(SHOW_DEMAND, 0xFFFF)
        s.demands(rng)
        assertEquals(listOf(100, 100), listOf(SHOW_ODDS, DEMAND_CHANCE).map { ds.u8(it) })
    }

    private companion object {
        const val NAMES = 0x7000
        const val DISEASE_HEAD = 0x7400
        const val DISEASE_TAIL = 0x7440
    }
}
