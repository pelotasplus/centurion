package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Legion rules on [SyntheticMap.ds] with the OVL tables poked (values from listing ovl0_data): costs `1EC8`
 * [20, 30, 60], caps `1AAC` [4200, 4200, 6000] / `1AB2` [0, 300, 600], men per ship `8EDE` [50, 100, 200],
 * short name `1C2E[0]` " Ital", strings `1E98`, `1D6A`, `1E74`, `1D9E`, `1DD0`, `1E02`, `1E4C`, `1E26`, `1F89`.
 */
class LegionRulesTest {
    private val ds: DsImage = SyntheticMap.ds()
    private val s = GameState(ds)
    private val rng = Rng(ds)
    private var pool = 0xE800

    private fun put(text: String): Int = pool.also { ds.strcpy(it, text); pool += text.length + 1 }

    init {
        listOf(20, 30, 60).forEachIndexed { i, v -> ds.w8(0x1EC8 + i, v) }
        listOf(4200, 4200, 6000).forEachIndexed { i, v -> ds.w16(0x1AAC + 2 * i, v) }
        listOf(0, 300, 600).forEachIndexed { i, v -> ds.w16(0x1AB2 + 2 * i, v) }
        listOf(50, 100, 200).forEachIndexed { i, v -> ds.w8(0x8EDE + i, v) }
        ds.w16(0x1C2E, put(" Ital"))
        mapOf(
            0x1E98 to RECRUITS, 0x1D6A to TALENTS, 0x1E74 to FULL, 0x1D9E to CAVALRY_RANK, 0x1DD0 to CONSULAR_RANK,
            0x1E02 to CONSULAR_MAX, 0x1E4C to UPGRADED_CAVALRY, 0x1E26 to UPGRADED_CONSULAR, 0x1F89 to ASSIGNED,
        ).forEach { (at, text) -> ds.strcpy(at, text) }
        // 6738 digit tables: "" for hundreds and tens 0, units "", I, II, III.
        ds.w16(0x4F82, put(""))
        ds.w16(0x4F6E, put(""))
        listOf("", "I", "II", "III").forEachIndexed { i, t -> ds.w16(0x4F5A + 2 * i, put(t)) }
        repeat(GameState.COMMANDER_COUNT) { c ->
            ds.w16(GameState.COMMANDERS + 6 * c, put(if (c == 12) "Fabius Hirrus" else "C$c"))
            s.setCommanderState(c, 1)
        }
    }

    private fun legion(k: Int, type: Int, inf: Int, cav: Int, courage: Int = 0, loc: Int = ITALIA) {
        s.setLegionType(k, type)
        s.setInfantry(k, inf)
        s.setCavalry(k, cav)
        s.setLegionCourage(k, courage)
        s.setLegionLoc(k, loc)
        s.setLegionStatus(k, 0)
        s.setLegionName(k, " Ital")
    }

    private fun province(p: Int, manpower: Int, courage: Int = 0) {
        s.setManpower(p, manpower)
        ds.w8(GameState.PROVINCES + 32 * p + 0x0E, courage)
    }

    /** `4392` body + `4733` + `44AE`: new-game Raise in Italia; the cost is charged only by [chargeRaise]. */
    @Test
    fun raiseNewGame() {
        province(ITALIA, 5000, 75)
        s.setLegionCounter(ITALIA, 1)
        ds.w8(0x5971, 1)
        s.treasury = 20
        legion(0, 0, 4200, 0)
        s.setCommander(0, 0)
        s.setCommanderState(0, 0)
        rng.seed(0x1B0F, 0xE6F9)
        assertNull(s.raiseRefusal(ITALIA, 0))
        assertEquals(1, s.raiseLegion(ITALIA, 0, rng))
        assertEquals(0, s.legionType(1))
        assertEquals(2, s.legionNumber(1))
        assertEquals(2, s.legionCounter(ITALIA))
        assertEquals(" Ital", s.legionName(1))
        assertEquals(4200, s.infantry(1))
        assertEquals(0, s.cavalry(1))
        assertEquals(75, s.legionCourage(1))
        assertEquals(ITALIA, s.legionLoc(1))
        assertEquals(2, s.legionStatus(1))
        assertEquals(0, ds.u8(GameState.LEGIONS + 20 + 0x0F))
        assertEquals(0xFF, s.legionFleet(1))
        assertEquals(ITALIA, s.legionHome(1))
        assertEquals(12, s.commander(1))
        assertEquals(0, s.commanderState(12))
        assertEquals(800, s.manpower(ITALIA))
        assertEquals(20, s.treasury)
        assertEquals("Fabius Hirrus is assigned\nto command II Ital", ds.cstr(MESSAGE))
        s.chargeRaise(0)
        assertEquals(0, s.treasury)
    }

