package pl.pelotasplus.centurion.race

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.strategic.CAREER_RACES
import pl.pelotasplus.centurion.strategic.EMPTY_TEXT
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.FONT_H
import pl.pelotasplus.centurion.strategic.FONT_L
import pl.pelotasplus.centurion.strategic.GAMES_HELD
import pl.pelotasplus.centurion.strategic.MENU_ESC
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.PLACE_NAMES
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.addCapped
import pl.pelotasplus.centurion.strategic.drawMenu
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.provinceStats
import pl.pelotasplus.centurion.strategic.rankTalents
import pl.pelotasplus.centurion.strategic.runMenu
import pl.pelotasplus.centurion.strategic.showTalents
import pl.pelotasplus.centurion.strategic.strcpy
import pl.pelotasplus.centurion.strategic.subFloored
import pl.pelotasplus.centurion.strategic.unlightItem
import pl.pelotasplus.centurion.strategic.yesNo
import pl.pelotasplus.centurion.timing.GameScheduler

/** The player's chariot. */
private const val PLAYER = 3

/** The ground on VGA (`ov4:C356`). */
private const val RACE_GROUND = 0x11

private const val PLAYER_TOP = 0x64
private const val OPPONENT_TOP = 0x6E
private const val START_ACC = 0x4074
private const val START_ROW = 0x64
private const val LANE_WIDTH = 0x46

private const val BRIBE_COST = 10
private const val PHYSICIAN_COST = 30
private const val GODS_COST = 50
private const val MAX_BRIBES = 3
private const val MAX_BET = 100
private const val BET_STEP = 10

// Menu items, top to bottom; Esc is MENU_ESC.
private const val HEAVY = 2
private const val RACE_NOW = 0
private const val SKULDUGGERY = 1
private const val BET = 2
private const val BRIBE = 0
private const val PHYSICIAN = 1
private const val GODS = 2
private const val BET_MORE = 0
private const val BET_LESS = 1
private const val BET_LIMIT = 2
private const val DONE = 3

private fun GameMachine.raceMessage(i: Int) = ds.ptrStr(RACE_MSG_PTRS, i)

/**
 * `ov4:C2DE..C72D` after the loads: opponents, chariot, preparation, bet, gallery and the race screen. Null when the
 * player backs out: what was bought stays paid (Q-RACE-04), and the caller must leave `DS:154E` alone.
 * [drawStaticScreen] is `C5C4..C6C8`. The caller has hidden the pointer.
 */
suspend fun GameScheduler.racePrep(
    m: GameMachine,
    assets: RaceAssets,
    gallery: GalleryAssets,
    drawStaticScreen: () -> Unit,
): TrackTable? {
    val ds = m.ds
    ds.w16(RACE_FRAMES, 0)
    drawGround(m.gfx, assets)
    lineUp(ds, m.rng)
    for (i in 0 until PLAYER) drawCard(m.gfx, assets, i)
    ds.setRaceProv(PLAYER, 0)
    if (!chooseChariot(m, assets)) return leave(ds)
    drawGround(m.gfx, assets)
    setUpChariots(ds, m.rng)
    clearBets(ds)
    if (!prepare(m)) return leave(ds)

    val s = GameState(ds)
    s.treasury = (s.treasury - ds.u16(RACE_BET)) and 0xFFFF
    runGallery(m, gallery)
    drawStaticScreen()
    m.mouse.setPosition(160, 100)
    val track = buildTrackTable(ds)
    m.gfx.targetBack()
    ds.w16(FILL_COLOUR, RACE_GROUND)
    m.gfx.fill(0, 0x3D, 0x13F, 0xAA)
    m.gfx.targetScreen()
    ds.w16(CAREER_RACES, ds.u16(CAREER_RACES) + 1)
    ds.w16(GAMES_HELD, ds.u16(GAMES_HELD) + 1)
    return track
}

/** `ov4:C70F`; the race's own pictures and songs need no freeing here. */
private fun leave(ds: DsImage): TrackTable? {
    freeGallery(ds)
    return null
}

/** `ov4:C325..C373`, `C44D..C46D`. */
private fun drawGround(gfx: Gfx, assets: RaceAssets) {
    gfx.sprite(assets.circus, 0, 0)
    gfx.ds.w16(FILL_COLOUR, RACE_GROUND)
    gfx.fill(0, 0x3D, 0x13F, 0xC7)
}

/** `ov4:C376..C3AC`: all four are rolled, the player too, and only once a turn. */
private fun lineUp(ds: DsImage, rng: Rng) {
    val turn = GameState(ds).turn
    for (i in 0..PLAYER) {
        if (ds.u16(RACE_LAST_ROLL_TURN) != turn) rollOpponent(ds, rng, i)
        ds.setRaceAct(i, 0xFFFF)
        ds.setRaceRegen(i, ds.u16(RACE_FRAMES))
    }
    ds.w16(RACE_LAST_ROLL_TURN, turn)
}

