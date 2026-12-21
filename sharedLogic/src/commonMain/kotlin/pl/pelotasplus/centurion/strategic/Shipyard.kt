package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.render.numberLeft
import pl.pelotasplus.centurion.render.numberRight
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.timing.GameScheduler

/** `2A32`: label pointers of `11DC` items 0..2 (step 12) and " ships". */
private const val SHIP_LABELS = 0x116A
private const val SHIPS_SUFFIX = 0x1162

private const val CONTINUE = 3

/** The count dialog menu (OK, Cancel, '+', '-'), its count byte, and `2900`'s held-button word (0 = held). */
private const val COUNT_MENU = 0x11CA
private const val COUNT_ITEMS = 0x11D8
private const val HELD_BUTTON = 0x12D2

/** Ship records `11EE + 14k`: inline name, cost u8 at +0x0D. */
private const val SHIP_RECORDS = 0x11EE
private const val SHIP_COST = 0x0D

/** "Cost:", "Available talents:", "Enter to Buy      ESC to Cancel". */
private const val COST_TEXT = 0x12DA
private const val TALENTS_TEXT = 0x12E0
private const val KEYS_TEXT = 0x12F3

private const val OK = 0
private const val CANCEL = 1
private const val PLUS = 2
private const val MINUS = 3

/**
 * `017f:2458(p)`: `35DB`; a [shipyard] refusal -> `59D4`, return. Else `1D55(0)`, `2A32(f)`, the old counts
 * `[bp-0A/-8/-6]`, `12D4[0..2]` = 0; `54C8(11DC, di)` until Continue / Esc: `55FF`, 0..2 -> `26D0(f, kind, old)`,
 * then `585B(11DC, di, 0)`, `55EA`. Exit: [closeShipyard] (`2615..2677`), `1D8A`.
 */
suspend fun GameScheduler.shipyardPanel(m: GameMachine, p: Int) {
    val ds = m.ds
    val s = GameState(ds)
    waitRelease(m)
    val yard = s.shipyard(p)
    if (yard is Yard.Refused) {
        messageBox(m, ds.cstr(yard.text))
        return
    }
    yard as Yard.Open
    val f = yard.f
    m.cursor.push(false)
    shipTypes(m, f)
    val old = List(SHIP_KINDS) { s.ships(f, it) }
    repeat(SHIP_KINDS) { ds.w16(SHIPS_BOUGHT + 2 * it, 0) }
    val d = MenuDesc(ds, SHIP_MENU)
    var di = 0
    var exit = false
    while (!exit) {
        di = runMenu(m, d, di)
        m.gfx.deactivateMenu(d)
        when (di) {
            in 0 until SHIP_KINDS -> shipCount(m, f, di, old[di])
            CONTINUE, MENU_ESC -> exit = true
        }
        m.gfx.unlightItem(d, di)
        m.gfx.activateMenu(d, m.assets)
    }
    s.closeShipyard(p, f, yard.reinforce, old)
    m.cursor.pop()
}

/**
 * `017f:2A32(f)`: `1D55(0)`, `35DB`; each label of items 0..2 cut after its first space (`9FF8`; none -> kept) and
 * `itoa(ships, AC60, 10)` + " ships" appended in place; `5614(11DC, 1)`; ships #9..#11 at (0x5A, 0x60), (0x52, 0x79),
 * (0x41, 0x96); the fleet's name in colour 0 centred at (0x6D, 0xB7); `1D8A`.
 */
suspend fun GameScheduler.shipTypes(m: GameMachine, f: Int) {
    val ds = m.ds
    val s = GameState(ds)
    m.cursor.push(false)
    waitRelease(m)
    for (k in 0 until SHIP_KINDS) {
        ds.strcpy(MESSAGE, s.ships(f, k).toShort().toString())
        val label = ds.u16(SHIP_LABELS + 12 * k)
        val text = ds.cstr(label)
        val space = text.indexOf(' ')
        if (space < 0) continue
        ds.strcpy(label, text.substring(0, space + 1) + ds.cstr(MESSAGE) + ds.cstr(SHIPS_SUFFIX))
    }
    m.gfx.drawMenu(MenuDesc(ds, SHIP_MENU), 1, m.assets)
    m.gfx.sprite(m.assets.init[9], 0x5A, 0x60)
    m.gfx.sprite(m.assets.init[10], 0x52, 0x79)
    m.gfx.sprite(m.assets.init[11], 0x41, 0x96)
    ds.w16(TEXT_COLOUR, 0)
    m.gfx.textCentred(ds.ptrStr(FLEET_NAMES, f), 0x6D, 0xB7)
    m.cursor.pop()
}

/**
 * `017f:26D0(f, kind, old)`: (0x54,0x4B)-(0xEA,0x83) saved, [countDialog], `35DB`. Each pass (`271B`) shows
 * `12D4[kind]` + the bought and the talents left, then [countMenu]: Esc / Cancel exit; OK adds the bought to
 * `12D4[kind]` and the ships and stores the talents; '+' while `cnt < 999` and `cost ≤ talents`; '-' while
 * `cnt > old` (unsigned). Exit: the region restored, `44E5`, `2A32(f)`.
 */
