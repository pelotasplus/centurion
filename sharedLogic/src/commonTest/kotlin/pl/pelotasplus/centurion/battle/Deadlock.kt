package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY

/**
 * Units that block each other for good: two runaways meet head-on (1 Roman, 4 enemy), a cohort (2) and the
 * general (3) wait behind the Roman one. Enemy 5 stands far off and never attacks.
 */
internal fun BattleSim.plantDeadlock() {
    for (i in 1 until ds.battleUnitCount()) remove(i)
    ds.w16(BATTLE_COUNT, 6)
    ds.w8(ROMAN_GENERAL, 3)
    ds.w8(BATTLE_ENEMY + 9, 200) // so disciplined that no unit leaves the line
    plantUnit(1, side = 0, INF, men = 300, x = 20, y = 10, STATE_PANICKED)
    plantUnit(2, side = 0, INF, men = 200, x = 20, y = 8, STATE_ORDERS)
    plantUnit(3, side = 0, GEN, men = 5, x = 20, y = 6, STATE_ORDERS)
    plantUnit(4, side = 1, INF, men = 400, x = 20, y = 12, STATE_PANICKED)
    plantUnit(5, side = 1, INF, men = 500, x = 30, y = 30, STATE_ORDERS)
    flee(1)
    flee(4)
}

private fun BattleSim.plantUnit(i: Int, side: Int, type: Int, men: Int, x: Int, y: Int, state: Int) {
    val p = ds.unitAddr(i)
    for (k in 0 until UNIT_SIZE) ds.w8(p + k, 0)
    ds.w16(p + U_MEN, men)
    ds.w8(p + U_X, x)
    ds.w8(p + U_Y, y)
    for (k in 0 until 3) ds.w8(p + U_ORDER1 + k, 0x80)
    ds.w8(p + U_TYPE, type)
    ds.w8(p + U_SIDE, side)
    ds.w8(p + U_MORALE, 60)
    ds.w8(p + U_STATE, state)
    ds.w8(p + U_FACING, if (side == 0) 1 else 3)
    place(i)
}

internal fun DsImage.romanStates() = (1..3).map { unitState(it) }
