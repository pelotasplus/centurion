package pl.pelotasplus.centurion.state

/** Read view of the strategic game state in DS (record layouts: chani L8971–9195). */
class GameState(val ds: DsImage) {
    /** Province p status, `DS:526C + 32p + 0x19`; non-zero = Rome's. */
    fun provinceStatus(p: Int): Int = ds.u8(PROVINCES + 32 * p + 0x19)
    fun anyProvinceOwned(): Boolean = (0 until PROVINCE_COUNT).any { provinceStatus(it) != 0 }

    fun legionLoc(i: Int): Int = ds.u8(LEGIONS + 20 * i + 0x0C)
    fun legionActive(i: Int): Boolean = ds.u8(LEGIONS + 20 * i + 0x0D) != 0xFF

    fun fleetLoc(k: Int): Int = ds.u8(FLEETS + 12 * k + 6)
    fun fleetActive(k: Int): Boolean = ds.u8(FLEETS + 12 * k + 8) != 0xFF

    fun armyLoc(a: Int): Int = ds.u8(ARMIES + 14 * a + 1)
    fun armyActive(a: Int): Boolean = ds.u16(ARMIES + 14 * a + 8) != 0

    val turn: Int get() = ds.u16(0x634C)
    val rank: Int get() = ds.u8(0x5971)
    val treasury: Int get() = ds.u16(0x634A)
    val popularity: Int get() = ds.u8(0x634E)
    val prestige: Int get() = ds.u16(0x594A)

    /** Land, races, arena, sea (`DS:048E..0491`). */
    val difficulty: List<Int> get() = (0 until 4).map { ds.u8(0x048E + it) }

    companion object {
        const val PROVINCES = 0x526C
        const val PROVINCE_COUNT = 27
        const val LEGIONS = 0x1918
        const val FLEETS = 0x110E
        const val ARMIES = 0xC112
    }
}
