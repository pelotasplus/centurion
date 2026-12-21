package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** End Turn steps 1–5, 8, 10, 11 (`09BA..0D0F`, `0D13`, `0D41`, `72DE`) on a synthetic DS; values from listing THE TURN / `tools/turn.py`. */
class TurnRulesTest {
    private val p = 7

    private fun state(): GameState {
        val s = GameState(DsImage(ByteArray(0x10000)))
        s.ds.w16(INFANTRY_CAP + 2, 4200)
        s.ds.w16(CAVALRY_CAP + 2, 300)
        listOf(10, 30, 60, 90, 120, 150, 190, 255).forEachIndexed { i, v -> s.ds.w16(RANK_THRESHOLDS + 2 * i, v) }
        for (k in 0 until LEGION_SLOTS) s.setLegionType(k, NONE)
        for (f in 0 until ROME_FLEETS) s.setFleetStatus(f, NONE)
        return s
    }

    private fun GameState.tolerate(p: Int, v: Int) = ds.w8(GameState.PROVINCES + 32 * p + 0x17, v)
    private fun GameState.setMaxManpower(p: Int, v: Int) = ds.w16(GameState.PROVINCES + 32 * p + 0x0A, v)
    private fun GameState.setAwe(p: Int, v: Int) = ds.w8(GameState.PROVINCES + 32 * p + 0x11, v)
    private val GameState.tributeTotal get() = ds.u16(TRIBUTE_TOTAL).toLong() + (ds.u16(TRIBUTE_TOTAL + 2).toLong() shl 16)

    /** Step 3 (`09F7..0A6C`): courage add(…, 2, 99); off a fleet, infantry +100 to `1AAC[t]`, cavalry +10 to `1AB2[t]`. */
    @Test
    fun turnStartLegions() {
        for (fleet in listOf(NONE, 0)) {
            val s = state()
            s.setLegionType(0, 1)
            s.setInfantry(0, 4150)
            s.setCavalry(0, 295)
            s.setLegionCourage(0, 98)
            s.setLegionStatus(0, 3)
            s.setLegionFleet(0, fleet)
            s.turnStart()
            val men = if (fleet == NONE) 4200 to 300 else 4150 to 295
            assertEquals(men, s.infantry(0) to s.cavalry(0), "fleet $fleet")
            assertEquals(99 to 0, s.legionCourage(0) to s.legionStatus(0))
            assertEquals(5, s.popularity)
        }
    }

    /** Type 0 gets no cavalry; empty slots are skipped. */
    @Test
    fun turnStartType0AndEmpty() {
        val s = state()
        s.setLegionType(0, 0)
        s.setLegionFleet(0, NONE)
        s.ds.w16(INFANTRY_CAP, 3000)
        s.ds.w16(CAVALRY_CAP, 500)
        s.setInfantry(0, 100)
        s.setCavalry(0, 7)
        s.setLegionCourage(1, 50)
        s.turnStart()
        assertEquals(200 to 7, s.infantry(0) to s.cavalry(0))
        assertEquals(50, s.legionCourage(1))
    }

    /** Step 4 (`0A7A`): Rome's fleets 0..2, +08 = 0 unless 0xFF. */
    @Test
    fun turnStartFleets() {
        val s = state()
        s.setFleetStatus(0, 2)
        s.setFleetStatus(3, 2)
        s.turnStart()
        assertEquals(listOf(0, NONE, NONE, 2), (0..3).map { s.fleetStatus(it) })
    }

    /** Step 2 (`09DA..09F4`): `0ED8` → Italia, else `0EDA` → `s8(0ED6)`; unrest sign-extended into 04FA. */
    @Test
    fun turnStartDemand() {
        val s = state()
        s.ds.w16(DEMAND, 0xFFFF)
        s.ds.w8(DEMAND_PROVINCE, 3)
        s.setUnrest(3, -5)
        s.setUnrest(0, 10)
        s.turnStart()
        assertEquals(10 to 10, s.unrest(3) to s.unrest(0))
        s.ds.w16(SHOW_DEMAND, 0xFFFF)
        s.turnStart()
        assertEquals(10 to 25, s.unrest(3) to s.unrest(0))
    }

    /** Step 1: popularity add(…, 5, 100). */
    @Test
    fun turnStartPopularityCap() {
        val s = state()
        s.popularity = 98
        s.turnStart()
        assertEquals(100, s.popularity)
    }

