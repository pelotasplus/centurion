package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.timing.GameScheduler

/** "Provincal Games": Bestiarii, Gladiator Show, Racing Chariots, Extravaganza, Continue. */
private const val GAMES_MENU = 0x15B0

/** u8 costs 15, 30, 40, 50. */
private const val COSTS = 0x15D4

/** Pointers to "You don't have enough Talents\nfor such a spectacle" and "The Roman governor stages a spectacle...". */
private const val TOO_POOR = 0x15D8
private const val STAGED = 0x15DA

/**
 * `017f:3342(p)`: `15D4[0]` > treasury -> `59D4([15D8])`. Else `5614(15B0, 1)`, `54C8`; > 3 returns; `585B(15B0, di, 0)`;
 * an unaffordable pick -> `59D4([15D8])` (Q-PANEL-05). Else `33E7` treasury -= cost, `59D4([15DA])`, then
 * [spectacle], `3512`, `6F0C(p)`. The `3375` loop runs once (`[bp-2]` = FFFF at `33D7`).
 */
suspend fun GameScheduler.holdGames(m: GameMachine, p: Int) {
    val ds = m.ds
    val s = GameState(ds)
    if (ds.u8(COSTS) > s.treasury) return messageBox(m, ds.cstr(ds.u16(TOO_POOR)))
    val d = MenuDesc(ds, GAMES_MENU)
    m.gfx.drawMenu(d, 1, m.assets)
    val kind = runMenu(m, d, 0)
    if (kind > 3) return
    m.gfx.unlightItem(d, kind)
    val cost = ds.u8(COSTS + kind)
    if (cost > s.treasury) return messageBox(m, ds.cstr(ds.u16(TOO_POOR)))
    s.treasury -= cost
    messageBox(m, ds.cstr(ds.u16(STAGED)))
    s.spectacle(p, kind)
    rankTalents(m)
    provinceStats(m, p)
}

/** "What Kind of Games?": Racing Chariots, Gladiator Show, Continue. */
private const val ITALIA_GAMES_MENU = 0x15C2
private const val RACE = 0
private const val SHOW = 1

/** Turn of the last show and of the last race (u16); the amphitheatre is [AMPHITHEATRE]. */
private const val LAST_SHOW = 0x154C
private const val LAST_RACE = 0x154E

/** u16 treasury floors of the race (`jb`) and the amphitheatre (`jnb`). */
private const val RACE_COST = 5
private const val AMPHITHEATRE_COST = 0x32

/**
 * Strings: "Only One Race Per Turn", "You cannot afford to\nenter a chariot race.", "You need an amphitheatre\nand
 * cannot afford one.", "You need an amphitheatre.\nSpend 50 Talents?", "Only One Show Per Turn".
 */
private const val RACE_DONE = 0x15DC
private const val RACE_POOR = 0x15F3
private const val AMPH_POOR = 0x161E
private const val AMPH_BUY = 0x164E
private const val SHOW_DONE = 0x167A

/**
 * `017f:3457`: `1D55(0)`, `5614(15C2, 1)`, `54C8(15C2, 0)`. Race: `154E` == turn -> `59D4(15DC)`; treasury < 5 ->
 * `59D4(15F3)`; else `1E21` + `B0AA`. Show: no amphitheatre -> treasury < 50 `59D4(161E)`, else `55FF`, `5C20(164E)`:
 * yes buys it ([buyAmphitheatre]) and runs the show, no `55EA`; amphitheatre and `154C` == turn -> `59D4(167A)`;
 * else `1E21` + `B0B6`. Nothing ran -> `585B(15C2, di, 0)`. `1D8A`; true (si = FFFF, `34F8`) when one ran.
 */
suspend fun GameScheduler.italiaGames(m: GameMachine, hooks: StrategicHooks): Boolean {
    val ds = m.ds
    val s = GameState(ds)
    m.cursor.push(false)
    val d = MenuDesc(ds, ITALIA_GAMES_MENU)
    m.gfx.drawMenu(d, 1, m.assets)
    val di = runMenu(m, d, 0)
    var ran = false
    with(hooks) {
        when (di) {
            RACE -> when {
                ds.u16(LAST_RACE) == s.turn -> messageBox(m, ds.cstr(RACE_DONE))
                s.treasury < RACE_COST -> messageBox(m, ds.cstr(RACE_POOR))
                else -> { race(m); ran = true }
            }
            SHOW -> when {
                ds.u16(AMPHITHEATRE) == 0 -> if (s.treasury < AMPHITHEATRE_COST) {
                    messageBox(m, ds.cstr(AMPH_POOR))
                } else {
                    m.gfx.deactivateMenu(d)
                    if (yesNo(m, ds.cstr(AMPH_BUY))) {
                        s.buyAmphitheatre()
                        gladiatorShow(m)
                        ran = true
                    } else {
                        m.gfx.activateMenu(d, m.assets)
                    }
                }
                ds.u16(LAST_SHOW) == s.turn -> messageBox(m, ds.cstr(SHOW_DONE))
                else -> { gladiatorShow(m); ran = true }
            }
        }
    }
    if (!ran) m.gfx.unlightItem(d, di)
    m.cursor.pop()
    return ran
}