suspend fun GameScheduler.shipCount(m: GameMachine, f: Int, kind: Int, old: Int) {
    val ds = m.ds
    val s = GameState(ds)
    val gfx = m.gfx
    gfx.saveToBack(0x54, 0x4B, 0xEA, 0x83)
    countDialog(m, kind)
    val cost = ds.u8(SHIP_RECORDS + 14 * kind + SHIP_COST)
    val bought = SHIPS_BOUGHT + 2 * kind
    var cnt = s.ships(f, kind)
    var tal = s.treasury
    var delta = 0
    waitRelease(m)
    var exit = false
    while (!exit) {
        ds.w16(FILL_COLOUR, 15)
        gfx.fill(0x65, 0x54, 0x77, 0x5F)
        ds.w16(TEXT_COLOUR, 0)
        gfx.numberRight(((ds.u16(bought) + delta).toShort()).toLong(), 0x77, 0x55)
        ds.w16(FILL_COLOUR, ds.u16(PANEL_COLOUR))
        gfx.fill(0xC2, 0x74, 0xE5, 0x7E)
        ds.w16(TEXT_COLOUR, 0)
        gfx.numberLeft(tal.toLong(), 0xC2, 0x74)
        when (countMenu(m, MenuDesc(ds, COUNT_MENU))) {
            MENU_ESC, CANCEL -> exit = true
            OK -> {
                ds.w16(bought, ds.u16(bought) + delta)
                s.setShips(f, kind, (s.ships(f, kind) + delta) and 0xFFFF)
                s.treasury = tal
                exit = true
            }
            PLUS -> if (cnt < 999 && cost <= tal) {
                cnt++
                delta++
                tal -= cost
            }
            MINUS -> if (cnt > old) {
                cnt--
                delta--
                tal = (tal + cost) and 0xFFFF
            }
        }
    }
    gfx.copyBack(0x54, 0x4B, 0xEA, 0x83)
    showTalents(m)
    shipTypes(m, f)
}

/**
 * `017f:2852(kind)`: `11CA`'s count byte 2 (OK, Cancel) with a driver, 0 without, for `5614(11CA, 2)`, then 4; the
 * arrows `C0EC` (0x5A,0x51) and `C0EE` (0x5A,0x5B); in colour 0 the ship's name (0x7C,0x55), "Cost:" (0xBE,0x55), the
 * cost (0xD6,0x55), "Available talents:" (0x72,0x74), and without a driver the keys line at (0x5A,0x69).
 */
internal fun countDialog(m: GameMachine, kind: Int) {
    val ds = m.ds
    val gfx = m.gfx
    val mouse = ds.u16(MouseDriver.PRESENT) != 0
    ds.w8(COUNT_ITEMS, if (mouse) 2 else 0)
    gfx.drawMenu(MenuDesc(ds, COUNT_MENU), 2, m.assets)
    ds.w8(COUNT_ITEMS, 4)
    gfx.sprite(m.assets.init[12], 0x5A, 0x51)
    gfx.sprite(m.assets.init[13], 0x5A, 0x5B)
    ds.w16(TEXT_COLOUR, 0)
    val record = SHIP_RECORDS + 14 * kind
    gfx.text(ds.cstr(record), 0x7C, 0x55)
    gfx.text(ds.cstr(COST_TEXT), 0xBE, 0x55)
    gfx.numberLeft(ds.u8(record + SHIP_COST).toLong(), 0xD6, 0x55)
    gfx.text(ds.cstr(TALENTS_TEXT), 0x72, 0x74)
    if (!mouse) gfx.text(ds.cstr(KEYS_TEXT), 0x5A, 0x69)
}

/**
 * `017f:2900(menu)`: without a driver [countKeys]. Else pointer shown (`1D55(1)`); each pass (one per tick) `0644`,
 * `1BE6`; no button -> `12D2` = FFFF; with `12D2` 0 (held) and under 10 ticks since mark 0, nothing; a button ->
 * `12D2` = 0 and `552B`, else `5593` of `03AA`; mark 0; until a pick. `1D8A`. A held button repeats every 10 ticks.
 */
internal suspend fun GameScheduler.countMenu(m: GameMachine, d: MenuDesc): Int {
    val ds = m.ds
    if (ds.u16(MouseDriver.PRESENT) == 0) return countKeys(m, d)
    m.cursor.push(true)
    var r = MENU_NONE
    while (true) {
        m.mouse.poll()
        m.cursor.move(ds.s16(MouseDriver.POS_X), ds.s16(MouseDriver.POS_Y))
        val down = ds.u16(MouseDriver.BUTTONS) != 0
        if (!down) ds.w16(HELD_BUTTON, 0xFFFF)
        if (ds.u16(HELD_BUTTON) != 0 || m.timer.elapsed0() >= 10) {
            r = if (down) {
                ds.w16(HELD_BUTTON, 0)
                hitTest(ds, d)
            } else {
                hotkey(d, m.keyboard.read())
            }
            m.timer.mark0()
        }
        if (r != MENU_NONE) break
        nextTick()
    }
    m.cursor.pop()
    return r
}

/**
 * `017f:2983(menu)`: each pass (one per tick) with `DS:00A2` held and 4 ticks since mark 0: mark 0, bit 8 -> '+' (2),
 * else bit 4 -> '-' (3), `A2 ^= A3` when `A5` is 0. Without a pick, `03AA`: '+', Enter, 0x10, Space -> OK (0); 0
 * nothing; else `5593` (Esc -> FF).
 */
internal suspend fun GameScheduler.countKeys(m: GameMachine, d: MenuDesc): Int {
    val ds = m.ds
    while (true) {
        var r = MENU_NONE
        val held = ds.u8(HELD)
        if (held != 0 && m.timer.elapsed0() >= 4) {
            m.timer.mark0()
            if (held and 8 != 0) r = PLUS else if (held and 4 != 0) r = MINUS
            if (ds.u8(COUNTER) == 0) ds.w8(HELD, ds.u8(HELD) xor ds.u8(LAST))
        }
        if (r == MENU_NONE) {
            r = when (val key = m.keyboard.read()) {
                0x2B, 0x0D, 0x10, 0x20 -> OK
                0 -> MENU_NONE
                else -> hotkey(d, key)
            }
        }
        if (r != MENU_NONE) return r
        nextTick()
    }
}
