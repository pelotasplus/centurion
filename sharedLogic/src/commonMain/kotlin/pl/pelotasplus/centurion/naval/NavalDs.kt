package pl.pelotasplus.centurion.naval

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.strategic.LEVELS

// Overlay 5 (ov5) sea duel DS addresses and OVL0 read-only tables (verified against centurion-listing.txt).
// Shared constants (HELD, FONT_H, TEXT_COLOUR, FILL_COLOUR, PANEL_COLOUR, MESSAGE, NONE, FLEET_NAMES, PLACE_NAMES,
// SHIP_MEN, SHIP_KINDS, CAREER_ENEMY_LOST, CAREER_ROMAN_LOST, CAREER_SHIPS_SUNK, CAREER_SHIPS_LOST,
// CAREER_FLEET_BATTLES, CAREER_FLEET_WON) live in strategic/DsUtil.kt and are reused directly without duplication.

/** Sea difficulty byte (`DS:0491` = `LEVELS + 3`; `ov5:B1B5`, `B223`, `CA85`, `CBE8`, `CDCD`, `DAC9`, `DB1F`). */
internal const val NAVAL_DIFFICULTY = LEVELS + 3

// Live duel state (DS:C36E..C40F; side 0 = enemy/AI, side 1 = Rome/player).
// Note: player and ai fleet indices are Pascal stack args [bp+6] / [bp+4] of ov5:B12A, never stored in DS.

/** Boarding quality per side (2 × s8: `[0]` enemy `ov5:B1B2`, `[1]` Rome `ov5:B220`). */
internal const val NAVAL_RATE = 0xC36E

/** Opposite bearing `(bearing - 8) & 15` (u8; `ov5:B27A`). */
internal const val NAVAL_BEAR8 = 0xC370

/** Bearing from Rome to enemy `0..15` (u8; `ov5:B270`). */
internal const val NAVAL_BEAR = 0xC371

/** Ship X coordinates (2 × s16, stride 4: `[0]` enemy `C372`, `[1]` Rome `C376`). */
internal const val NAVAL_SHIP_X = 0xC372

/** Ship Y coordinates (2 × s16, stride 4: `[0]` enemy `C374`, `[1]` Rome `C378`). */
internal const val NAVAL_SHIP_Y = 0xC374

/** Flagship kind `0..2` per side (2 × u8: `[0]` enemy `C37A`, `[1]` Rome `C37B`). */
internal const val NAVAL_KIND = 0xC37A

/** HUD oar-change message timer (u8: set to `10` at `ov5:C48B`, decremented at `ov5:C81C`; `C37D` unused). */
internal const val NAVAL_HUDMSG = 0xC37C

/** Flagship crew per side (2 × u16: `[0]` enemy `C37E`, `[1]` Rome `C380`). */
internal const val NAVAL_CREW = 0xC37E

/** Distance between ships (u16; `ov5:B262`). */
internal const val NAVAL_DIST = 0xC382

/** Active rammer side `0` or `1` (u16: init `1` at `ov5:BEA1`, updated in `CFDD`, controls draw order in `B96A`). */
internal const val NAVAL_RAMMER = 0xC384

/** Next fleet-roll / boarding-roll delay (u16: init `0x00D8` = 216 at `ov5:BEA7`, reset at `B321`/`BBB8`/`BC2A`). */
internal const val NAVAL_ROLLT = 0xC386

/** Ship heading `0..15` per side (2 × u8: init `4` E enemy `C388`, `12` W Rome `C389` at `ov5:BE0F..BE14`). */
internal const val NAVAL_HEADING = 0xC388

/** Ship speed index `0..6` per side (2 × u8: init `DS:9818[5*kind + 1]` at `ov5:BE5A..BE75`). */
internal const val NAVAL_SPEED = 0xC38A

/** Oar setting `0..4` per side (2 × u8: init `1, 1` CRUISING SPEED at `ov5:BE52..BE57`). */
internal const val NAVAL_OAR = 0xC38C

