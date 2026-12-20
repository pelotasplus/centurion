package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr

private const val COLOUR = 0x9AFA
private const val TEXT = 0x9B69
private const val GROUND = 0x6344
private const val BUFFER = 0xAC60

/** "ROME", province names. */
private const val ROME = 0x5A42
private const val PLACE_NAMES = 0x5222

/** `3512`: "Rank: ", rank names, "\nTalents: ". */
private const val RANK = 0x1692
private const val RANK_NAMES = 0x5972
private const val TALENTS = 0x1699

/** `6F0C`: "The people are ", mood words, "Status: ", status names, "\nTribute: ", "\nManpower: ", "\nCourage: ", courage words. */
private const val PEOPLE = 0x59CC
private const val MOOD_NAMES = 0x5734
private const val STATUS = 0x584F
private const val STATUS_NAMES = 0x57B2
private const val TRIBUTE = 0x5858
private const val MANPOWER = 0x5863
private const val COURAGE = 0x586F
private const val COURAGE_NAMES = 0x7486

/** Difficulty bytes, level names, "Fine Tuning" pointer, " level". */
private const val LEVELS = 0x048E
private const val LEVEL_NAMES = 0x0484
private const val FINE_TUNING = 0x048C
private const val LEVEL = 0x587A

/** `017f:7411`: Italia's city screen, drawn in the back buffer and copied to the screen. */
fun italiaScreen(m: GameMachine) {
    banner(m, 0)
    ground(m)
    bannerEdge(m)
    name(m, m.ds.cstr(ROME))
    finish(m, 0)
}

/** `017f:6CB8` before its loop: province [p]'s city screen (no second `71BB`). */
fun provinceScreen(m: GameMachine, p: Int) {
    banner(m, p)
    ground(m)
    name(m, m.ds.ptrStr(PLACE_NAMES, p))
    finish(m, p)
}

private fun ground(m: GameMachine) {
    m.ds.w16(COLOUR, m.ds.u16(GROUND))
    m.gfx.fill(0, 0x41, 0x13F, 0xC7)
}

private fun name(m: GameMachine, s: String) {
    m.ds.w16(TEXT, 0)
    m.gfx.textCentred(s, 0xA0, 0x41)
}

private fun finish(m: GameMachine, p: Int) {
    rankTalents(m)
    provinceStats(m, p)
    m.gfx.targetScreen()
    m.gfx.copyBack(0, 0, 319, 199)
}

/** `017f:3512`: the carved frame at (164,79), "Rank: <rank>\nTalents: <treasury>" at (171,156). */
fun rankTalents(m: GameMachine) {
    val ds = m.ds
    m.gfx.carvedFrame(0xA4, 0x4F, m.assets.mmenu)
    ds.w16(TEXT, 0)
    val s = GameState(ds)
    val text = ds.cstr(RANK) + ds.ptrStr(RANK_NAMES, s.rank) + ds.cstr(TALENTS) + s.treasury
    ds.strcpy(BUFFER, text)
    m.gfx.text(text, 0xAB, 0x9C)
}

/** `017f:6F0C`: mood line, state block, mood sprite, difficulty line. */
fun provinceStats(m: GameMachine, p: Int) {
    val ds = m.ds
    val gfx = m.gfx
    val mood = GameState(ds).mood(p)
    val people = ds.cstr(PEOPLE) + ds.ptrStr(MOOD_NAMES, mood)
    ds.strcpy(BUFFER, people)
    ds.w16(TEXT, 0)
    gfx.textCentred(people, 0xEF, 0x56)
    val state = stateText(GameState(ds), p)
    ds.strcpy(BUFFER, state)
    gfx.text(state, 0xAB, 0x6A)
    gfx.sprite(m.assets.init2[mood], 0x118, 0x83)
    val level = levelText(ds)
    ds.strcpy(BUFFER, level)
    gfx.textCentred(level, 0xEF, 0xB4)
}

/** `6F51..7004`: courage index u8 / 25, unclamped (Q-PANEL-02). */
fun stateText(gs: GameState, p: Int): String {
    val ds = gs.ds
    return ds.cstr(STATUS) + ds.ptrStr(STATUS_NAMES, gs.provinceStatus(p)) +
        ds.cstr(TRIBUTE) + gs.lastTax(p) +
        ds.cstr(MANPOWER) + gs.manpower(p) +
        ds.cstr(COURAGE) + ds.ptrStr(COURAGE_NAMES, gs.courage(p) / 25)
}

/** `702A..7071`: `0484[048E]`; any of `048F..0491` differing -> strcpy `[048C]`; + " level". */
fun levelText(ds: DsImage): String {
    var s = ds.ptrStr(LEVEL_NAMES, ds.u8(LEVELS))
    for (k in 1..3) if (ds.u8(LEVELS + k) != ds.u8(LEVELS)) s = ds.cstr(ds.u16(FINE_TUNING))
    return s + ds.cstr(LEVEL)
}
