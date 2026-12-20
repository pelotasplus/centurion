package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.timing.GameScheduler

/** "What level of tribute?" / "What tribute policy?": items 0..4 the rates, 5 Continue. */
private const val TRIBUTE_MENU = 0x6054
private const val POLICY_MENU = 0x60AE
private const val RATES = 5
private const val TEXT = 0x9B69

/** `017f:7CE0(p)`: `35DB`, `1D55(0)`, `5614(6054, 1)`; with a mouse the rate lit; `54C8`; r < 5 -> +0x16 = r. */
suspend fun GameScheduler.tribute(m: GameMachine, p: Int) {
    val s = GameState(m.ds)
    val d = MenuDesc(m.ds, TRIBUTE_MENU)
    val rate = s.tributeRate(p)
    waitRelease(m)
    m.cursor.push(false)
    m.gfx.drawMenu(d, 1, m.assets)
    if (m.ds.u16(MouseDriver.PRESENT) != 0) m.gfx.lightItem(d, rate)
    val r = runMenu(m, d, rate)
    if (r < RATES) s.setTributeRate(p, r)
    m.cursor.pop()
}

/** `017f:7D42`: as [tribute] on `60AE` with `5FC0` lit (`9B69` = 0 after `5614`); r < 5 -> [applyPolicy]. */
suspend fun GameScheduler.tributePolicy(m: GameMachine) {
    val d = MenuDesc(m.ds, POLICY_MENU)
    val pol = m.ds.u8(GameState.TRIBUTE_POLICY)
    waitRelease(m)
    m.cursor.push(false)
    m.gfx.drawMenu(d, 1, m.assets)
    m.ds.w16(TEXT, 0)
    if (m.ds.u16(MouseDriver.PRESENT) != 0) m.gfx.lightItem(d, pol)
    val r = runMenu(m, d, pol)
    if (r < RATES) GameState(m.ds).applyPolicy(r)
    m.cursor.pop()
}

/** `7D88..7DA2`: `5FC0` = r and every province with status != 0 gets +0x16 = r. */
fun GameState.applyPolicy(r: Int) {
    ds.w8(GameState.TRIBUTE_POLICY, r)
    for (p in 0 until GameState.PROVINCE_COUNT) if (provinceStatus(p) != 0) setTributeRate(p, r)
}