/** Flagship hull integrity per side (2 × u8: init `DS:8EE2[kind]` at `ov5:BDE1..BDF6`; signed test in `C72D`/`C778`). */
internal const val NAVAL_HULL = 0xC38E

/** Oar animation frame `0..6` per side (2 × u8: init `6, 6` at `ov5:BE19..BE1E`). */
internal const val NAVAL_OAR_FRAME = 0xC390

/** Fire-pot state per side (2 × u8: `0` none, `0xFF` flying, `1` splash; init `0, 0` at `ov5:BE95..BE98`). */
internal const val NAVAL_POT = 0xC392

/** Pending oar delta per side (2 × s8: `[0]` AI, `[1]` player; init `0, 0` at `ov5:BE89..BE8C`). */
internal const val NAVAL_POAR = 0xC394

/** Pending turn delta per side (2 × s8: `[0]` AI, `[1]` player; init `0, 0` at `ov5:BE8F..BE92`). */
internal const val NAVAL_PTURN = 0xC396

/** Fractional X movement accumulators (2 × s16, stride 4: `[0]` `C398`, `[1]` `C39C`; init from `DS:56FE`). */
internal const val NAVAL_ACC_X = 0xC398

/** Fractional Y movement accumulators (2 × s16, stride 4: `[0]` `C39A`, `[1]` `C39E`; init from `DS:5700`). */
internal const val NAVAL_ACC_Y = 0xC39A

/** Burning countdown timer per side (2 × u8: init `0, 0` at `ov5:BE7A..BE7D`). */
internal const val NAVAL_BURNING = 0xC3A0

// DOS heap pointers at C3A2..C3A9 (hulls, oars1/2), C3AC..C3AF (SMOK, BOMBS), C3B0..C3B9 (COLLIDE ptrs),
// and C3BC..C3BD (FLAG) are ignored in parity comparisons.

/** Grapple attempt timer per side (2 × u8: init `0, 0` at `ov5:BE80..BE83`; `C3AA` never set per `Q-NAVAL-08`, `C3AB` set to `20`). */
internal const val NAVAL_GRAPPLE_REQ = 0xC3AA

/** Arrow volley state per side (2 × u8: `0` none, `0xFF` flying; init `0, 0` at `ov5:BE9B..BE9E`). */
internal const val NAVAL_ARROW = 0xC3BA

/** Roman fleet-roll ship-loss remainders by ship kind `0..2` (3 × u16 = 6 bytes `C3BE..C3C3`, zeroed at `ov5:BDB8`). */
internal const val NAVAL_LOSS_REM = 0xC3BE

// Projectile state (DS:C3C4..C3EF).

internal const val NAVAL_ARANGE = 0xC3C4
internal const val NAVAL_PRANGE = 0xC3C8
internal const val NAVAL_PHEAD = 0xC3CC
internal const val NAVAL_AHEAD = 0xC3CE
internal const val NAVAL_PX = 0xC3D0
internal const val NAVAL_PY = 0xC3D2
internal const val NAVAL_AX = 0xC3D8
internal const val NAVAL_AY = 0xC3DA
internal const val NAVAL_PXACC = 0xC3E0
internal const val NAVAL_PYACC = 0xC3E2
internal const val NAVAL_AXACC = 0xC3E8
internal const val NAVAL_AYACC = 0xC3EA

/** Ship bounding rectangles `(x1, y1, x2, y2)` per side (2 × 8B = `C3F0..C3FF`, written by `ov5:CF7F`). */
internal const val NAVAL_SHIP_RECTS = 0xC3F0

// Fleet-roll and HUD counters (DS:C400..C40B).

internal const val LOST_AI = 0xC400
internal const val LOST_PL = 0xC402
internal const val SHIPS_PL = 0xC404
internal const val SHIPS_AI = 0xC406
internal const val MEN_PL = 0xC408
internal const val MEN_AI = 0xC40A

// Animation frame globals (OVL0.OVL).

/** Fire-pot/splash animation frame per side (2 × u8; `ov5:CB7A`, `CC55`). */
internal const val NAVAL_POT_FRAME = 0x98BE

