package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.timing.GameScheduler

private const val NONE = 0xFF

/** `4BAC`'s 9 text pointers `3D7A..3D8A`; `3D8C` / `3D8E` end it on land / at sea. */
private const val ARMY_TEXT = 0x3D7A
private const val ARMY_LAND = 0x3D8C
private const val ARMY_SEA = 0x3D8E

/** "<n> Legionnaires must be left behind.\nBoard the Legion?" after `3AE4`'s itoa. */
private const val BOARD_PROMPT = 0x1F28

/** `5F82`'s 4 revolt text pointers `4ECC..4ED2` (legion name, `3FD5`, province, `3FE2`). */
private const val REVOLT_TEXT = 0x4ECC

/** `017f:08EF..0919`, MAIN's right click on [loc]: `3BAF(loc, 0)`, `3F23`; a legion -> `3EA3(k)`, `382A(k)`. */
suspend fun GameScheduler.localLegionMove(m: GameMachine, loc: Int, hooks: StrategicHooks) {
    val k = pickLegion(m, loc, 0)
    restoreListBox(m)
    if (k < LEGION_SLOTS) {
        moveLegionBox(m, k)
        moveLegion(m, k, hooks)
    }
}

/**
 * `017f:382A..3A2F`, move legion [k] from `own = +0C`. Marks (`8E62`, sprite #3 `DS:C10C`): every neighbour < 0x1B
 * at its anchor; from land, each neighbour's first Roman fleet (`1114..1138`) there with `+08` ≠ FF and `+09` = FF
 * is its boarding fleet, marked at anchor − (3, 4). Then `1CCE` and `35DB` / `359B` until Esc (`38FB`) or a click:
 * own location ends (`3913`); each neighbour index matching the click with a boarding fleet runs `3AE4`, and
 * boarded (`3957..397B`) sets fleet `+09` = k, legion `+11` = f, `+0E` = 1, `+0C` = the sea, done with `[bp-4]`
 * still FF. For land (`397E`) the move body `3987..3A19`: `+0E` = 1 (Q-MOVE-01), `5D20`, `4B3F` lost -> `[bp-4]` =
 * own (a legion aboard stays aboard); else not Rome's -> `5F82`, entered -> `7330(loc > 5 ? 5 : loc == 2 ? 30 :
 * 15)`; Rome's -> entered; entered from a sea leaves the fleet (`39F6..3A11`: fleet `+09` and `+11` = FF). A sea
 * not boarded keeps waiting. Exit `494A([bp-4])`, `1D8A`.
 */
suspend fun GameScheduler.moveLegion(m: GameMachine, k: Int, hooks: StrategicHooks) {
    val ds = m.ds
    val s = GameState(ds)
    var target = NONE
    val own = s.legionLoc(k)
    val boarding = IntArray(8) { NONE }
    m.cursor.push(false)
    val near = neighbours(ds, own)
    for ((i, n) in near.withIndex()) {
        if (n < GameState.PROVINCE_COUNT) mark(m, n, 0, 0)
        if (own < GameState.PROVINCE_COUNT) {
            val f = (0 until ROME_FLEETS).firstOrNull {
                s.fleetLoc(it) == n && s.fleetActive(it) && s.fleetLegion(it) == NONE
            }
            if (f != null) {
                boarding[i] = f
                mark(m, n, 3, 4)
            }
        }
    }
    m.cursor.show()
    var done = false
    while (!done) {
        waitRelease(m)
        if (waitInput(m) == MapEvent.Key) {
            if (ds.u8(KEY) == 0x1B) done = true
            continue
        }
        val loc = locationClick(m, ds.s16(MouseDriver.POS_X), ds.s16(MouseDriver.POS_Y))
        if (loc == own) done = true
        for (i in 0 until 8) {
            if (near[i] != loc) continue
            val f = boarding[i]
            if (f != NONE && boardPrompt(m, f, k, own)) {
                s.setFleetLegion(f, k)
                s.setLegionFleet(k, f)
                s.setLegionStatus(k, 1)
                s.setLegionLoc(k, loc)
                done = true
            }
            if (loc >= GameState.PROVINCE_COUNT) continue
            s.setLegionStatus(k, 1)
            m.music.stop()
            if (!meetArmies(m, loc, k, hooks)) {
                target = own
                done = true
                continue
            }
            val entered = if (s.provinceStatus(loc) == 0) {
                enterProvince(m, loc, k, hooks).also {
                    if (it != 0) s.addPrestige(if (loc > 5) 5 else if (loc == 2) 30 else 15)
                }
            } else {
                0xFFFF
            }
            if (entered != 0) {
                s.setLegionLoc(k, loc)
                target = loc
                if (own >= GameState.PROVINCE_COUNT) {
                    s.setFleetLegion(s.legionFleet(k), NONE)
                    s.setLegionFleet(k, NONE)
                }
            }
            done = true
        }
    }
    redrawMap(m, target)
    m.cursor.pop()
}