/** `ov4:DA5A`: home (two may share one), chariot, temper (3 counts as 1) and skill. */
fun rollOpponent(ds: DsImage, rng: Rng, i: Int) {
    ds.setRaceProv(i, rng.next(27))
    ds.setRaceType(i, rng.next(3))
    val temper = rng.next(4)
    ds.w8(RACE_TEMPER + i, if (temper == 3) 1 else temper)
    ds.w8(RACE_SKILL + i, rng.next(11) + ds.u8(RACE_SKILL_BASE) - 5)
}

/** `ov4:CDCE`: chariot [i]'s card, in its colour: province, temper (not the player's), chariot. */
fun drawCard(gfx: Gfx, assets: RaceAssets, i: Int) {
    val ds = gfx.ds
    val x = ds.s16(RACE_CARD_XY + 4 * i)
    val y = ds.s16(RACE_CARD_XY + 4 * i + 2)
    gfx.bevel(x, y, x + 0x64, y + 0x50, ds.u16(PANEL_COLOUR))
    val centre = x + 0x32
    val line = ds.u8(FONT_H) + ds.u8(FONT_L) + 6
    val type = ds.raceType(i)
    ds.w16(TEXT_COLOUR, ds.u16(RACE_COLORS + 2 * i))
    gfx.textCentred(ds.ptrStr(PLACE_NAMES, ds.raceProv(i)), centre, y + 6)
    if (i != PLAYER) gfx.textCentred(ds.ptrStr(RACE_TEMPER_NAMES, ds.u8(RACE_TEMPER + i)), centre, y + line)
    gfx.textCentred(ds.ptrStr(RACE_TYPE_NAMES, type), centre, y + 0x50 - line)
    gfx.sprite(assets.race[ds.u8(T_CARD_SPRITE + type)], x + 0x21, y + 0x24)
}

/** `ov4:C3C0..C441`: false when the player leaves. */
private suspend fun GameScheduler.chooseChariot(m: GameMachine, assets: RaceAssets): Boolean {
    val ds = m.ds
    val s = GameState(ds)
    val menu = MenuDesc(ds, MENU_CHARIOT)
    m.gfx.drawMenu(menu, 2, m.assets)
    while (true) {
        val type = runMenu(m, menu, 0)
        m.gfx.unlightItem(menu, type)
        if (type > HEAVY) {
            if (yesNo(m, m.raceMessage(MSG_QUIT_PREP))) return false
            continue
        }
        val cost = ds.u8(T_COST + type)
        if (cost > s.treasury) {
            messageBox(m, m.raceMessage(MSG_NO_TALENTS))
            continue
        }
        ds.setRaceType(PLAYER, type)
        s.treasury -= cost
        ds.w16(FILL_COLOUR, RACE_GROUND)
        m.gfx.fill(6, 0x59, 0x9D, 0xC7)
        drawCard(m.gfx, assets, PLAYER)
        messageBox(m, ds.cstr(EMPTY_TEXT))
        return true
    }
}

/** `ov4:C470..C514`: a random rotation of the lanes, and every chariot at the start by its type. */
private fun setUpChariots(ds: DsImage, rng: Rng) {
    val lane = rng.next(4)
    for (i in 0..PLAYER) {
        val type = ds.raceType(i)
        val top = if (i == PLAYER) PLAYER_TOP else OPPONENT_TOP
        setChariotSprites(ds, i, type)
        ds.setRaceTop(i, top)
        ds.setRaceHorse(i, ds.u8(T_HORSE + type))
        ds.setRaceSpd(i, top / 3)
        ds.setRaceVel(i, top / 3)
        ds.setRaceSkid(i, 0)
        ds.setRaceCdmg(i, ds.u8(T_C + type))
        ds.setRaceLap(i, ds.u8(RACE_LEAD))
        ds.setRaceState(i, 0)
        ds.setRaceOrder(i, 0)
        ds.setRaceAcc(i, START_ACC)
        ds.setRaceWrk(i, 0)
        ds.setRaceFin(i, 0xFFFF)
        ds.setRaceLat(i, LANE_WIDTH * ((lane + i) and 3))
        ds.setRaceVy(i, START_ROW)
    }
}

/** `ov4:C517..C52C`. */
private fun clearBets(ds: DsImage) {
    ds.w16(RACE_AVAIL, GameState(ds).treasury)
    ds.w8(RACE_BRIBES, 0)
    ds.w16(RACE_BET, 0)
    ds.w16(RACE_GODS_DONE, 0)
    ds.w16(RACE_PHYS_DONE, 0)
}

/** `ov4:C53A`: the treasury less the bet, u16. */
private fun updateAvailable(ds: DsImage): Int {
    ds.w16(RACE_AVAIL, GameState(ds).treasury - ds.u16(RACE_BET))
    return ds.u16(RACE_AVAIL)
}

/** `ov4:C530..C5B7`: true for Race Now, false when the player leaves. */
private suspend fun GameScheduler.prepare(m: GameMachine): Boolean {
    val ds = m.ds
    val menu = MenuDesc(ds, MENU_PREP)
    while (true) {
        val available = updateAvailable(ds)
        rankTalents(m)
        provinceStats(m, 0)
        showTalents(m, available)
        m.gfx.drawMenu(menu, 1, m.assets)
        when (runMenu(m, menu, 0)) {
            RACE_NOW -> if (ds.u16(RACE_BET) != 0 || available == 0 || yesNo(m, ds.cstr(RACE_YESNO_BET))) return true
            SKULDUGGERY -> skulduggery(m)
            BET -> betting(m)
            else -> if (yesNo(m, m.raceMessage(MSG_QUIT_PREP))) return false
        }
    }
}