/** Fire animation frame per side (2 × u8; `ov5:CD4B`). */
internal const val NAVAL_BURN_FRAME = 0x98E0

// Sinking & sharks (DS:AAC6..AACF; note [0] = Rome, [1] = enemy!).

/** Shark animation frame (2 × u8: `[0]` Rome `AAC6`, `[1]` enemy `AAC7`; `ov5:D6C7`, `D730`, `D89B`). */
internal const val SHARK_FRAME = 0xAAC6

/** Shark X coordinate (2 × s16: `AAC8` Rome, `AACA` enemy; `ov5:D6AB`, `D718`, `D8A2`). */
internal const val SHARK_X = 0xAAC8

/** Shark Y coordinate (2 × s16: `AACC` Rome, `AACE` enemy; `ov5:D6C2`, `D72B`). */
internal const val SHARK_Y = 0xAACC

// Water DAC cycling (DS:9762..97B9, DS:9812..9817; persists across duels per Q-NAVAL-07).

/** Water DAC palette indices (11 × u16: 6 in group 1 `9762..976C`, 5 in group 2 `976E..9776`; `ov5:C205`, `C249`). */
internal const val WATER_DAC_INDICES = 0x9762

/** Water DAC static RGB triples (11 × 3 × u16: 6 triples `9778..979B`, 5 triples `979C..97B9`; `ov5:C1BB`). */
internal const val WATER_DAC_RGB = 0x9778

/** Last water DAC cycle PIT tick (u32, persists across duels; `ov5:C1BD..C1DB`). */
internal const val WATER_CYCLE_LAST = 0x9812

/** Water DAC cycle phase 1 (`0..5`, u8, persists across duels; `ov5:C1DE..C1EC`). */
internal const val WATER_CYCLE_PHASE1 = 0x9816

/** Water DAC cycle phase 2 (`0..4`, u8, persists across duels; `ov5:C1EE..C1FC`). */
internal const val WATER_CYCLE_PHASE2 = 0x9817

/** Back-buffer clip bottom `y2` word (`DS:C1DA + 16`; `ov5:B242`, `C722`, `C83D`, `DCDD`, `DD21`, `B64F`). */
internal const val BACK_CLIP_Y2 = 0xC1EA

// OVL0.OVL read-only tables (read directly from DS, never duplicated).

/** Zero-initialized `(x, y)` accumulator template (`2 × u16`; `ov5:BE3D..BE4E`). */
internal const val NAVAL_ACC_INIT = 0x56FE

/** Base hull by ship kind (3 × u8: `30, 45, 60`; `ov5:BDE7`, `BDF2`). */
internal const val NAVAL_BASE_HULL = 0x8EE2

/** Enemy boarding rate modifier by sea difficulty (4 × s8: `-5, -2, 0, 5`; `ov5:B1BB`). */
internal const val NAVAL_RATE_MOD_ENEMY = 0x8EE6

/** Roman boarding rate modifier by sea difficulty (4 × s8: `5, 3, 0, -5`; `ov5:B229`). */
internal const val NAVAL_RATE_MOD_ROME = 0x8EEA

/** Result message string pointer template (`DS:934A..9359`, 8 × u16). */
internal const val NAVAL_RESULT_PTRS = 0x934A

// Result message flagship & fleet outcome paragraph addresses in OVL0 (`ov5:B5BE..B649`).
internal const val NAVAL_RESULT_FLAG_ENEMY_SUNK = 0x8EEE
internal const val NAVAL_RESULT_FLAG_ROME_SUNK = 0x8F52
internal const val NAVAL_RESULT_FLAG_BOTH_SUNK = 0x8F96
internal const val NAVAL_RESULT_FLAG_ENEMY_FLED = 0x8FF2
internal const val NAVAL_RESULT_FLEET_WON_ENEMY_FLED = 0x904C
internal const val NAVAL_RESULT_FLEET_LOST_ENEMY_FLED = 0x90B0
internal const val NAVAL_RESULT_FLEET_WON_FLAG_SUNK = 0x9104
internal const val NAVAL_RESULT_FLEET_LOST_FLAG_SUNK = 0x913C
internal const val NAVAL_RESULT_FLEET_WON_FLAG_OK = 0x9198
internal const val NAVAL_RESULT_FLEET_LOST_FLAG_OK = 0x9220
internal const val NAVAL_RESULT_FLEET_BOTH_LOST = 0x92B2
internal const val NAVAL_RESULT_FLEET_RETREAT = 0x9318

