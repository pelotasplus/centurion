package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.timing.GameScheduler

/** 200 row pointers into the RLE rows `DS:1FA2..3A95` (byte pairs: location, run length). */
private const val ROWS = 0x3A96
private const val EASTER_EGG = 0x57BC
private const val NAMES = 0x5222
private const val FLEET_NAMES = 0x1100
private const val NAME_TEXT = 0xAC60

/** `017f:6C67` lookup: 0..36 a location, 0xFF a border line, 0xFE the Channel easter egg (Q-MAP-02). */
fun GameMachine.locationAt(x: Int, y: Int): Int {
    val row = ds.u16(ROWS + 2 * y)
    var sum = 0
    var i = 0
    var loc = 0
    while (sum < 0x13F) {
        loc = ds.u8(row + i)
        sum += ds.u8(row + i + 1)
        i += 2
        if (x < sum) break
    }
    return loc
}

/** `017f:6C67`: 0xFE shows `DS:[57BC]` and returns 0xFF (Q-MAP-02, faithful). */
suspend fun GameScheduler.locationClick(m: GameMachine, x: Int, y: Int): Int {
    val loc = m.locationAt(x, y)
    if (loc != 0xFE) return loc
    messageBox(m, m.ds.cstr(m.ds.u16(EASTER_EGG)))
    return 0xFF
}

/**
 * `017f:720B`: `DS:AC60` = "Marauding Army\nof " (`58E3`) + nation + "\nin " (`58F6`) for the first active army
 * there; else at sea (> 0x1A) the first active fleet 3..5 there: its name (`DS:1100`) + "\nin " (`58FB`). Then the
 * location's name (`DS:5222`), through [messageBox].
 */
suspend fun GameScheduler.nameBox(m: GameMachine, loc: Int) {
    val ds = m.ds
    val state = GameState(ds)
    val l = loc and 0xFF
    val army = (0 until 11).firstOrNull { state.armyActive(it) && state.armyLoc(it) == l }
    val s = StringBuilder()
    if (army != null) {
        val nation = ds.u16(GameState.ARMIES + 14 * army + 2)
        s.append(ds.cstr(0x58E3)).append(ds.cstr(ds.u16(NAMES + 2 * nation))).append(ds.cstr(0x58F6))
    } else if (l > 0x1A) {
        (3 until 6).firstOrNull { state.fleetActive(it) && state.fleetLoc(it) == l }?.let {
            s.append(ds.cstr(ds.u16(FLEET_NAMES + 2 * it))).append(ds.cstr(0x58FB))
        }
    }
    s.append(ds.cstr(ds.u16(NAMES + 2 * l)))
    ds.wcstr(NAME_TEXT, s)
    messageBox(m, ds.cstr(NAME_TEXT))
}

private fun DsImage.wcstr(off: Int, s: CharSequence) {
    s.forEachIndexed { i, c -> w8(off + i, c.code) }
    w8(off + s.length, 0)
}
