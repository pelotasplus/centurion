package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.boot.CREDITS
import pl.pelotasplus.centurion.boot.creditsPage
import pl.pelotasplus.centurion.boot.creditsPoll
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.text.TextLayout
import pl.pelotasplus.centurion.timing.GameScheduler

/** Career dwords: enemy soldiers slain, legionnaires killed, enemy ships sunk, own ships sunk; then tribute, bets, plunder. */
private const val SLAIN = 0xC082
private const val KILLED = 0xC086
private const val SHIPS_SUNK = 0xC08A
private const val SHIPS_LOST = 0xC08E
private const val BETS = 0xC096
private const val PLUNDER = 0xC09A

/** Career words after [BATTLES_WON]: fleet battles, fleet battles won, [GAMES_HELD], races, races won, alliances. */
private const val FLEET_BATTLES = 0xC0FC
private const val FLEET_WON = 0xC0FE
private const val RACES = 0xC102
private const val RACES_WON = 0xC104
private const val ALLIANCES = 0xC106

/** Pointer to "The known world lies at your feet. …" (`DS:8BD8`). */
private const val KNOWN_WORLD = 0x8CCE

/** End credits: 18 pages, then the ides page (`6AB6`). */
private const val END_PAGES = 18
private const val IDES = CREDITS + 4 * END_PAGES

/** The signed word at [at] (`cwd`). */
private fun DsImage.cwd(at: Int) = u16(at).toShort().toLong()

/** The u32 at [at] as `ltoa` (radix 10) prints it: signed. */
private fun DsImage.dword(at: Int) = ((u16(at + 2).toLong() shl 16) or u16(at).toLong()).toInt().toLong()

/** `ov4:DF74`'s text in `AC60`: the career record (`8CD0..8E98` joined with the numbers). */
fun careerText(ds: DsImage): String = buildString {
    fun s(at: Int) = append(ds.cstr(at))
    fun n(v: Long) = append(v)
    s(0x8CD0)
    val alliances = ds.u16(ALLIANCES)
    if (alliances != 0) {
        s(0x8D03); n(ds.cwd(ALLIANCES)); s(0x8D1C)
        if (alliances != 1) s(0x8D26)
        s(0x8D28)
    }
    val won = ds.cwd(BATTLES_WON)
    s(0x8D2B); n(won); s(0x8D30); n(ds.cwd(BATTLES_FOUGHT) - won)
    s(0x8D43); n(ds.dword(KILLED)); s(0x8D57); n(ds.dword(SLAIN)); s(0x8D76)
    val fleet = ds.u16(FLEET_BATTLES)
    if (fleet != 0) {
        val fleetWon = ds.u16(FLEET_WON)
        s(0x8D94)
        if (fleetWon != 0) { s(0x8D99); n(ds.cwd(FLEET_WON)); s(0x8D9E) }
        s(0x8DB2)
        when {
            // E125..E12D: FE - FC + 1 == 0 (16-bit); E134..E13B: FC == FE.
            (fleetWon - fleet + 1) and 0xFFFF == 0 -> s(0x8DB8)
            fleet == fleetWon -> { s(0x8DC9); s(0x8DCC) }
            else -> { n(ds.cwd(FLEET_BATTLES) - ds.cwd(FLEET_WON)); s(0x8DCC) }
        }
        s(0x8DDB); n(ds.dword(SHIPS_LOST)); s(0x8DE7); n(ds.dword(SHIPS_SUNK)); s(0x8E05)
    }
    if (ds.u16(GAMES_HELD) != 0) {
        s(0x8E1F); n(ds.cwd(GAMES_HELD)); s(0x8E2E)
        if (ds.u16(RACES) != 0) n(ds.cwd(RACES)) else s(0x8E3F)
        s(0x8E42)
        if (ds.u16(RACES_WON) != 0) n(ds.cwd(RACES_WON)) else s(0x8E53)
        s(0x8E58)
    }
    s(0x8E5C); n(ds.dword(TRIBUTE_TOTAL)); s(0x8E6B); n(ds.dword(BETS)); s(0x8E81); n(ds.dword(PLUNDER)); s(0x8E98)
}

/**
 * `ov4:DF74`'s box (`E324..E3C9`): [text] laid out by `8C9F(text, 0x9F, 0x63, 1, 0)`, grown by 7, saved (`691B`),
 * bevelled in `DS:6346` (`3134`), the text in colour 0 centred from y1 + 7, the footer `[3E40]` in 15 at
 * y2 − (H + L) − 5; one input (`35F9`), then restored (`6973`). The pointer stays as the caller left it.
 */
suspend fun GameScheduler.careerBox(m: GameMachine, text: String) {
    val ds = m.ds
    val gfx = m.gfx
    val line = ds.u8(FONT_H) + ds.u8(FONT_L)
    val r = TextLayout.rect(gfx.font(), text, 0x9F, 0x63, 1, 0)
    val x1 = r[0] - 7; val y1 = r[1] - 7; val x2 = r[2] + 7; val y2 = r[3] + 7
    gfx.saveToBack(x1, y1, x2, y2)
    gfx.bevel(x1, y1, x2, y2, ds.u16(PANEL_COLOUR))
    ds.w16(TEXT_COLOUR, 0)
    val xc = (x1 + x2) / 2
    gfx.textCentred(text, xc, y1 + 7)
    ds.w16(TEXT_COLOUR, 0x0F)
    gfx.textCentred(ds.cstr(ds.u16(FOOTER)), xc, y2 - line - 5)
    waitClick(m)
    gfx.copyBack(x1, y1, x2, y2)
}

/**
 * `ov4:DF58`: hide the pointer (`1D19`); the career record and the known-world boxes ([careerBox], built in `AC60`);
 * the parade; `ov1:B9A1` the end credits: the menu frame, 18 pages of 0xD8 ticks (a key ends them), then always the
 * ides page, 0x168 ticks or a key. Every wait runs [creditsPoll] (the palette cycle). `DF58`'s first call, `5D73(0)`
 * (the song-0 preload), is left to Plan 4's [StrategicHooks.parade].
 */
suspend fun GameScheduler.victory(m: GameMachine, hooks: StrategicHooks) {
    val ds = m.ds
    m.cursor.hide()
    val career = careerText(ds)
    ds.strcpy(MESSAGE, career)
    careerBox(m, career)
    val known = ds.cstr(ds.u16(KNOWN_WORLD))
    ds.strcpy(MESSAGE, known)
    careerBox(m, known)
    with(hooks) { parade(m) }
    m.gfx.carvedFrame(0x54, 0x28, m.assets.mmenu)
    val poll = { creditsPoll(m) }
    for (i in 0 until END_PAGES) if (creditsPage(m, CREDITS + 4 * i, 0xD8, poll)) break
    creditsPage(m, IDES, 0x168, poll)
}