    /** `43E5..43FB` caps by manpower; `43B2` signed `< 100`; `43CC` `1EC8[t] > treasury` (unsigned). */
    @Test
    fun raiseShortManpower() {
        s.treasury = 100
        province(ITALIA, 250)
        assertEquals(0, s.raiseLegion(ITALIA, 1, rng))
        assertEquals(250, s.cavalry(0))
        assertEquals(0, s.infantry(0))
        assertEquals(0, s.manpower(ITALIA))
        assertEquals(100, s.treasury)

        province(ITALIA, 99)
        assertEquals(0x1E98, s.raiseRefusal(ITALIA, 0))
        province(ITALIA, 100)
        assertNull(s.raiseRefusal(ITALIA, 0))
        province(ITALIA, 40000)
        assertEquals(0x1E98, s.raiseRefusal(ITALIA, 0))
        province(ITALIA, 5000)
        s.treasury = 19
        assertEquals(0x1D6A, s.raiseRefusal(ITALIA, 0))
        s.treasury = 20
        assertNull(s.raiseRefusal(ITALIA, 0))
    }

    /** `447B`: the province counter wraps above 50 to 1. */
    @Test
    fun raiseCounterWraps() {
        province(ITALIA, 5000)
        s.setLegionCounter(ITALIA, 50)
        val k = s.raiseLegion(ITALIA, 0, rng)
        assertEquals(1, s.legionNumber(k))
        assertEquals(1, s.legionCounter(ITALIA))
    }

    /** Q-LEGION-01: `46CD..46E7` treasury −= u32 (added·cost) / full. */
    @Test
    fun Q_LEGION_01_freeReinforcement() {
        province(ITALIA, 5000, 75)
        s.treasury = 20
        legion(0, 0, 4000, 0, 75)
        assertTrue(s.strengthenLegion(ITALIA, 0))
        assertEquals(4200, s.infantry(0))
        assertEquals(20, s.treasury)
        assertEquals(2, s.legionStatus(0))

        province(ITALIA, 5000, 75)
        legion(0, 0, 200, 0, 75)
        assertTrue(s.strengthenLegion(ITALIA, 0))
        assertEquals(4200, s.infantry(0))
        assertEquals(1000, s.manpower(ITALIA))
        assertEquals(1, s.treasury)
        assertEquals(2, s.legionStatus(0))
    }

    /** `45B5..45C7` money-limited avail = u32 treasury·full / cost; courage blend `4696..46C9`. */
    @Test
    fun strengthenMoneyLimited() {
        province(ITALIA, 5000, 75)
        s.treasury = 20
        legion(0, 1, 1000, 100, 60)
        assertTrue(s.strengthenLegion(ITALIA, 0))
        assertEquals(3800, s.infantry(0))
        assertEquals(300, s.cavalry(0))
        assertEquals(2000, s.manpower(ITALIA))
        assertEquals(70, s.legionCourage(0))
        assertEquals(0, s.treasury)
        assertEquals(2, s.legionStatus(0))
    }

    /** `4574..4591`: at caps → `1E74`, nothing written. */
    @Test
    fun strengthenFull() {
        province(ITALIA, 5000, 75)
        s.treasury = 20
        legion(0, 0, 4200, 0, 60)
        val before = ds.bytes.copyOf()
        assertFalse(s.strengthenLegion(ITALIA, 0))
        assertContentEquals(before, ds.bytes)
    }

