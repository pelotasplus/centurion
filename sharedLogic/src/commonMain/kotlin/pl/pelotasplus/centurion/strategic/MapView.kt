package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.timing.GameScheduler
import kotlin.math.abs

private const val ANCHORS = 0x1AB8
private const val SEEDS = 0x3C52
private const val END_TURN_RECT = 0x3C42
private const val DATE_RECT = 0x3C4A
private const val DATE_TEXT = 0xAC60

/** Location anchor `DS:1AB8 + 4·loc` (x, y words). */
fun anchor(ds: DsImage, loc: Int): Pair<Int, Int> = ds.s16(ANCHORS + 4 * loc) to ds.s16(ANCHORS + 4 * loc + 2)

/**
 * `017f:494A`: redraw the strategic map into the back buffer and copy it to the screen. [loc] != 0xFF warps the
 * game pointer to its anchor (Q-INPUT-01). Outline alloc `22CC` never fails (Q-MAP-04); song 1 restarts on every
 * call (Q-MAP-03). Never waits a tick.
 */
@Suppress("RedundantSuspendModifier")
suspend fun GameScheduler.redrawMap(m: GameMachine, loc: Int) {
    val ds = m.ds
    val gfx = m.gfx
    val state = GameState(ds)
    val init = m.assets.init
    m.cursor.push(false)
    if (ds.u16(0x0254) == 0) m.pictures.ensure(0)
    m.mouse.setRangeX(0, 0x137)
    m.mouse.setRangeY(0, 0xB9)
    if (loc and 0xFF != 0xFF) anchor(ds, loc and 0xFF).let { (x, y) -> m.mouse.setPosition(x, y) }
    gfx.targetBack()
    gfx.sprite(m.pictures.map, 0, 0)
    for (p in 0 until GameState.PROVINCE_COUNT) {
        if (state.provinceStatus(p) != 0) gfx.floodFill(ds.s16(SEEDS + 4 * p), ds.s16(SEEDS + 4 * p + 2), 9)
    }
    datePanel(m, state.turn)
    endTurnPanel(m)
    // 2AF8: slots 0..2 DS:C0F0, 3..5 DS:C0F4.
    for (k in 0 until 6) if (state.fleetActive(k)) sprite(m, init[if (k < 3) 6 else 8], state.fleetLoc(k))
    // 423A: land DS:C108, sea DS:C10A.
    for (i in 0 until 12) if (state.legionActive(i)) {
        val l = state.legionLoc(i)
        sprite(m, init[if (l < GameState.PROVINCE_COUNT) 2 else 4], l)
    }
    // 53BC: land DS:C110, sea DS:C0F4.
    for (a in 0 until 11) if (state.armyActive(a)) {
        val l = state.armyLoc(a)
        sprite(m, init[if (l < GameState.PROVINCE_COUNT) 5 else 8], l)
    }
    gfx.targetScreen()
    gfx.copyBack(0, 0, 319, 199)
    m.music.play(1)
    m.cursor.pop()
}

private fun sprite(m: GameMachine, p: Picture, loc: Int) =
    anchor(m.ds, loc).let { (x, y) -> m.gfx.sprite(p, x, y) }

/** `4A24`: itoa(|275 − turn|) + " BC" (`DS:3CBE`) if 275 − turn > 0 else " AD" (`DS:3CC2`) into `DS:AC60` (Q-TURN-05). */
private fun datePanel(m: GameMachine, turn: Int) {
    val ds = m.ds
    val (x1, y1, x2, y2) = rect(ds, DATE_RECT)
    val years = (0x113 - turn).toShort().toInt()
    val s = abs(years).toString() + ds.cstr(if (years > 0) 0x3CBE else 0x3CC2)
    s.forEachIndexed { i, c -> ds.w8(DATE_TEXT + i, c.code) }
    ds.w8(DATE_TEXT + s.length, 0)
    m.gfx.bevel(x1, y1, x2, y2, ds.u16(0x6346))
    ds.w16(0x9B69, 0x0F)
    m.gfx.textCentred(s, (x1 + x2) / 2, y1 + 4)
}

/** `4AA6`: "End Turn" (`DS:3CC6`) in the `DS:3C42` bevel. */
private fun endTurnPanel(m: GameMachine) {
    val ds = m.ds
    val (x1, y1, x2, y2) = rect(ds, END_TURN_RECT)
    m.gfx.bevel(x1, y1, x2, y2, ds.u16(0x6346))
    ds.w16(0x9B69, 0x0F)
    m.gfx.text(ds.cstr(0x3CC6), x1 + 5, y1 + 4)
}

private fun rect(ds: DsImage, at: Int) = List(4) { ds.s16(at + 2 * it) }