/**
 * `017f:3AE4(own, k, f)`: `3A32` fits legion [k] into fleet [f]; men cut -> `AC60` = `9FDC(cut)` + `DS:1F28`
 * ("<n> Legionnaires must be left behind.\nBoard the Legion?"), `5C20`; No -> false, nothing written. Then
 * `3B39..3BA0` ([boardFleet], the cut to [loc]'s manpower); true.
 */
suspend fun GameScheduler.boardPrompt(m: GameMachine, f: Int, k: Int, loc: Int): Boolean {
    val ds = m.ds
    val s = GameState(ds)
    val fit = s.fitLegion(k, f)
    if (fit.cut != 0) {
        val text = fit.cut.toShort().toString() + ds.cstr(BOARD_PROMPT)
        ds.strcpy(MESSAGE, text)
        if (!yesNo(m, text)) return false
    }
    s.boardFleet(k, f, loc, fit)
    return true
}

/** `8E62(C10C, anchor(loc) − (dx, dy))`. */
private fun mark(m: GameMachine, loc: Int, dx: Int, dy: Int) =
    anchor(m.ds, loc).let { (x, y) -> m.gfx.sprite(m.assets.init[3], x - dx, y - dy) }

/**
 * `4BAC(a, loc, number, name)`: `3D7C = 5222[army +02]`, `3D80 = 5222[loc]`, `6738(number)` -> `C072` (`3D84`),
 * `3D86 = name`, `3D8A = loc ≥ 0x1B ? [3D8E] : [3D8C]`; `AC60` = the 9 strings at `3D7A..3D8A`. The `59D4` is the caller's.
 */
fun armyBox(m: GameMachine, a: Int, loc: Int, number: Int, name: Int): String {
    val ds = m.ds
    ds.w16(ARMY_TEXT + 2, ds.u16(PLACE_NAMES + 2 * GameState(ds).armyNation(a)))
    ds.w16(ARMY_TEXT + 6, ds.u16(PLACE_NAMES + 2 * loc))
    romanNumeral(ds, number)
    ds.w16(ARMY_TEXT + 0x0C, name)
    ds.w16(ARMY_TEXT + 0x10, ds.u16(if (loc >= GameState.PROVINCE_COUNT) ARMY_SEA else ARMY_LAND))
    return joined(ds, "", ARMY_TEXT, 9)
}

/**
 * `4B3F(k, loc)`: each army 0..10 active (`+08` ≠ 0) at [loc], in slot order: `4BAC` box, `1E21` + `B06E` (the
 * `landBattle` hook); won -> `+08` = 0, lost -> result 0 and the next army still fights. True when none was lost.
 */
suspend fun GameScheduler.meetArmies(m: GameMachine, loc: Int, k: Int, hooks: StrategicHooks): Boolean {
    val s = GameState(m.ds)
    var result = true
    for (a in 0 until ARMY_SLOTS) {
        if (!s.armyActive(a) || s.armyLoc(a) != loc) continue
        messageBox(m, armyBox(m, a, loc, s.legionNumber(k), GameState.LEGIONS + 20 * k))
        if (with(hooks) { landBattle(m, loc, k, a) }) s.clearArmy(a) else result = false
    }
    return result
}

/**
 * `5F82(k, p)` head: `35DB`; [p] in revolt (`+1B` ≠ 0): `AC60` = `6738(+0A)` + the strings at `4ECC..4ED2`
 * (`4ECC` = name, `4ED0` = `5222[p]`), `59D4`, `landBattle(p, k, FF)`; won -> `+19` 1, `+1D` 0, `+16` = `[5FC0]`,
 * `53F8(p)`; `+1B` stays. Not in revolt: the talks from `602E` (the `parley` hook).
 */
suspend fun GameScheduler.enterProvince(m: GameMachine, p: Int, k: Int, hooks: StrategicHooks): Int {
    waitRelease(m)
    val ds = m.ds
    val s = GameState(ds)
    if (s.revolt(p) == 0) return with(hooks) { parley(m, p, k) }
    val numeral = romanNumeral(ds, s.legionNumber(k))
    ds.w16(REVOLT_TEXT, GameState.LEGIONS + 20 * k)
    ds.w16(REVOLT_TEXT + 4, ds.u16(PLACE_NAMES + 2 * p))
    messageBox(m, joined(ds, numeral, REVOLT_TEXT, 4))
    val r = if (with(hooks) { landBattle(m, p, k, 0xFF) }) 0xFFFF else 0
    if (r != 0) {
        s.setProvinceStatus(p, 1)
        s.setTurnsInStatus(p, 0)
        s.setTributeRate(p, ds.u8(GameState.TRIBUTE_POLICY))
        s.recallNavies(p)
    }
    return r
}

/** `9E32` / `9DF2`: [head] then the [n] strings pointed to from [at], into `AC60`. */
private fun joined(ds: DsImage, head: String, at: Int, n: Int): String =
    (head + (0 until n).joinToString("") { ds.cstr(ds.u16(at + 2 * it)) }).also { ds.strcpy(MESSAGE, it) }
