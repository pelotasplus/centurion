package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.render.numberLeft
import pl.pelotasplus.centurion.render.numberRight
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.BATTLE_COMMANDER
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY
import pl.pelotasplus.centurion.strategic.LEADER_NAMES
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.PLACE_NAMES
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.romanNumeral
import pl.pelotasplus.centurion.strategic.strcpy
import pl.pelotasplus.centurion.text.TextLayout

// ov2:E3FA..E574 battle-report pointer table slots in OVL0 DGROUP (verified against centurion-listing.txt).
private const val REPORT_LOSS_OUTCOME = REPORT_STRS + 0x00 // 0x7AD4 -> "an\nignominious defeat for Rome\n\n"
private const val REPORT_WIN_OUTCOME = REPORT_STRS + 0x02  // 0x7AD6 -> "a\nglorious victory for Rome!\n\n"
private const val REPORT_WIN_TITLE = REPORT_STRS + 0x04    // 0x7AD8 -> "A Glorious Victory!"
private const val REPORT_LOSS_TITLE = REPORT_STRS + 0x06   // 0x7ADA -> "An Ignominious Defeat"
private const val REPORT_TITLE = REPORT_STRS + 0x08        // 0x7ADC
private const val REPORT_PIECES_START = REPORT_STRS + 0x0A // 0x7ADE (20 u16 pointers through 0x7B04)
private const val REPORT_LEGION_NAME = REPORT_STRS + 0x0E  // 0x7AE2
private const val REPORT_PLACE_NAME = REPORT_STRS + 0x12   // 0x7AE6
private const val REPORT_LEADER_NAME = REPORT_STRS + 0x16  // 0x7AEA
private const val REPORT_ENEMY_TACTIC = REPORT_STRS + 0x1A // 0x7AEE
private const val REPORT_PLAYER_TACTIC = REPORT_STRS + 0x1E // 0x7AF2
private const val REPORT_COMMANDER_NAME = REPORT_STRS + 0x22 // 0x7AF6
private const val REPORT_OUTCOME = REPORT_STRS + 0x26      // 0x7AFA
private const val REPORT_LEGION_NAME_2 = REPORT_STRS + 0x2A // 0x7AFE
private const val REPORT_PLACE_NAME_2 = REPORT_STRS + 0x2E // 0x7B02
private const val REPORT_PIECES_END = REPORT_STRS + 0x32   // 0x7B06 (exclusive)

private const val REPORT_CENTER_X = 0x9F
private const val REPORT_CENTER_Y = 0x63
private const val REPORT_PAD = 7
private const val REPORT_ROME_X = 0x78
private const val REPORT_ENEMY_X = 0xC4
private const val REPORT_CASUALTIES_Y = 0x8A
private const val REPORT_SURVIVORS_Y = 0x95

/**
 * `ov2:C00D..C02D`: patches the first 4 Choose Tactic menu item labels (`DS:[73D2]`, stride 12)
 * with the tactic name pointers for [playerFormation] from `DS:76F6`, leaving item 4 (`"Stand Fast"`) intact.
 */
fun patchTacticMenuLabels(ds: DsImage, playerFormation: Int) {
    val pf = playerFormation and 0xFF
    val items = ds.u16(TACTIC_ITEMS_PTR)
    for (i in 0 until 4) {
        val namePtr = ds.u16((TACTIC_RECORDS + 10 * (5 * pf + i)) and 0xFFFF)
        ds.w16((items + 12 * i) and 0xFFFF, namePtr)
    }
}

/**
 * `ov2:E3ED..E4AE`: formats the battle report text into `DS:AC60` ([MESSAGE]) by writing the legion's
 * Roman numeral to `DS:C072`, populating the dynamic pointer slots in `DS:7ADC..7B02`, and joining
 * `[7ADC]` followed by the 20 string pointers in `DS:7ADE..7B04`.
 */