/** `"The tides of battle sweep\nyour flag ships apart.\nDo you wish to re-engage?"` (`ov5:B3B4`). */
internal const val NAVAL_TIDES_PROMPT = 0x935A

/** AI steering tables by relative bearing / heading (`DS:93A6..93E5`; `ov5:B70B..B791`). */
internal const val NAVAL_TURN_BY_REL = 0x93A6
internal const val NAVAL_FINE_X = 0x93B6
internal const val NAVAL_FINE_Y = 0x93C6
internal const val NAVAL_FINE_TURN = 0x93D6

/** Oar sprite base index by heading (`16 × s8`, multiples of 7; `ov5:B911`, `D998`). */
internal const val NAVAL_OAR_BASE_BY_HEADING = 0x93E6

/** Ship movement step (`7 × s8`) and tick period (`7 × u8`) by speed `0..6` (`ov5:B819`, `B848`). */
internal const val NAVAL_STEP = 0x93F6
internal const val NAVAL_PERIOD = 0x93FE

/** Boarding bit masks (`2 × u8`; `ov5:BB76`) and hook geometry/frame tables (`DS:95D4..96C3`). */
internal const val NAVAL_BOARD_BITS = 0x95D2
internal const val NAVAL_HOOK_FRAME_1 = 0x95D4
internal const val NAVAL_HOOK_FRAME_2 = 0x95E4
internal const val NAVAL_HOOK_X_1 = 0x95F4
internal const val NAVAL_HOOK_Y_1 = 0x9624
internal const val NAVAL_HOOK_X_2 = 0x9654
internal const val NAVAL_HOOK_Y_2 = 0x9684
internal const val NAVAL_HOOK_TIP_X = 0x96B4
internal const val NAVAL_HOOK_TIP_Y = 0x96BC

/** Boarding outcome text pointer table (`DS:96C4..96D3`). */
internal const val NAVAL_BOARD_TEXTS = 0x96C4

/** Song numbers by oar setting `0..4` (`5 × u8`: `[0, 13, 14, 15, 16]`; `ov5:C0E9`, `C4B4`). */
internal const val NAVAL_SONGS = 0x9704

/** Initial ship positions (`4 × s16`: Rome `(280, 160)` at `971A..971C`, enemy `(40, 40)` at `971E..9720`; `ov5:BE21..BE39`). */
internal const val NAVAL_START_POS = 0x971A

/** Flagship kind name pointers (`3 × u16`: `"Trireme"`, `"Quinquereme"`, `"Galleon"`; `ov5:C2AC`). */
internal const val NAVAL_FLAGSHIP_NAMES = 0x9722

/** Flagship kind hotkeys (`3 × u8`: `'T'`, `'Q'`, `'G'`; `ov5:C2B5`). */
internal const val NAVAL_FLAGSHIP_HOTKEYS = 0x9728

/** Flagship menu items (`3 × 12B`, `DS:972C..974F`; `ov5:C285`). */
internal const val NAVAL_FLAGSHIP_ITEMS = 0x972C

/** Flagship menu descriptor (`18B`, `DS:9750..9761`: `y2` at `9756`, `count` at `975E`; `ov5:C2CB..C2F8`). */
internal const val NAVAL_FLAGSHIP_MENU = 0x9750

/** HUD `"SHIPS"` label (`ov5:BF0C`) and `"MEN"` label (`ov5:C7E7`). */
internal const val NAVAL_HUD_SHIPS_LABEL = 0x97BA
internal const val NAVAL_HUD_MEN_LABEL = 0x98BA

