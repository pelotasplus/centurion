package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.timing.GameScheduler

/** Italia's and a province's command menus (mode 1). */
private const val ITALIA_MENU = 0x5A30
private const val PROVINCE_MENU = 0x5790

/** Pointer to the province menu's items; Build Fleet's disabled byte is at `[579A] + 0x33` (`DS:576F`). */
private const val PROVINCE_ITEMS = 0x579A
private const val BUILD_FLEET_DISABLED = 0x33

/**
 * `017f:7366`: `1D55(0)`, `35DB`, `7411`; then `5614(5A30, 1)` and `54C8` every pass. Legions (`4065`) leaves on
 * true; Games redraws the screen (`7380`) on true; Esc or Continue leaves. Exit: `494A(0)`, `1D8A`.
 */
suspend fun GameScheduler.italiaPanel(m: GameMachine, hooks: StrategicHooks) {
    val d = MenuDesc(m.ds, ITALIA_MENU)
    m.cursor.push(false)
    waitRelease(m)
    var cur = 0
    italiaScreen(m)
    var exit = false
    while (!exit) {
        m.gfx.drawMenu(d, 1, m.assets)
        cur = runMenu(m, d, cur)
        with(hooks) {
            when (cur) {
                MENU_ESC, 6 -> exit = true
                0 -> exit = legionCommand(m)
                1 -> tribute(m, 0)
                2 -> if (italiaGames(m)) italiaScreen(m)
                3 -> buildFleet(m, 0)
                4 -> tributePolicy(m)
                5 -> showProvinceList(m)
            }
        }
    }
    redrawMap(m, 0)
    m.cursor.pop()
}

/**
 * `017f:6CB8(p)`: `35DB`, `1D55(0)`, the city screen; `[bp-8]` (legion seen, Q-PANEL-06) is cleared once at
 * `6CE2`. On redraw `6D38..6D54`: Build Fleet's disabled byte = coast 0xFF ? 0xFF : 0, `5614(5790, 1)`.
 * Exit (`6EFB`): `494A(p)`, `1D8A`.
 */
suspend fun GameScheduler.provincePanel(m: GameMachine, p: Int, hooks: StrategicHooks) {
    val ds = m.ds
    val d = MenuDesc(ds, PROVINCE_MENU)
    waitRelease(m)
    m.cursor.push(false)
    var cur = 0
    provinceScreen(m, p)
    var redraw = true
    var legionSeen = false
    var exit = false
    while (!exit) {
        if (redraw) {
            ds.w8(ds.u16(PROVINCE_ITEMS) + BUILD_FLEET_DISABLED, if (GameState(ds).coast(p) == 0xFF) 0xFF else 0)
            m.gfx.drawMenu(d, 1, m.assets)
            redraw = false
        }
        cur = runMenu(m, d, cur)
        with(hooks) {
            when (cur) {
                MENU_ESC, 6 -> exit = true
                0 -> {
                    exit = legionCommand(m)
                    redraw = true
                }
                1 -> legionSeen = plunder(m, p, legionSeen)
                2 -> {
                    tribute(m, p)
                    redraw = true
                }
                3 -> {
                    holdGames(m, p)
                    redraw = true
                }
                4 -> {
                    buildFleet(m, p)
                    redraw = true
                }
                5 -> {
                    showProvinceList(m)
                    m.gfx.unlightItem(d, 5)
                }
            }
        }
    }
    redrawMap(m, p)
    m.cursor.pop()
}

/** "Are you sure?", "You must have a legion\nthere to plunder". */
private const val SURE = 0x57BE
private const val NO_LEGION = 0x57CC

/** Plunder's menu item. */
private const val PLUNDER_ITEM = 1

/** Legion slots `DS:1918..1A08`. */
private const val LEGION_SLOTS = 12

/**
 * `017f:6DB2..6EC1`: the first legion with type != 0xFF and loc == [p] (`1925..1A15` step 0x14, loc `[si-1]`).
 * None: `59D4(57CC)` only while [legionSeen] (`[bp-8]`, Q-PANEL-06) is false. Found: `55FF`, `5C20(57BE)`; yes ->
 * `59D4(`[plunderEffect]`)`, `3512`, `6F0C(p)`; `55EA`; `[bp-8]` = FFFF (`6EA1`). Last `585B(5790, 1, 0)`.
 * Returns the new `[bp-8]`.
 */
suspend fun GameScheduler.plunder(m: GameMachine, p: Int, legionSeen: Boolean): Boolean {
    val s = GameState(m.ds)
    val d = MenuDesc(m.ds, PROVINCE_MENU)
    var seen = legionSeen
    if ((0 until LEGION_SLOTS).any { s.legionActive(it) && s.legionLoc(it) == p }) {
        m.gfx.deactivateMenu(d)
        if (yesNo(m, m.ds.cstr(SURE))) {
            messageBox(m, s.plunderEffect(p))
            rankTalents(m)
            provinceStats(m, p)
        }
        m.gfx.activateMenu(d, m.assets)
        seen = true
    } else if (!seen) {
        messageBox(m, m.ds.cstr(NO_LEGION))
    }
    m.gfx.unlightItem(d, PLUNDER_ITEM)
    return seen
}

// Stubs until Tasks 11-12 land.

/** `3342(p)` (T11). */
@Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
private suspend fun GameScheduler.holdGames(m: GameMachine, p: Int) {}

/** `3457` (T12): true when the screen must be redrawn. */
@Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
private suspend fun GameScheduler.italiaGames(m: GameMachine): Boolean = false
