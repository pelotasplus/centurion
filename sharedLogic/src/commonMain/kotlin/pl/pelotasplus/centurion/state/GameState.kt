package pl.pelotasplus.centurion.state

/** View of the strategic game state in DS (record layouts: chani L8971–9195). */
class GameState(val ds: DsImage) {
    /** Province p status, `DS:526C + 32p + 0x19`; non-zero = Rome's. */
    fun provinceStatus(p: Int): Int = ds.u8(PROVINCES + 32 * p + 0x19)
    fun anyProvinceOwned(): Boolean = (0 until PROVINCE_COUNT).any { provinceStatus(it) != 0 }

    fun provinceName(p: Int): String = ds.ptrStr(PROVINCE_NAMES, p)
    fun infantryMax(p: Int): Int = ds.u16(prov(p) + 0x00)
    fun cavalryMax(p: Int): Int = ds.u16(prov(p) + 0x02)
    fun nativeInfantry(p: Int): Int = ds.u16(prov(p) + 0x04)
    fun setNativeInfantry(p: Int, v: Int) = ds.w16(prov(p) + 0x04, v)
    fun nativeCavalry(p: Int): Int = ds.u16(prov(p) + 0x06)
    fun setNativeCavalry(p: Int, v: Int) = ds.w16(prov(p) + 0x06, v)
    fun fullTax(p: Int): Int = ds.u8(prov(p) + 0x0C)
    fun setFullTax(p: Int, v: Int) = ds.w8(prov(p) + 0x0C, v)
    fun discipline(p: Int): Int = ds.u8(prov(p) + 0x0F)
    fun elephants(p: Int): Int = ds.u8(prov(p) + 0x10)
    fun manpower(p: Int): Int = ds.u16(prov(p) + 0x08)
    fun courage(p: Int): Int = ds.u8(prov(p) + 0x0E)
    fun awe(p: Int): Int = ds.s8(prov(p) + 0x11)
    fun unrest(p: Int): Int = ds.s8(prov(p) + 0x12)
    fun setUnrest(p: Int, v: Int) = ds.w8(prov(p) + 0x12, v)
    fun wealth(p: Int): Int = ds.u8(prov(p) + 0x13)
    fun setWealth(p: Int, v: Int) = ds.w8(prov(p) + 0x13, v)
    fun loyalty(p: Int): Int = ds.s8(prov(p) + 0x14)
    fun setLoyalty(p: Int, v: Int) = ds.w8(prov(p) + 0x14, v)
    fun lastTax(p: Int): Int = ds.u8(prov(p) + 0x15)
    fun setLastTax(p: Int, v: Int) = ds.w8(prov(p) + 0x15, v)
    fun tributeRate(p: Int): Int = ds.u8(prov(p) + 0x16)
    fun setTributeRate(p: Int, v: Int) = ds.w8(prov(p) + 0x16, v)
    fun tolerated(p: Int): Int = ds.u8(prov(p) + 0x17)
    fun setTolerated(p: Int, v: Int) = ds.w8(prov(p) + 0x17, v)
    fun plunder(p: Int): Int = ds.u8(prov(p) + 0x18)
    fun setPlunder(p: Int, v: Int) = ds.w8(prov(p) + 0x18, v)
    fun maxManpower(p: Int): Int = ds.u16(prov(p) + 0x0A)
    fun setManpower(p: Int, v: Int) = ds.w16(prov(p) + 0x08, v)
    fun setProvinceStatus(p: Int, v: Int) = ds.w8(prov(p) + 0x19, v)
    fun revolt(p: Int): Int = ds.u8(prov(p) + 0x1B)
    fun setRevolt(p: Int, v: Int) = ds.w8(prov(p) + 0x1B, v)
    fun legionCounter(p: Int): Int = ds.u8(prov(p) + 0x1C)
    fun setLegionCounter(p: Int, v: Int) = ds.w8(prov(p) + 0x1C, v)
    fun turnsInStatus(p: Int): Int = ds.u8(prov(p) + 0x1D)
    fun setTurnsInStatus(p: Int, v: Int) = ds.w8(prov(p) + 0x1D, v)
    fun weight(p: Int): Int = ds.u8(prov(p) + 0x1E)

