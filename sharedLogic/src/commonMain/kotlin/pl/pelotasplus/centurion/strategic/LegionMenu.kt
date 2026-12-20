package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.timing.GameScheduler

/** "What is your command?" and "What type of Legion?" (mode 1); the local list title "Local Legion List". */
private const val COMMAND_MENU = 0x1C0A
private const val TYPE_MENU = 0x1C1C
private const val LOCAL_TITLE = 0x1D58

/** "All legions have been raised", "You cannot command any more\nlegions at this rank". */
private const val ALL_RAISED = 0x1C9C
private const val RANK_CAP = 0x1CBA

/** Legions allowed by rank (u8): 1 2 3 4 6 8 10 12 12. */
private const val LEGION_LIMIT = 0x595E

private const val NO_SLOT = 0xFF

/** `017f:4710`: push(false), `35DB`, `5614(1C0A, 1)`, `3CB0(C080, 1D58)`, pop. */
private suspend fun GameScheduler.menuHead(m: GameMachine) {
    m.cursor.push(false)
    waitRelease(m)
    m.gfx.drawMenu(MenuDesc(m.ds, COMMAND_MENU), 1, m.assets)
    localLegionList(m, m.ds.u8(CURRENT), LOCAL_TITLE)
    m.cursor.pop()
}

/**
 * `017f:4065..4239`, the legion command menu for `DS:C080`. True only after Move (`422B`); Continue / Esc (`41F7`)
 * return false. Every pass ends `585B(1C0A, di, 0)` (`41FF`).
 */
suspend fun GameScheduler.legionMenu(m: GameMachine, hooks: StrategicHooks): Boolean {
    val ds = m.ds
    val s = GameState(ds)
    val d = MenuDesc(ds, COMMAND_MENU)
    val p = ds.u8(CURRENT)
    var exit = false
    var di = 0
    var type = 0
    m.cursor.push(false)
    menuHead(m)
    while (!exit) {
        di = runMenu(m, d, di)
        when (di) {
            0 -> {
                waitRelease(m)
                when {
                    ds.u8(ACTIVE_LEGIONS) == LEGION_SLOTS -> messageBox(m, ds.cstr(ALL_RAISED))
                    ds.u8(LEGION_LIMIT + s.rank) <= ds.u8(ACTIVE_LEGIONS) -> messageBox(m, ds.cstr(RANK_CAP))
                    else -> {
                        type = raiseMenu(m, p, type)
                        restoreListBox(m)
                        menuHead(m)
                    }
                }
            }
            1 -> {
                m.gfx.deactivateMenu(d)
                val k = pickLegion(m, p, 0)
                if (k < LEGION_SLOTS) {
                    strengthen(m, p, k)
                    restoreListBox(m)
                }
                localLegionList(m, p, LOCAL_TITLE)
                m.gfx.activateMenu(d, m.assets)
            }
            2 -> {
                m.gfx.deactivateMenu(d)
                val k = pickLegion(m, p, 0)
                m.gfx.activateMenu(d, m.assets)
                if (k < LEGION_SLOTS) {
                    restoreListBox(m)
                    redrawMap(m, p)
                    moveLegionBox(m, k)
                    m.cursor.show()
                    moveLegion(m, k, hooks)
                    m.cursor.pop()
                    return true
                }
                localLegionList(m, p, LOCAL_TITLE)
            }
            3 -> {
                m.gfx.deactivateMenu(d)
                val k = pickLegion(m, p, 0xFFFF)
                if (k < LEGION_SLOTS) {
                    upgrade(m, k)
                    restoreListBox(m)
                }
                localLegionList(m, p, LOCAL_TITLE)
                m.gfx.activateMenu(d, m.assets)
            }
            4 -> {
                restoreListBox(m)
                showLegionList(m)
                localLegionList(m, p, LOCAL_TITLE)
            }
            5, MENU_ESC -> {
                restoreListBox(m)
                exit = true
            }
        }
        m.gfx.unlightItem(d, di)
    }
    m.cursor.pop()
    return false
}

/**
 * `40EF..4158`: `5614(1C1C, 1)`, then `54C8(1C1C, [bp-8])` until a raise succeeds, None or Esc. Cavalry needs rank 2
 * (`412E`, box `1D9E`), Consular rank 6 (`411E`, box `1DD0`, then the rank-2 test). Each pass `585B(1C1C, pick, 0)`.
 * Returns `[bp-8]`, kept for the next Raise.
 */
private suspend fun GameScheduler.raiseMenu(m: GameMachine, p: Int, current: Int): Int {
    val ds = m.ds
    val rank = GameState(ds).rank
    val d = MenuDesc(ds, TYPE_MENU)
    m.gfx.drawMenu(d, 1, m.assets)
    var pick = current
    var done = false
    while (!done) {
        pick = runMenu(m, d, pick)
        when {
            pick == 2 && rank < 6 -> messageBox(m, ds.cstr(CONSULAR_RANK))
            (pick == 1 || pick == 2) && rank < 2 -> messageBox(m, ds.cstr(CAVALRY_RANK))
            pick in 0..2 -> done = raise(m, p, pick)
            else -> done = true
        }
        m.gfx.unlightItem(d, pick)
    }
    return pick
}

/**
 * `017f:4392(type, p)`: refusals `1E98` (box only) and `1D6A` (box, then the numbers). Else the slot is filled and
 * `4733` shows its box (`480B`) before `44AE` charges; no free slot (`440C`) skips the box but still charges.
 * Then talents and manpower (`44CA..44D8`); true.
 */
suspend fun GameScheduler.raise(m: GameMachine, p: Int, type: Int): Boolean {
    val ds = m.ds
    val s = GameState(ds)
    val refusal = s.raiseRefusal(p, type)
    if (refusal == NO_RECRUITS) {
        messageBox(m, ds.cstr(NO_RECRUITS))
        return false
    }
    val ok = refusal == null
    if (ok) {
        if (s.raiseLegion(p, type, m.rng) != NO_SLOT) messageBox(m, ds.cstr(MESSAGE))
        s.chargeRaise(type)
    } else {
        messageBox(m, ds.cstr(refusal))
    }
    showTalents(m)
    showManpower(m, s.manpower(p))
    return ok
}

/** `017f:453B(k, p)`: full -> box `1E74` only (`4594 -> 4708`); else reinforce, talents and manpower (`46F7..4705`). */
suspend fun GameScheduler.strengthen(m: GameMachine, p: Int, k: Int) {
    val s = GameState(m.ds)
    if (!s.strengthenLegion(p, k)) {
        messageBox(m, m.ds.cstr(FULL_STRENGTH))
        return
    }
    showTalents(m)
    showManpower(m, s.manpower(p))
}

/** `017f:3F97(k)`: the upgrade's box, then talents (`4057`). */
suspend fun GameScheduler.upgrade(m: GameMachine, k: Int) {
    messageBox(m, GameState(m.ds).upgradeLegion(k))
    showTalents(m)
}

/** `017f:382A` stub until Task 7: the exit `494A([bp-4] = FF)` only. */
suspend fun GameScheduler.moveLegion(m: GameMachine, k: Int, hooks: StrategicHooks) {
    m.cursor.push(false)
    redrawMap(m, 0xFF)
    m.cursor.pop()
}
