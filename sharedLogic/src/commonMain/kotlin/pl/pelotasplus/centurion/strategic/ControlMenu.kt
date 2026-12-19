package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.timing.GameScheduler

private const val CONTROL = 0x05A6
private const val DIFFICULTY = 0x05B8
private const val FINE_TUNING = 0x05CA
private const val AREA = 0x05DC
private const val LEVELS = 0x048E
private const val LEVEL_NAMES = 0x0484
private const val AREA_TITLE = 0xA64C
private const val BUFFER = 0xAC60

/**
 * `017f:1A8B`, the Game Control Menu: pointer pushed hidden, the screen saved to the back buffer, `DS:05A6` drawn
 * (mode 2), the pointer shown with a mouse, `54C8(05A6, 0)`. True when Quit is confirmed. The menu stays on screen
 * for the caller's redraw (About restores its rect first).
 */
suspend fun GameScheduler.controlMenu(m: GameMachine, hooks: StrategicHooks): Boolean {
    val ds = m.ds
    val gfx = m.gfx
    val d = MenuDesc(ds, CONTROL)
    var quit = false
    m.cursor.push(false)
    gfx.saveToBack(0, 0, 319, 199)
    gfx.drawMenu(d, 2, m.assets)
    if (ds.u16(MouseDriver.PRESENT) != 0) m.cursor.show()
    when (runMenu(m, d, 0)) {
        0 -> with(hooks) { save(m) }
        1 -> with(hooks) { load(m) }
        2 -> newGame(m)
        3 -> {
            gfx.copyBack(d.x1, d.y1, d.x2, d.y2)
            val text = ds.cstr(0x05EE) + ds.cstr(0x046E)
            putString(ds, BUFFER, text)
            messageBox(m, text)
        }
        4 -> difficultyMenu(m)
        5 -> quit = yesNo(m, ds.cstr(0x0672))
    }
    m.cursor.pop()
    return quit
}

/** `017f:752E`: NEWGAME.LZW copied into `DS:AC60` and scattered (`75E8`); no question, no redraw. */
private fun newGame(m: GameMachine) {
    val bytes = m.strategic.newGame
    bytes.copyInto(m.ds.bytes, BUFFER)
    SaveChunks.scatter(m.ds, bytes)
}

/**
 * `017f:1B32` (inline in `1A8B`): `DS:05B8`, the current level lit (`048E`, or Fine Tuning when the four bytes
 * differ). 0..3 (and any other pick, `1B81`) set all four and leave; Fine Tuning `19BC`, then redraw and relight; Continue / Esc leave.
 */
private suspend fun GameScheduler.difficultyMenu(m: GameMachine) {
    val d = MenuDesc(m.ds, DIFFICULTY)
    var di = drawDifficulty(m, d)
    while (true) {
        m.gfx.lightItem(d, di)
        di = runMenu(m, d, di)
        when (di) {
            4 -> {
                fineTuning(m)
                di = drawDifficulty(m, d)
            }
            5, MENU_ESC -> return
            else -> {
                for (k in 0 until 4) m.ds.w8(LEVELS + k, di)
                return
            }
        }
    }
}

/** `1B32..1B54`: draw `05B8`; the item to light. */
private fun drawDifficulty(m: GameMachine, d: MenuDesc): Int {
    m.gfx.drawMenu(d, 2, m.assets)
    val ds = m.ds
    return if ((1 until 4).all { ds.u8(LEVELS + it) == ds.u8(LEVELS) }) ds.u8(LEVELS) else 4
}

/**
 * `017f:19BC`: `DS:05CA` with each area's level (`1A5E`) until Continue / Esc. An area titles `DS:05DC` with its
 * label + `DS:0426` (`A64C`), lights its level and a pick 0..3 sets that area's byte.
 */
private suspend fun GameScheduler.fineTuning(m: GameMachine) {
    val ds = m.ds
    val gfx = m.gfx
    val d = MenuDesc(ds, FINE_TUNING)
    val area = MenuDesc(ds, AREA)
    var di = 0
    while (true) {
        gfx.drawMenu(d, 2, m.assets)
        levels(m)
        di = runMenu(m, d, di)
        if (di == 4 || di == MENU_ESC) return
        putString(ds, AREA_TITLE, d.label(di) + ds.cstr(0x0426))
        gfx.drawMenu(area, 2, m.assets)
        val si = ds.u8(LEVELS + di)
        gfx.lightItem(area, si)
        val pick = runMenu(m, area, si)
        if (pick < 4) ds.w8(LEVELS + di, pick)
    }
}

/** `017f:1A5E`: `DS:0484[048E + k]` in 0x0F at (0xC3, 0x66 + 10k). */
private fun levels(m: GameMachine) {
    val ds = m.ds
    ds.w16(0x9B69, 0x0F)
    for (k in 0 until 4) m.gfx.text(ds.cstr(ds.u16(LEVEL_NAMES + 2 * ds.u8(LEVELS + k))), 0xC3, 0x66 + 10 * k)
}

/** C strcpy into `DS:at`. */
private fun putString(ds: DsImage, at: Int, s: String) {
    s.forEachIndexed { i, c -> ds.w8(at + i, c.code) }
    ds.w8(at + s.length, 0)
}