    fun legionName(k: Int): String = ds.cstr(LEGIONS + 20 * k)
    fun infantry(k: Int): Int = ds.u16(LEGIONS + 20 * k + 0x06)
    fun cavalry(k: Int): Int = ds.u16(LEGIONS + 20 * k + 0x08)
    fun legionNumber(k: Int): Int = ds.u8(LEGIONS + 20 * k + 0x0A)
    fun legionCourage(k: Int): Int = ds.u8(LEGIONS + 20 * k + 0x0B)

    /** 0xFF = empty slot. */
    fun legionType(k: Int): Int = ds.u8(LEGIONS + 20 * k + 0x0D)
    fun legionStatus(k: Int): Int = ds.u8(LEGIONS + 20 * k + 0x0E)

    /** 0xFF = none. */
    fun legionFleet(k: Int): Int = ds.u8(LEGIONS + 20 * k + 0x11)

    fun legionLoc(i: Int): Int = ds.u8(LEGIONS + 20 * i + 0x0C)
    fun legionActive(i: Int): Boolean = ds.u8(LEGIONS + 20 * i + 0x0D) != 0xFF

    /** `strcpy` into `+0x00`, as `4392` / `446F`. */
    fun setLegionName(k: Int, s: CharSequence) {
        s.forEachIndexed { i, c -> ds.w8(leg(k) + i, c.code) }
        ds.w8(leg(k) + s.length, 0)
    }
    fun setInfantry(k: Int, v: Int) = ds.w16(leg(k) + 0x06, v)
    fun setCavalry(k: Int, v: Int) = ds.w16(leg(k) + 0x08, v)
    fun setLegionNumber(k: Int, v: Int) = ds.w8(leg(k) + 0x0A, v)
    fun setLegionCourage(k: Int, v: Int) = ds.w8(leg(k) + 0x0B, v)
    fun setLegionLoc(k: Int, v: Int) = ds.w8(leg(k) + 0x0C, v)
    fun setLegionType(k: Int, v: Int) = ds.w8(leg(k) + 0x0D, v)
    fun setLegionStatus(k: Int, v: Int) = ds.w8(leg(k) + 0x0E, v)
    fun setAfterBattle(k: Int, v: Int) = ds.w8(leg(k) + 0x0F, v)
    fun commander(k: Int): Int = ds.u8(leg(k) + 0x10)
    fun setCommander(k: Int, v: Int) = ds.w8(leg(k) + 0x10, v)
    fun setLegionFleet(k: Int, v: Int) = ds.w8(leg(k) + 0x11, v)
    fun legionHome(k: Int): Int = ds.u8(leg(k) + 0x12)
    fun setLegionHome(k: Int, v: Int) = ds.w8(leg(k) + 0x12, v)

    fun fleetLoc(k: Int): Int = ds.u8(FLEETS + 12 * k + 6)
    fun fleetActive(k: Int): Boolean = ds.u8(FLEETS + 12 * k + 8) != 0xFF
    fun ships(f: Int, kind: Int): Int = ds.u16(fleet(f) + 2 * kind)
    fun setShips(f: Int, kind: Int, v: Int) = ds.w16(fleet(f) + 2 * kind, v)
    fun setFleetLoc(f: Int, v: Int) = ds.w8(fleet(f) + 0x06, v)
    fun fleetHome(f: Int): Int = ds.u8(fleet(f) + 0x07)
    fun setFleetHome(f: Int, v: Int) = ds.w8(fleet(f) + 0x07, v)

    /** 0xFF = dead. */
    fun fleetStatus(f: Int): Int = ds.u8(fleet(f) + 0x08)
    fun setFleetStatus(f: Int, v: Int) = ds.w8(fleet(f) + 0x08, v)

    /** 0xFF = none. */
    fun fleetLegion(f: Int): Int = ds.u8(fleet(f) + 0x09)
    fun setFleetLegion(f: Int, v: Int) = ds.w8(fleet(f) + 0x09, v)
    fun menPerShip(f: Int): Int = ds.u8(fleet(f) + 0x0A)
    fun setMenPerShip(f: Int, v: Int) = ds.w8(fleet(f) + 0x0A, v)