/**
 * `ov4:C730`: each fee is paid at once, out of what the bet leaves: meanwhile the treasury holds `DS:AABC`, so the
 * panel shows that. The price is tested before "once" and "all bribed" (Q-RACE-04).
 */
suspend fun GameScheduler.skulduggery(m: GameMachine) {
    val ds = m.ds
    val s = GameState(ds)
    val treasury = s.treasury
    var spent = 0
    fun pay(cost: Int) {
        s.treasury -= cost
        spent += cost
    }
    s.treasury = ds.u16(RACE_AVAIL)
    val menu = MenuDesc(ds, MENU_SKUL)
    m.gfx.drawMenu(menu, 1, m.assets)
    do {
        rankTalents(m)
        provinceStats(m, 0)
        val item = runMenu(m, menu, 0)
        when (item) {
            BRIBE -> when {
                s.treasury < BRIBE_COST -> messageBox(m, m.raceMessage(MSG_NO_TALENTS))
                ds.u8(RACE_BRIBES) >= MAX_BRIBES -> messageBox(m, ds.cstr(RACE_ALL_BRIBED))
                else -> {
                    pay(BRIBE_COST)
                    val i = ds.u8(RACE_BRIBES)
                    val text = m.raceMessage(MSG_OPPONENT + i) + m.raceMessage(MSG_BRIBED)
                    ds.strcpy(MESSAGE, text)
                    ds.setRaceTop(i, ds.raceTop(i) - m.rng.next(10))
                    ds.w8(RACE_BRIBES, i + 1)
                    messageBox(m, text)
                }
            }
            PHYSICIAN -> when {
                s.treasury < PHYSICIAN_COST -> messageBox(m, m.raceMessage(MSG_NO_TALENTS))
                ds.u16(RACE_PHYS_DONE) != 0 -> messageBox(m, m.raceMessage(MSG_ONLY_ONCE))
                else -> {
                    ds.w16(RACE_PHYS_DONE, 0xFFFF)
                    pay(PHYSICIAN_COST)
                    messageBox(m, m.raceMessage(MSG_PHYSICIAN))
                    ds.setRaceTop(PLAYER, ds.raceTop(PLAYER) + m.rng.next(10))
                }
            }
            GODS -> when {
                s.treasury < GODS_COST -> messageBox(m, m.raceMessage(MSG_NO_TALENTS))
                ds.u16(RACE_GODS_DONE) != 0 -> messageBox(m, m.raceMessage(MSG_ONLY_ONCE))
                else -> {
                    ds.w16(RACE_GODS_DONE, 0xFFFF)
                    pay(GODS_COST)
                    messageBox(m, m.raceMessage(MSG_GODS))
                    ds.setRaceHorse(PLAYER, ds.raceHorse(PLAYER) + m.rng.next(10) + 10)
                }
            }
        }
        m.gfx.unlightItem(menu, item)
    } while (item != DONE && item != MENU_ESC)
    ds.w16(RACE_AVAIL, s.treasury)
    s.treasury = (treasury - spent) and 0xFFFF
}

/** `ov4:C88E`: the bet moves in tens up to the lower of the treasury and 100; it is paid only by Race Now. */
suspend fun GameScheduler.betting(m: GameMachine) {
    val ds = m.ds
    val menu = MenuDesc(ds, MENU_BET)
    m.gfx.drawMenu(menu, 1, m.assets)
    var item = 0
    do {
        showTalents(m, updateAvailable(ds))
        val text = betText(ds)
        m.gfx.fill(0x0A, 0x96, 0x91, 0xB4)
        m.gfx.textCentred(text, 0x4E, 0x96)
        val limit = minOf(GameState(ds).treasury, MAX_BET)
        val bet = ds.u16(RACE_BET)
        item = runMenu(m, menu, item)
        when (item) {
            BET_MORE -> ds.w16(RACE_BET, addCapped(bet, BET_STEP, limit))
            BET_LESS -> ds.w16(RACE_BET, subFloored(bet, BET_STEP, 0))
            BET_LIMIT -> ds.w16(RACE_BET, limit)
        }
        m.gfx.unlightItem(menu, item)
    } while (item != DONE && item != MENU_ESC)
}

/** `ov4:C8B7..C91A`: "Your Bet: N Talents\nOdds: K to 1", built on the stack; `itoa` leaves N, then K in [MESSAGE]. */
private fun betText(ds: DsImage): String {
    fun itoa(n: Int) = n.toString().also { ds.strcpy(MESSAGE, it) }
    return ds.cstr(BET_YOURS) + itoa(ds.s16(RACE_BET)) +
        ds.cstr(BET_ODDS) + itoa(ds.u8(T_ODDS + ds.raceType(PLAYER))) + ds.cstr(BET_TO_ONE)
}