    /** Q-LEGION-03: 0-man legion with 0 men added skips courage division (`46C3`), keeping courage unchanged. */
    @Test
    fun Q_LEGION_03_zeroManStrengthenNoCrash() {
        province(ITALIA, 0, 75)
        s.treasury = 20
        legion(0, 0, 0, 0, 60)
        assertTrue(s.strengthenLegion(ITALIA, 0))
        assertEquals(60, s.legionCourage(0))
        assertEquals(0, s.infantry(0))
        assertEquals(0, s.cavalry(0))
        assertEquals(0, s.legionStatus(0))
        assertEquals(20, s.treasury)

        province(ITALIA, 500, 75)
        s.treasury = 0
        legion(0, 0, 0, 0, 60)
        assertTrue(s.strengthenLegion(ITALIA, 0))
        assertEquals(60, s.legionCourage(0))
        assertEquals(0, s.infantry(0))
        assertEquals(0, s.cavalry(0))
        assertEquals(500, s.manpower(ITALIA))
        assertEquals(0, s.legionStatus(0))
        assertEquals(0, s.treasury)
    }

    /** Q-LEGION-02: no free commander → every state ≠ 0 (fallen too) revived and listed. */
    @Test
    fun Q_LEGION_02_fallenRevived() {
        repeat(GameState.COMMANDER_COUNT) { s.setCommanderState(it, 2) }
        s.setCommanderState(0, 0)
        legion(0, 0, 4200, 0)
        s.setLegionNumber(0, 2)
        rng.seed(0x1B0F, 0xE6F9)
        assertEquals("Fabius Hirrus is assigned\nto command II Ital", s.assignCommander(0, rng))
        assertEquals(12, s.commander(0))
        assertEquals(0, s.commanderState(0))
        assertEquals(0, s.commanderState(12))
        assertEquals(List(22) { 1 }, ((1..11) + (13..23)).map { s.commanderState(it) })
    }

    /** `4733` returns early for an empty slot. */
    @Test
    fun assignCommanderEmptySlot() {
        assertNull(s.assignCommander(3, rng))
        assertEquals(1, s.commanderState(12))
    }

    /** `3F97`: rank gates `5971` < 2 / < 6, cost `1EC9−1EC8` / `1ECA−1EC9`. */
    @Test
    fun upgradeGates() {
        legion(0, 0, 4200, 0)
        ds.w8(0x5971, 1)
        s.treasury = 100
        assertEquals(CAVALRY_RANK, s.upgradeLegion(0))
        ds.w8(0x5971, 2)
        s.treasury = 9
        assertEquals(TALENTS, s.upgradeLegion(0))
        assertEquals(0, s.legionType(0))
        s.treasury = 10
        assertEquals(" Ital$UPGRADED_CAVALRY", s.upgradeLegion(0))
        assertEquals(1, s.legionType(0))
        assertEquals(0, s.treasury)
        s.treasury = 100
        assertEquals(CONSULAR_RANK, s.upgradeLegion(0))
        ds.w8(0x5971, 6)
        s.treasury = 29
        assertEquals(TALENTS, s.upgradeLegion(0))
        s.treasury = 30
        assertEquals(" Ital$UPGRADED_CONSULAR", s.upgradeLegion(0))
        assertEquals(2, s.legionType(0))
        assertEquals(0, s.treasury)
        assertEquals(CONSULAR_MAX, s.upgradeLegion(0))
    }

    /** `4816`: commander freed unless fallen; Q-NAVAL-01 leaves fleet `+09` / legion `+11`. */
    @Test
    fun disbandKeepsFallen() {
        legion(1, 0, 4200, 0)
        s.setCommander(1, 3)
        s.setCommanderState(3, 2)
        s.setLegionFleet(1, 0)
        s.setFleetLegion(0, 1)
        s.disbandLegion(1)
        assertEquals(0xFF, s.legionType(1))
        assertEquals(0xFF, s.legionLoc(1))
        assertEquals(2, s.commanderState(3))
        assertEquals(0, s.legionFleet(1))
        assertEquals(1, s.fleetLegion(0))

        legion(2, 0, 4200, 0)
        s.setCommander(2, 4)
        s.setCommanderState(4, 0)
        s.disbandLegion(2)
        assertEquals(1, s.commanderState(4))
    }