/** Speed table (`3 × 5 × u8`: `5*kind + oar`; `ov5:BE62`, `C4AD`), turn & oar cooldowns (`3 × u8`; `C3F0`, `C43F`). */
internal const val NAVAL_SPEED_TABLE = 0x9818
internal const val NAVAL_TURN_COOLDOWN = 0x9828
internal const val NAVAL_OAR_COOLDOWN = 0x982C

/** Oar speed HUD text pointers (`5 × u16`: `"STOPPED"`..`"RAMMING SPEED"`; `ov5:C828`). */
internal const val NAVAL_OAR_TEXTS = 0x9870

/** Fixed-point sin and cos tables (`16 × s16` each; `ov5:B852`, `B87A`, `C68E`, `C6AE`). */
internal const val NAVAL_SIN = 0x987A
internal const val NAVAL_COS = 0x989A

/** Fire-pot damage and arrow hit odds by sea difficulty (`4 × u8` each; `ov5:CA85`, `CA91`, `CBE8`, `CBF4`). */
internal const val NAVAL_POT_DMG_ENEMY = 0x98C0
internal const val NAVAL_POT_DMG_ROME = 0x98C4
internal const val NAVAL_ARROW_ODDS_ENEMY = 0x98C8
internal const val NAVAL_ARROW_ODDS_ROME = 0x98CC

/** Fire-pot lead divisor (`16 × s8`), collision circle bases (`16 × u8`, `3 × u8`), and arrow target circle tables. */
internal const val NAVAL_POT_LEAD_DIV = 0x98D0
internal const val NAVAL_CIRCLE_BASE_H = 0x98E2
internal const val NAVAL_CIRCLE_BASE_KIND = 0x98F2
internal const val NAVAL_ARROW_CIRCLE_X = 0x98F6
internal const val NAVAL_ARROW_CIRCLE_Y = 0x9906
internal const val NAVAL_ARROW_CIRCLE_R = 0x9916

/** Arena edge bits and outward headings (`DS:9926..992B`). */
internal const val NAVAL_EDGE_BITS = 0x9926
internal const val NAVAL_EDGE_OUTWARD_NEG = 0x9928
internal const val NAVAL_EDGE_OUTWARD_POS = 0x992A

/** Wreck bounding boxes (`3 × 4 × s16`), sinking frame counts (`3 × u16`: `[22, 27, 24]`), and survivor nudges. */
internal const val NAVAL_WRECK_RECTS = 0x9932
internal const val NAVAL_SINK_FRAMES = 0x994A
internal const val NAVAL_NUDGE_X = 0x9958
internal const val NAVAL_NUDGE_Y = 0x9968

/** Fleet-roll probability / ram-power tables (`DS:99BC..99D7`; `ov5:B6A0`, `CDCD`, `DAC9`, `DB1F`). */
internal const val NAVAL_ROLL_WITH_FLAGSHIP = 0x99BC
internal const val NAVAL_ROLL_NO_FLAGSHIP = 0x99C8
internal const val NAVAL_FLAGSHIP_EXTRA_ROLLS = 0x99D4

// Typed DS accessors for sea duel state (side 0 = enemy, side 1 = Rome).

internal fun DsImage.navalRate(side: Int): Int = s8(NAVAL_RATE + side)
internal fun DsImage.setNavalRate(side: Int, v: Int) = w8(NAVAL_RATE + side, v)

internal fun DsImage.navalShipX(side: Int): Int = s16(NAVAL_SHIP_X + 4 * side)
internal fun DsImage.setNavalShipX(side: Int, v: Int) = w16(NAVAL_SHIP_X + 4 * side, v)

internal fun DsImage.navalShipY(side: Int): Int = s16(NAVAL_SHIP_Y + 4 * side)
internal fun DsImage.setNavalShipY(side: Int, v: Int) = w16(NAVAL_SHIP_Y + 4 * side, v)

internal fun DsImage.navalKind(side: Int): Int = u8(NAVAL_KIND + side)
internal fun DsImage.setNavalKind(side: Int, v: Int) = w8(NAVAL_KIND + side, v)

