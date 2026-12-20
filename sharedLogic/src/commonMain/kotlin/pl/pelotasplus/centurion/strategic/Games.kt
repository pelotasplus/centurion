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
