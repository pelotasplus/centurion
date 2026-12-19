package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.timing.GameScheduler

/** Why MAIN's loop left (`09AE`): Quit chosen, the loss box (`098A`) or Victory (`099E`). */
enum class MapOutcome { Quit, Fallen, Victory }

private const val END_TURN_RECT = 0x3C42
private const val DATE_RECT = 0x3C4A
private const val KEY = 0xC07F
private const val CURRENT = 0xC080
private const val REALLY_QUIT = 0x0172
private const val FALLEN = 0x017F

/** MAIN `017f:07D0..07E9`: `DS:9AFA = DI` (0), clear in colour 0, `494A(0)`, `1CCE` show pointer. */
suspend fun GameScheduler.showMap(m: GameMachine) {
    m.ds.w16(0x9AFA, 0)
    m.gfx.fill(0, 0, 319, 199)
    redrawMap(m, 0)
    m.cursor.show()
}

/**
 * MAIN `017f:07EF..09A7`: one `359B` per pass, routed to [hooks]; after every event (Quit included, one exit
 * flag in DI) the loss box `59D4(DS:017F)` when no province is Rome's, `35DB`, and Victory when rank is 8.
 * All of those run; the outcome is Victory over Fallen over Quit.
 */
suspend fun GameScheduler.strategicLoop(m: GameMachine, hooks: StrategicHooks): MapOutcome {
    val ds = m.ds
    val state = GameState(ds)
    while (true) {
        val event = waitInput(m)
        val quit = if (event == MapEvent.Key) key(m, hooks) else click(m, hooks, event)
        var fallen = false
        if (!state.anyProvinceOwned()) {
            messageBox(m, ds.cstr(FALLEN))
            fallen = true
        }
        waitRelease(m)
        if (state.rank == 8) {
            with(hooks) { victory(m) }
            return MapOutcome.Victory
        }
        if (fallen) return MapOutcome.Fallen
        if (quit) return MapOutcome.Quit
    }
}

/** `07FC..0919`; true when the control menu confirmed Quit. */
private suspend fun GameScheduler.click(m: GameMachine, hooks: StrategicHooks, event: MapEvent): Boolean {
    val ds = m.ds
    val x = ds.s16(MouseDriver.POS_X)
    val y = ds.s16(MouseDriver.POS_Y)
    if (inRect(ds, END_TURN_RECT, x, y)) {
        with(hooks) { endTurn(m) }
        return false
    }
    if (inRect(ds, DATE_RECT, x, y)) return dateClick(m, hooks)
    val loc = locationClick(m, x, y)
    val state = GameState(ds)
    when {
        loc < GameState.PROVINCE_COUNT && state.provinceStatus(loc) == 0 -> nameBox(m, loc)
        loc < GameState.PROVINCE_COUNT -> {
            ds.w8(CURRENT, loc)
            if (event == MapEvent.Left) {
                m.music.stop()
                with(hooks) { if (loc == 0) italia(m) else province(m, loc) }
            } else {
                with(hooks) { localLegions(m, loc) }
            }
        }
        loc == 0xFF -> {}
        else -> {
            // 0892..08B5: the last active fleet there.
            val slot = (0 until 6).lastOrNull { state.fleetLoc(it) == loc && state.fleetActive(it) }
            when {
                slot == null -> nameBox(m, loc)
                event == MapEvent.Right -> with(hooks) { localLegions(m, loc) }
                slot >= 3 -> nameBox(m, loc)
                else -> with(hooks) { fleet(m, loc, slot) }
            }
        }
    }
    return false
}

/** `091B..096B`: `toupper(C07F)`; 'Q' first, anything above it ignored. True when Quit is chosen. */
private suspend fun GameScheduler.key(m: GameMachine, hooks: StrategicHooks): Boolean {
    val c = m.ds.u8(KEY).let { if (it in 0x61..0x7A) it - 0x20 else it }
    with(hooks) {
        when (c) {
            'Q'.code -> return yesNo(m, m.ds.cstr(REALLY_QUIT))
            0x1B -> return dateClick(m, hooks)
            'E'.code -> endTurn(m)
            'F'.code -> fleetList(m)
            'L'.code -> legionList(m)
            'M'.code -> redrawMap(m, 0xFF)
            'P'.code -> provinceList(m)
        }
    }
    return false
}

/** `0828..0836`, the date panel or Esc: `5D20`, `1A8B`, `494A(0xFF)`. */
private suspend fun GameScheduler.dateClick(m: GameMachine, hooks: StrategicHooks): Boolean {
    m.music.stop()
    val quit = controlMenu(m, hooks)
    redrawMap(m, 0xFF)
    return quit
}

/** `017f:8238`: signed, inclusive. */
private fun inRect(ds: DsImage, at: Int, x: Int, y: Int) =
    x >= ds.s16(at) && y >= ds.s16(at + 2) && x <= ds.s16(at + 4) && y <= ds.s16(at + 6)
