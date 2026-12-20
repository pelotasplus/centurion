package pl.pelotasplus.centurion.state

/** View of the strategic game state in DS (record layouts: chani L8971–9195). */
class GameState(val ds: DsImage) {
    /** Province p status, `DS:526C + 32p + 0x19`; non-zero = Rome's. */
    fun provinceStatus(p: Int): Int = ds.u8(PROVINCES + 32 * p + 0x19)
    fun anyProvinceOwned(): Boolean = (0 until PROVINCE_COUNT).any { provinceStatus(it) != 0 }

    fun provinceName(p: Int): String = ds.ptrStr(PROVINCE_NAMES, p)
    fun manpower(p: Int): Int = ds.u16(prov(p) + 0x08)
    fun courage(p: Int): Int = ds.u8(prov(p) + 0x0E)
    fun awe(p: Int): Int = ds.s8(prov(p) + 0x11)
    fun unrest(p: Int): Int = ds.s8(prov(p) + 0x12)
    fun setUnrest(p: Int, v: Int) = ds.w8(prov(p) + 0x12, v)
    fun wealth(p: Int): Int = ds.u8(prov(p) + 0x13)
    fun setWealth(p: Int, v: Int) = ds.w8(prov(p) + 0x13, v)
    fun loyalty(p: Int): Int = ds.s8(prov(p) + 0x14)
    fun lastTax(p: Int): Int = ds.u8(prov(p) + 0x15)
    fun tributeRate(p: Int): Int = ds.u8(prov(p) + 0x16)
    fun setTributeRate(p: Int, v: Int) = ds.w8(prov(p) + 0x16, v)
    fun plunder(p: Int): Int = ds.u8(prov(p) + 0x18)
    fun setPlunder(p: Int, v: Int) = ds.w8(prov(p) + 0x18, v)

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

    fun fleetLoc(k: Int): Int = ds.u8(FLEETS + 12 * k + 6)
    fun fleetActive(k: Int): Boolean = ds.u8(FLEETS + 12 * k + 8) != 0xFF

    fun armyLoc(a: Int): Int = ds.u8(ARMIES + 14 * a + 1)
    fun armyActive(a: Int): Boolean = ds.u16(ARMIES + 14 * a + 8) != 0

    val turn: Int get() = ds.u16(0x634C)
    val rank: Int get() = ds.u8(0x5971)
    var treasury: Int
        get() = ds.u16(0x634A)
        set(v) = ds.w16(0x634A, v)

    /** u8: `6DF6` is a byte `shr`. */
    var popularity: Int
        get() = ds.u8(0x634E)
        set(v) = ds.w8(0x634E, v)
    val prestige: Int get() = ds.u16(0x594A)

    /** Land, races, arena, sea (`DS:048E..0491`). */
    val difficulty: List<Int> get() = (0 until 4).map { ds.u8(0x048E + it) }

    private fun prov(p: Int) = PROVINCES + 32 * p

    companion object {
        const val PROVINCES = 0x526C
        private const val PROVINCE_NAMES = 0x5222
        const val PROVINCE_COUNT = 27
        const val LEGIONS = 0x1918
        const val FLEETS = 0x110E
        const val ARMIES = 0xC112
        const val TRIBUTE_POLICY = 0x5FC0

        /** u32. */
        const val PLUNDER_TOTAL = 0xC09A
    }
}