fun buildBattleReportText(ds: DsImage, legion: Int, win: Boolean): String {
    romanNumeral(ds, GameState(ds).legionNumber(legion))

    val legionAddr = (GameState.LEGIONS + 20 * legion) and 0xFFFF
    ds.w16(REPORT_LEGION_NAME, legionAddr)

    val nation = ds.u16(BATTLE_ENEMY)
    val placePtr = ds.u16((PLACE_NAMES + 2 * nation) and 0xFFFF)
    val leaderPtr = ds.u16((LEADER_NAMES + 2 * nation) and 0xFFFF)
    ds.w16(REPORT_PLACE_NAME, placePtr)
    ds.w16(REPORT_LEADER_NAME, leaderPtr)

    val enemyTacPtr = ds.u16((TACTIC_RECORDS + 10 * (5 * ds.u8(ENEMY_FORMATION) + ds.u8(ENEMY_TACTIC))) and 0xFFFF)
    ds.w16(REPORT_ENEMY_TACTIC, enemyTacPtr)

    val playerTacPtr = ds.u16((TACTIC_RECORDS + 10 * (5 * ds.u8(PLAYER_FORMATION) + ds.u8(PLAYER_TACTIC))) and 0xFFFF)
    ds.w16(REPORT_PLAYER_TACTIC, playerTacPtr)

    val commanderPtr = ds.u16((GameState.COMMANDERS + 6 * ds.u8(BATTLE_COMMANDER)) and 0xFFFF)
    ds.w16(REPORT_COMMANDER_NAME, commanderPtr)

    if (win) {
        ds.w16(REPORT_TITLE, ds.u16(REPORT_WIN_TITLE))
        ds.w16(REPORT_OUTCOME, ds.u16(REPORT_WIN_OUTCOME))
    } else {
        ds.w16(REPORT_TITLE, ds.u16(REPORT_LOSS_TITLE))
        ds.w16(REPORT_OUTCOME, ds.u16(REPORT_LOSS_OUTCOME))
    }

    ds.w16(REPORT_LEGION_NAME_2, ds.u16(REPORT_LEGION_NAME))
    ds.w16(REPORT_PLACE_NAME_2, ds.u16(REPORT_PLACE_NAME))

    val txt = buildString {
        append(ds.cstr(ds.u16(REPORT_TITLE)))
        var ptr = REPORT_PIECES_START
        while (ptr < REPORT_PIECES_END) {
            append(ds.cstr(ds.u16(ptr)))
            ptr += 2
        }
    }
    ds.strcpy(MESSAGE, txt)
    return txt
}

/**
 * `ov2:E4B0..E574`: renders the bevelled battle report panel centred on `(0x9F, 0x63)` with text and
 * casualty/survivor numbers in colour `0` (`Q-LAND-05`: `result.enemySurvivors` omits elephants while
 * `result.enemyCasualties` includes them).
 */
fun drawBattleReport(gfx: Gfx, ds: DsImage, legion: Int, result: BattleResult) {
    val txt = buildBattleReportText(ds, legion, result.win)
    val font = gfx.font()
    val minW = TextLayout.measure(font, ds.cstr(ds.u16(REPORT_LOSS_OUTCOME)).substringBefore('\n'))
    val r = TextLayout.rect(font, txt, REPORT_CENTER_X, REPORT_CENTER_Y, 0, minW)
    val x1 = r[0] - REPORT_PAD
    val y1 = r[1] - REPORT_PAD
    val x2 = r[2] + REPORT_PAD
    val y2 = r[3] + REPORT_PAD

    ds.w16(TEXT_COLOUR, 0)
    gfx.bevel(x1, y1, x2, y2, ds.u16(PANEL_COLOUR))
    gfx.textCentred(txt, (x1 + x2) / 2, y1 + REPORT_PAD)

    gfx.numberRight((result.romanCasualties and 0xFFFF).toLong(), REPORT_ROME_X, REPORT_CASUALTIES_Y)
    gfx.numberLeft((result.enemyCasualties and 0xFFFF).toLong(), REPORT_ENEMY_X, REPORT_CASUALTIES_Y)
    gfx.numberRight((result.romanSurvivors and 0xFFFF).toLong(), REPORT_ROME_X, REPORT_SURVIVORS_Y)
    gfx.numberLeft((result.enemySurvivors and 0xFFFF).toLong(), REPORT_ENEMY_X, REPORT_SURVIVORS_Y)
}