    /** `3A32` fit, `3B39..3BA0` board; `04FA` signed cap. */
    @Test
    fun fitAndBoard() {
        legion(0, 0, 4200, 250)
        listOf(4, 3, 4).forEachIndexed { i, n -> s.setShips(0, i, n) }
        val fit = s.fitLegion(0, 0)
        assertEquals(Fit(300, 250, 3900), fit)
        assertEquals(4200, s.infantry(0))
        province(NARBONENSIS, 4500)
        ds.w16(GameState.PROVINCES + 32 * NARBONENSIS + 0x0A, 6000)
        s.boardFleet(0, 0, NARBONENSIS, fit)
        assertEquals(300, s.infantry(0))
        assertEquals(250, s.cavalry(0))
        assertEquals(118, s.menPerShip(0))
        assertEquals(6000, s.manpower(NARBONENSIS))

        legion(1, 0, 4200, 400)
        listOf(1, 0, 0).forEachIndexed { i, n -> s.setShips(1, i, n) }
        assertEquals(Fit(0, 12, 388 + 4200), s.fitLegion(1, 1))

        province(NARBONENSIS, 30000)
        s.boardFleet(0, 0, NARBONENSIS, Fit(300, 250, 5000))
        assertEquals(35000, s.manpower(NARBONENSIS))
    }

    /** Q-NAVAL-03 (`017f:3B77`): boarding a 0-ship fleet stores menPerShip = 0 without dividing by zero. */
    @Test
    fun Q_NAVAL_03_boardZeroShipFleetNoCrash() {
        legion(0, 0, 4200, 250, loc = NARBONENSIS)
        s.setLegionFleet(0, 0xFF)
        s.setFleetLegion(0, 0xFF)
        s.setMenPerShip(0, 99)
        listOf(0, 0, 0).forEachIndexed { i, n -> s.setShips(0, i, n) }
        province(NARBONENSIS, 500)
        ds.w16(GameState.PROVINCES + 32 * NARBONENSIS + 0x0A, 6000)
        val fit = s.fitLegion(0, 0)
        assertEquals(Fit(0, 0, 4450), fit)

        s.boardFleet(0, 0, NARBONENSIS, fit)
        assertEquals(0, s.infantry(0))
        assertEquals(0, s.cavalry(0))
        assertEquals(0, s.menPerShip(0))
        assertEquals(4950, s.manpower(NARBONENSIS))
        assertEquals(0xFF, s.fleetLegion(0))
        assertEquals(0xFF, s.legionFleet(0))
        assertEquals(NARBONENSIS, s.legionLoc(0))
        assertEquals(0, s.legionStatus(0))

        // Control: 1/0/0 ships, 300 inf, 50 cav -> (4*50 + 300) / 1 = 500 & 0xFF = 244 (u8 truncation).
        legion(1, 0, 300, 50, loc = NARBONENSIS)
        listOf(1, 0, 0).forEachIndexed { i, n -> s.setShips(1, i, n) }
        s.boardFleet(1, 1, NARBONENSIS, Fit(300, 50, 0))
        assertEquals(244, s.menPerShip(1))
    }

    /** `7330`: `04FA(p, d, 256)` / `050F(p, |d|, 0)`. */
    @Test
    fun prestigeCaps() {
        s.prestige = 250
        s.addPrestige(15)
        assertEquals(256, s.prestige)
        s.prestige = 3
        s.addPrestige(-5)
        assertEquals(0, s.prestige)
        s.prestige = 100
        s.addPrestige(-5)
        assertEquals(95, s.prestige)
    }

    private companion object {
        const val ITALIA = 0
        const val NARBONENSIS = 24
        const val RECRUITS = "There are not enough\nrecruits to raise a legion"
        const val TALENTS = "You do not have enough\ntalents to raise that legion"
        const val FULL = "Legion is already\nat full strength"
        const val CAVALRY_RANK = "You cannot command a\nCavalry Legion at this rank"
        const val CONSULAR_RANK = "You cannot command a \nConsular Army at this rank"
        const val CONSULAR_MAX = "Consular Armies\nmay not be upgraded"
        const val UPGRADED_CAVALRY = " has been upgraded\nto a Cavalry Legion"
        const val UPGRADED_CONSULAR = " has been upgraded\nto a Consular Army"
        const val ASSIGNED = " is assigned\nto command "
    }
}