    /**
     * Slice 4 Italia at 5d..5j with prestige 255: s = 62142/7000 + (−400/33) + 50 = 8 − 12 + 50 = 46; v = 100·46·255/25500 = 46.
     * A 32-bit `50·mp` gives 74, floor division 45, a 16-bit Italia product 2.
     */
    @Test
    fun economyItaliaSlice4() {
        val s = state()
        s.setProvinceStatus(0, 4)
        s.setWealth(0, 32)
        s.setTributeRate(0, 1)
        s.tolerate(0, 4)
        s.setManpower(0, 5000)
        s.setMaxManpower(0, 7000)
        s.setUnrest(0, 10)
        s.popularity = 100
        s.prestige = 255
        s.provinceEconomy(0)
        assertEquals(5175, s.manpower(0))
        assertEquals(32, s.fullTax(0))
        assertEquals(8, s.lastTax(0))
        assertEquals(5, s.unrest(0))
        assertEquals(46, s.loyalty(0))
        assertEquals(1, s.turnsInStatus(0))
        assertEquals(100, s.popularity)
    }

    /** 5b: natives regrow for Italia and for status 0 (which then stops); not for a held non-Italia province. */
    @Test
    fun economyNativesRegrow() {
        val s = state()
        for (q in listOf(0, 1, 2)) {
            s.ds.w16(GameState.PROVINCES + 32 * q, 1000)
            s.ds.w16(GameState.PROVINCES + 32 * q + 2, 100)
            s.setNativeInfantry(q, 950)
            s.setNativeCavalry(q, 10)
            s.setMaxManpower(q, 1000)
        }
        s.setProvinceStatus(0, 4)
        s.setProvinceStatus(2, 1)
        s.setManpower(1, 3)
        for (q in 0..2) s.provinceEconomy(q)
        assertEquals(listOf(1000 to 35, 1000 to 35, 950 to 10), (0..2).map { s.nativeInfantry(it) to s.nativeCavalry(it) })
        assertEquals(3, s.manpower(1))
        assertEquals(1, s.turnsInStatus(1))
    }

    /** 5e/5f: full = 20·3/4 = 15, rate 3 → 45/4 = 11, unrest +10. */
    @Test
    fun economyRate3() {
        val s = state()
        s.setProvinceStatus(p, 3)
        s.setWealth(p, 20)
        s.setTributeRate(p, 3)
        s.tolerate(p, 3)
        s.setMaxManpower(p, 1000)
        s.provinceEconomy(p)
        assertEquals(listOf(15, 11, 10), listOf(s.fullTax(p), s.lastTax(p), s.unrest(p)))
    }

    /** Rate ≥ 5 writes neither tribute nor unrest. */
    @Test
    fun economyRateAbove4() {
        val s = state()
        s.setProvinceStatus(p, 3)
        s.setWealth(p, 20)
        s.setTributeRate(p, 5)
        s.tolerate(p, 9)
        s.setLastTax(p, 77)
        s.setUnrest(p, 40)
        s.setMaxManpower(p, 1000)
        s.provinceEconomy(p)
        assertEquals(77 to 40, s.lastTax(p) to s.unrest(p))
    }

    /** `0BE5` writes add(unrest, 30, 100), `0BF1` overwrites it with the rate's value: pop −15, unrest 50 + 20. */
    @Test
    fun Q_TURN_02_tributeOverwrite() {
        val s = state()
        s.setProvinceStatus(p, 1)
        s.setWealth(p, 20)
        s.setTributeRate(p, 4)
        s.tolerate(p, 3)
        s.setUnrest(p, 50)
        s.setMaxManpower(p, 1000)
        s.popularity = 40
        s.provinceEconomy(p)
        assertEquals(25 to 70, s.popularity to s.unrest(p))
        s.popularity = 10
        s.provinceEconomy(p)
        assertEquals(0, s.popularity)
    }

    /** 5h: sub(5, 10, 0) = 0, then max(…, 1): 1, not 0, not 251. */
    @Test
    fun unrestFloorSigned() {
        val s = state()
        s.setProvinceStatus(p, 1)
        s.setUnrest(p, 5)
        s.setMaxManpower(p, 1000)
        s.provinceEconomy(p)
        assertEquals(1, s.unrest(p))
    }

    /** 5j others: (pop·status·s and 0xFFFF)/400 clamped to 1..99. */
    @Test
    fun loyaltyClamp() {
        val s = state()
        s.setProvinceStatus(p, 4)
        s.setManpower(p, 1000)
        s.setMaxManpower(p, 1000)
        s.popularity = 100
        s.provinceEconomy(p)
        assertEquals(99, s.loyalty(p))
        s.setProvinceStatus(p, 1)
        s.popularity = 3
        s.provinceEconomy(p)
        assertEquals(1, s.loyalty(p))
    }