    /** 1 wanders to a random neighbour, 0 marches (`4F43`). */
    fun armyWanders(a: Int): Int = ds.u8(army(a) + 0x00)
    fun setArmyWanders(a: Int, v: Int) = ds.w8(army(a) + 0x00, v)
    fun armyLoc(a: Int): Int = ds.u8(ARMIES + 14 * a + 1)
    fun setArmyLoc(a: Int, v: Int) = ds.w8(army(a) + 0x01, v)
    fun armyActive(a: Int): Boolean = ds.u16(ARMIES + 14 * a + 8) != 0

    /** u16: 0xFFFF active, 0 empty. */
    fun setArmyActive(a: Int, v: Int) = ds.w16(army(a) + 0x08, v)

    /** u16 (`4BAC` `mov bx,[bx-3EECh]`). */
    fun armyNation(a: Int): Int = ds.u16(army(a) + 0x02)
    fun armyCavalry(a: Int): Int = ds.u16(army(a) + 0x04)
    fun armyInfantry(a: Int): Int = ds.u16(army(a) + 0x06)
    fun setArmyNation(a: Int, v: Int) = ds.w16(army(a) + 0x02, v)
    fun setArmyCavalry(a: Int, v: Int) = ds.w16(army(a) + 0x04, v)
    fun setArmyInfantry(a: Int, v: Int) = ds.w16(army(a) + 0x06, v)

    /** u8 (`5339` `mov al,[bx-3EE4h]`); `+0x0B` is another field. */
    fun armyElephants(a: Int): Int = ds.u8(army(a) + 0x0A)
    fun setArmyElephants(a: Int, v: Int) = ds.w8(army(a) + 0x0A, v)
    fun armyDiscipline(a: Int): Int = ds.u8(army(a) + 0x0B)
    fun setArmyDiscipline(a: Int, v: Int) = ds.w8(army(a) + 0x0B, v)
    fun armyCourage(a: Int): Int = ds.u8(army(a) + 0x0C)
    fun setArmyCourage(a: Int, v: Int) = ds.w8(army(a) + 0x0C, v)
    fun clearArmy(a: Int) = ds.w16(army(a) + 0x08, 0)

    fun commanderName(c: Int): String = ds.cstr(ds.u16(COMMANDERS + 6 * c))

    /** 0 commanding, 1 free, 2 fallen. */
    fun commanderState(c: Int): Int = ds.u8(COMMANDERS + 6 * c + 4)
    fun setCommanderState(c: Int, v: Int) = ds.w8(COMMANDERS + 6 * c + 4, v)

    var turn: Int
        get() = ds.u16(0x634C)
        set(v) = ds.w16(0x634C, v)
    var rank: Int
        get() = ds.u8(0x5971)
        set(v) = ds.w8(0x5971, v)
    var treasury: Int
        get() = ds.u16(0x634A)
        set(v) = ds.w16(0x634A, v)

    /** u8: `6DF6` is a byte `shr`. */
    var popularity: Int
        get() = ds.u8(0x634E)
        set(v) = ds.w8(0x634E, v)
    var prestige: Int
        get() = ds.u16(0x594A)
        set(v) = ds.w16(0x594A, v)

    /** Land, races, arena, sea (`DS:048E..0491`). */
    val difficulty: List<Int> get() = (0 until 4).map { ds.u8(0x048E + it) }

    private fun prov(p: Int) = PROVINCES + 32 * p
    private fun leg(k: Int) = LEGIONS + 20 * k
    private fun fleet(f: Int) = FLEETS + 12 * f
    private fun army(a: Int) = ARMIES + 14 * a

    companion object {
        const val PROVINCES = 0x526C
        private const val PROVINCE_NAMES = 0x5222
        const val PROVINCE_COUNT = 27
        const val LEGIONS = 0x1918
        const val FLEETS = 0x110E
        const val ARMIES = 0xC112
        const val ARMY_COUNT = 14

        /** Legion slot 12: the garrison. */
        const val GARRISON = 12
        const val TRIBUTE_POLICY = 0x5FC0
        const val COMMANDERS = 0x1A1C
        const val COMMANDER_COUNT = 24
        const val MARAUDERS = 6

        /** u32. */
        const val PLUNDER_TOTAL = 0xC09A
    }
}
