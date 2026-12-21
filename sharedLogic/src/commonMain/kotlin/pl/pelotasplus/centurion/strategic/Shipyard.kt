package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.timing.GameScheduler

/** `2A32`: label pointers of `11DC` items 0..2 (step 12) and " ships". */
private const val SHIP_LABELS = 0x116A
private const val SHIPS_SUFFIX = 0x1162

private const val CONTINUE = 3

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

/** `017f:26D0(f, kind, old)`, the count dialog: Task 13. */
suspend fun GameScheduler.shipCount(m: GameMachine, f: Int, kind: Int, old: Int) {}