    /** `0D13`: s8((unrest − awe) and 0xFF) > loyalty. 60 − (−80) = 140 → −116. */
    @Test
    fun revoltWrap() {
        val s = state()
        s.setUnrest(p, 60)
        s.setAwe(p, -80)
        s.setLoyalty(p, 1)
        assertFalse(s.revoltDue(p))
        s.setAwe(p, 0)
        assertTrue(s.revoltDue(p))
        s.setLoyalty(p, 60)
        assertFalse(s.revoltDue(p))
    }

    /** `0D41`/`5183`: pop·(5 − status)·25/100, zero-extended load, byte store. */
    @Test
    fun Q_TURN_01_losePopularity() {
        val s = state()
        for ((before, after) in listOf(80 to 100, 100 to 125, 3 to 3, 255 to 62)) {
            s.popularity = before
            s.losePopularity(0)
            assertEquals(after, s.popularity, "status 0, pop $before")
        }
        s.popularity = 100
        s.losePopularity(4)
        assertEquals(25, s.popularity)
    }

    @Test
    fun provinceLossByIndex() {
        assertEquals(listOf(15, 15, 30, 15, 15, 15, 5, 5), (0..7).map { provinceLoss(it) })
    }

    /** 5l (`0C3A..0CBE`): 25·2 < 60, +1D 6 > 5, mood 2 → status 3, prestige +1, +1D 0; Citizens stay 4 without prestige. */
    @Test
    fun riseInStatus() {
        val s = state()
        s.setProvinceStatus(0, 4)
        s.setProvinceStatus(p, 2)
        s.setLastTax(p, 9)
        s.setTurnsInStatus(p, 6)
        s.setLoyalty(p, 50)
        s.popularity = 60
        s.prestige = 10
        assertEquals(9, s.provinceIncome(p))
        assertEquals(listOf(3, 11, 0), listOf(s.provinceStatus(p), s.prestige, s.turnsInStatus(p)))

        s.setProvinceStatus(p, 4)
        s.setTurnsInStatus(p, 6)
        s.popularity = 120
        s.provinceIncome(p)
        assertEquals(listOf(4, 11, 0), listOf(s.provinceStatus(p), s.prestige, s.turnsInStatus(p)))
    }

    /** No rise at +1D 5, mood 1 or 25·status ≥ pop. */
    @Test
    fun noRise() {
        for (case in 0..2) {
            val s = state()
            s.setProvinceStatus(0, 4)
            s.setProvinceStatus(p, 2)
            s.setTurnsInStatus(p, if (case == 0) 5 else 6)
            s.setLoyalty(p, if (case == 1) 49 else 50)
            s.popularity = if (case == 2) 50 else 60
            s.provinceIncome(p)
            assertEquals(2, s.provinceStatus(p), "case $case")
        }
    }

    /** `0C71`: no income from a lost province or while Italia is lost. */
    @Test
    fun incomeNeedsItalia() {
        val s = state()
        s.setProvinceStatus(p, 2)
        s.setLastTax(p, 9)
        assertEquals(0, s.provinceIncome(p))
        s.setProvinceStatus(0, 4)
        assertEquals(9, s.provinceIncome(p))
        s.setProvinceStatus(p, 0)
        assertEquals(0, s.provinceIncome(p))
    }

    /** `72DE`: first threshold ≥ prestige; rank never falls; 8 needs every province. */
    @Test
    fun rankUp() {
        val s = state()
        s.prestige = 30
        s.rankUp()
        assertEquals(1, s.rank)

        for (q in 0 until GameState.PROVINCE_COUNT) s.setProvinceStatus(q, 1)
        s.prestige = 256
        s.rankUp()
        assertEquals(8, s.rank)

        s.setProvinceStatus(26, 0)
        s.rankUp()
        assertEquals(7, s.rank)
        s.rank = 8
        s.rankUp()
        assertEquals(7, s.rank)

        s.rank = 5
        s.prestige = 10
        s.rankUp()
        assertEquals(5, s.rank)
    }

    @Test
    fun treasuryWraps() {
        val s = state()
        s.treasury = 65530
        s.collect(10)
        assertEquals(4, s.treasury)
    }

    /** `0CEB`: `DS:55E1` (the 'l' of "Restless") added with carry into the dword. */
    @Test
    fun Q_TURN_03_tributeCounter() {
        val s = state()
        s.ds.w16(TRIBUTE_TOTAL, 0xFFF0)
        s.ds.w8(0x55E1, 108)
        s.collect(0)
        assertEquals(0x0001005CL, s.tributeTotal)
    }
}