internal fun DsImage.navalCrew(side: Int): Int = u16(NAVAL_CREW + 2 * side)
internal fun DsImage.setNavalCrew(side: Int, v: Int) = w16(NAVAL_CREW + 2 * side, v)

internal fun DsImage.navalHeading(side: Int): Int = u8(NAVAL_HEADING + side)
internal fun DsImage.setNavalHeading(side: Int, v: Int) = w8(NAVAL_HEADING + side, v)

internal fun DsImage.navalSpeed(side: Int): Int = u8(NAVAL_SPEED + side)
internal fun DsImage.setNavalSpeed(side: Int, v: Int) = w8(NAVAL_SPEED + side, v)

internal fun DsImage.navalOar(side: Int): Int = u8(NAVAL_OAR + side)
internal fun DsImage.setNavalOar(side: Int, v: Int) = w8(NAVAL_OAR + side, v)

internal fun DsImage.navalHull(side: Int): Int = u8(NAVAL_HULL + side)
internal fun DsImage.navalHullSigned(side: Int): Int = s8(NAVAL_HULL + side)
internal fun DsImage.setNavalHull(side: Int, v: Int) = w8(NAVAL_HULL + side, v)

internal fun DsImage.navalOarFrame(side: Int): Int = u8(NAVAL_OAR_FRAME + side)
internal fun DsImage.setNavalOarFrame(side: Int, v: Int) = w8(NAVAL_OAR_FRAME + side, v)

internal fun DsImage.navalPot(side: Int): Int = u8(NAVAL_POT + side)
internal fun DsImage.setNavalPot(side: Int, v: Int) = w8(NAVAL_POT + side, v)

internal fun DsImage.navalPoar(side: Int): Int = s8(NAVAL_POAR + side)
internal fun DsImage.setNavalPoar(side: Int, v: Int) = w8(NAVAL_POAR + side, v)

internal fun DsImage.navalPturn(side: Int): Int = s8(NAVAL_PTURN + side)
internal fun DsImage.setNavalPturn(side: Int, v: Int) = w8(NAVAL_PTURN + side, v)

internal fun DsImage.navalAccX(side: Int): Int = s16(NAVAL_ACC_X + 4 * side)
internal fun DsImage.setNavalAccX(side: Int, v: Int) = w16(NAVAL_ACC_X + 4 * side, v)

internal fun DsImage.navalAccY(side: Int): Int = s16(NAVAL_ACC_Y + 4 * side)
internal fun DsImage.setNavalAccY(side: Int, v: Int) = w16(NAVAL_ACC_Y + 4 * side, v)

internal fun DsImage.navalBurning(side: Int): Int = u8(NAVAL_BURNING + side)
internal fun DsImage.setNavalBurning(side: Int, v: Int) = w8(NAVAL_BURNING + side, v)

internal fun DsImage.navalGrappleReq(side: Int): Int = u8(NAVAL_GRAPPLE_REQ + side)
internal fun DsImage.setNavalGrappleReq(side: Int, v: Int) = w8(NAVAL_GRAPPLE_REQ + side, v)

internal fun DsImage.navalArrow(side: Int): Int = u8(NAVAL_ARROW + side)
internal fun DsImage.setNavalArrow(side: Int, v: Int) = w8(NAVAL_ARROW + side, v)

internal fun DsImage.navalLossRem(kind: Int): Int = u16(NAVAL_LOSS_REM + 2 * kind)
internal fun DsImage.setNavalLossRem(kind: Int, v: Int) = w16(NAVAL_LOSS_REM + 2 * kind, v)

internal fun DsImage.navalShipRect(side: Int): List<Int> {
    val base = NAVAL_SHIP_RECTS + 8 * side
    return listOf(s16(base), s16(base + 2), s16(base + 4), s16(base + 6))
}

internal fun DsImage.setNavalShipRect(side: Int, x1: Int, y1: Int, x2: Int, y2: Int) {
    val base = NAVAL_SHIP_RECTS + 8 * side
    w16(base, x1)
    w16(base + 2, y1)
    w16(base + 4, x2)
    w16(base + 6, y2)
}
