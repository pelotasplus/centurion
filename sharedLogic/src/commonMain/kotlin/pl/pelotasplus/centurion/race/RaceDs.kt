package pl.pelotasplus.centurion.race

import pl.pelotasplus.centurion.state.DsImage

// Overlay 4 (ov4) chariot race and parade DS addresses and OVL0 tables (verified against centurion-listing.txt).
// Shared constants (LAST_RACE, GAMES_HELD, CAREER_BETS, CAREER_RACES, CAREER_RACES_WON, LEVELS, PLACE_NAMES, HELD,
// MESSAGE, EMPTY_TEXT, FONT_H, FONT_L, TEXT_COLOUR, FILL_COLOUR, PANEL_COLOUR, CLIP_RECT, SCREEN_CLIP) live in
// strategic/DsUtil.kt; treasury, turn, popularity and unrest in GameState.

/** Chariot records (4 × 18 bytes, `B(i) = C2BE + 12h * i`): 0 red, 1 green, 2 blue, 3 the player. */
internal const val RACE_CHARIOTS = 0xC2BE
internal const val CHARIOT_SIZE = 0x12

/** The player's chariot. */
internal const val PLAYER = 3

/** `CH_STATE` and `CH_ORDER` of a driver on the ground (`ov4:B366`). */
internal const val DOWN = 5

/** `CH_LAP` at the finish (`ov4:B3F0`). */
internal const val LAPS = 3

/** Colour of the ground on VGA (`ov4:B1AF`, `C356`, `DA3B`). */
internal const val RACE_GROUND = 0x11

// Record offsets. `+02` is never read or written by ov4.

/** Distance accumulator (u16; `ov4:B28D`), still racing (u16, 0 = out; `B22C`), laps (s8; `B2C4` `jle`). */
internal const val CH_ACC = 0x00
internal const val CH_ACT = 0x04
internal const val CH_LAP = 0x06

/** Home province and chariot type 0 light, 1 medium, 2 heavy (u8; `ov4:DA72`, `DA7F`). */
internal const val CH_PROV = 0x07
internal const val CH_TYPE = 0x08

/** Top speed, speed, speed through the turn (u8; `ov4:B56E` `jnb`, `B7A8` `jbe`, `B25C` `jbe`). */
internal const val CH_TOP = 0x09
internal const val CH_SPD = 0x0A
internal const val CH_VEL = 0x0B

/** Outward skid (s8; `ov4:D1EB` `cbw`, `D277` `jle`). */
internal const val CH_SKID = 0x0C

/** Driver state and this frame's order (u8, compared for equality only). */
internal const val CH_STATE = 0x0D
internal const val CH_ORDER = 0x0E

/** Chariot and horse condition (s8; `ov4:D55B` / `D5AD` `jle`, `D504` / `D4B2` `imul`, `D0EB` `cbw`). */
internal const val CH_CDMG = 0x0F
internal const val CH_HORSE = 0x10

/** Frames since the wreck (u8; `ov4:B72A` `jnb`). */
internal const val CH_WRK = 0x11

// DOS heap pointers. The port keeps the pictures in Kotlin; only the sheet pointer is used, as the base of node +4.

/** `MRACE/RACE` sheet (u16; `ov4:BC3B`), base of every tree node's sprite pointer. */
internal const val RACE_SHEET_PTR = 0xC2BC

/** 368-point track table (u16; `ov4:CBF9`). */
internal const val RACE_TRACK_PTR = 0xC308

/** `MRACE/MED` sheet (u16; `ov4:BC5D`); contacts can spill into it (Q-RACE-01). */
internal const val RACE_MED_PTR = 0xC352

// Race state.

/** Track positions 0..16Fh (u16, stride 4): `+4i` last frame's, `+4i+2` this frame's (`ov4:B1F1`, `B29F`). */
internal const val RACE_POS = 0xC30A

/** Finish frame (4 × u16, FFFFh = none; `ov4:B325`, `B44F`). */
internal const val RACE_FIN = 0xC31A

/** Frame counter (u16; `ov4:B19E`). */
internal const val RACE_FRAMES = 0xC322

/** Frame of the last whip or horse recovery (4 × u16; `ov4:B661`, `D105`), set to [RACE_FRAMES] (0) by the prep (`C3A0`). */
internal const val RACE_REGEN = 0xC324

/** Nonzero ends the race loop (u16; `ov4:D144`). */
internal const val RACE_OVER = 0xC32C

/** Panel redraw flags (u16): speed (`F_SPD`: ov4 only writes it, the speed bar is always drawn), horses, laps, chariot. */
internal const val F_SPD = 0xC32E
internal const val F_HORSE = 0xC330
internal const val F_LAPS = 0xC332
internal const val F_CDMG = 0xC36C

/** Lateral position 0..118h and row in the race view (s16, stride 4; `ov4:D20D`, `BB21`). */
internal const val RACE_LAT = 0xC334
internal const val RACE_VY = 0xC336

/** Contacts: 6 rects × 2 bytes, `10h | j` horses, `20h | j` chariot (`ov4:D6DE`, `D706`; overflow: Q-RACE-01). */
internal const val RACE_CONT = 0xC344

/** Laps done by the leader (s8, -1 at the start; `ov4:B2C1`, `D39C`). */
internal const val RACE_LEAD = 0xC350

/** Gallery pictures loaded (u16; `ov4:BDB4`). */
internal const val RACE_GALLERY_LOADED = 0xC364

/** Bet in talents (u16; `ov4:C5BA`). */
internal const val RACE_BET = 0xC366

/** Opponents' temper 0..2 (4 × u8; `ov4:DA9B`). */
internal const val RACE_TEMPER = 0xC368

/** `ov4:BAC5`'s last answer and whether any opponent is on screen (u16; `ov4:B334`, `B33E`). */
internal const val RACE_VIS = 0xAA76
internal const val RACE_OTHERS = 0xAAB4

/** 10 dust dots × (x u16, y s16, pattern u16; `ov4:B0E0`, `B14D`) and the speed remainder (u16; `B131`). */
internal const val RACE_DUST = 0xAA78
internal const val RACE_DUST_ACC = 0x83EA

/** Skulduggery done: physician, gods (u16), opponents bribed (u8; `ov4:C7E9`). */
internal const val RACE_PHYS_DONE = 0xAAB6
internal const val RACE_GODS_DONE = 0xAAB8
internal const val RACE_BRIBES = 0xAABA

/** Treasury less the bet (u16; `ov4:C53E`). */
internal const val RACE_AVAIL = 0xAABC

/** AI target speed and skill (4 × u8; `ov4:DD8C` `jnb`, `DC46`). */
internal const val RACE_AITGT = 0xAABE
internal const val RACE_SKILL = 0xAAC2

/** AI held order and frames left (4 × u8 each; `ov4:DBA9..DBBB`). */
internal const val HOLD_ORD = 0x8BA8
internal const val HOLD_N = 0x8BAC

/** Circus skill base 75..95 (s8: clamped with `jle` / `jge` at `ov4:CB8A`, `CB93`; saved). */
internal const val RACE_SKILL_BASE = 0x8BA6

/** Turn the opponents were last rolled (u16; `ov4:C382`). */
internal const val RACE_LAST_ROLL_TURN = 0x892E

/** Mouse position last frame (u16) and this frame's direction bits (u8; `ov4:CF01..CFE1`). */
internal const val MOUSE_PREV_X = 0x8A9A
internal const val MOUSE_PREV_Y = 0x8A9C
internal const val MOUSE_DIR_BITS = 0x8A9E

/** `ov4:DABA`'s local `[bp-12h]`, never initialised (u16; Q-RACE-03). */
internal const val RACE_STACK_GARBAGE = 0xCBAA

// Sprite trees: 12 nodes of 16 bytes per chariot, linked down from the root, the highest of the 12.

/** Roots (4 × u16: `813C`, `81FC`, `82BC`, `837C`). */
internal const val RACE_TREES = 0x83CC

/** Node fields: next, child, sprite pointer, frame offsets pointer, dx, dy (s8), visible (u16), frame count, frame, tick, ticks per frame (u8). */
internal const val NODE_NEXT = 0x00
internal const val NODE_CHILD = 0x02
internal const val NODE_SPRITE = 0x04
internal const val NODE_OFFS = 0x06
internal const val NODE_DX = 0x08
internal const val NODE_DY = 0x09
internal const val NODE_VISIBLE = 0x0A
internal const val NODE_FRAMES = 0x0C
internal const val NODE_FRAME = 0x0D
internal const val NODE_TICK = 0x0E
internal const val NODE_TICKS_PER_FRAME = 0x0F

/** Initial visible words (12 × u16) and sprite lists per chariot (4 × pointer to 12 × u8), in walk order (`ov4:BCA0`). */
internal const val RACE_NODE_VISIBLE = 0x83A4
internal const val RACE_SPRITE_SETS = 0x83BC

/** By chariot type: body and wreck sprite (u8), wreck frame offsets (pointer; `ov4:BBAD`). */
internal const val T_BODY_SPRITE = 0x83C4
internal const val T_WRECK_SPRITE = 0x83C8
internal const val T_WRECK_OFFS = 0x83E4

// OVL0 tables.

/** Race view and full screen clip rects (x1, y1, x2, y2: 4 × s16). */
internal const val RACE_VIEW_RECT = 0x83D4
internal const val RACE_FULL_RECT = 0x83DC

/**
 * The back buffer's clip rect (4 × s16): `017f:67E4` makes it `DS:C0DA`. The medics set it to the view (`ov4:D7B0`) and
 * back (`DA0D`).
 */
internal const val RACE_BACK_CLIP = 0xC1E4

/** Where `RACEEST.CBM` goes (x, y: 2 × s16; `ov4:BE55`). */
internal const val RACE_EST_POS = 0x840E

/** Parade pose thresholds (s8; `ov4:C1BD`), indexed past its 5 entries over [RACE_BRAZIER] and the text after it. */
internal const val PARADE_THRESH = 0x8412

/** Brazier frame 0..4 (u16; `ov4:C299`). */
internal const val RACE_BRAZIER = 0x8418

/** Colour by chariot (4 × u16; `ov4:B3FC`, `CE24`). */
internal const val RACE_COLORS = 0x87DE

/**
 * By chariot type (3 × u8): horses, ram chance %, odds to 1 (changed by results, saved), cost, `RACE` sprite on the
 * prep card (`ov4:CEA8`), chariot condition.
 */
internal const val T_HORSE = 0x87E6
internal const val T_RAM = 0x87EA
internal const val T_ODDS = 0x87EE
internal const val T_COST = 0x87F2
internal const val T_CARD_SPRITE = 0x87F6
internal const val T_C = 0x87FA

/** Chariot names by type and temper names (3 pointers each; `ov4:CE86`, `CE65`). */
internal const val RACE_TYPE_NAMES = 0x87FE
internal const val RACE_TEMPER_NAMES = 0x8804

/** "You Have Not Bet\nRace Anyway?" (`ov4:C58B`). */
internal const val RACE_YESNO_BET = 0x87BA

/**
 * 14 text pointers `880A..8824`: no talents, results by place (4, `880C`), quit prep?, failed to finish, opponent
 * names (3, `8818`), driver paid, physician, gods, only once.
 */
internal const val RACE_MSG_PTRS = 0x880A
internal const val MSG_NO_TALENTS = 0
internal const val MSG_PLACES = 1
internal const val MSG_QUIT_PREP = 5
internal const val MSG_FAILED = 6
internal const val MSG_OPPONENT = 7
internal const val MSG_BRIBED = 10
internal const val MSG_PHYSICIAN = 11
internal const val MSG_GODS = 12
internal const val MSG_ONLY_ONCE = 13

/** "All Opponents Bribed" (`ov4:C7A0`). */
internal const val RACE_ALL_BRIBED = 0x8930

/** "Your Bet: ", " Talents\nOdds: ", " to 1" (`ov4:C8B7`, `C8E0`, `C912`). */
internal const val BET_YOURS = 0x8945
internal const val BET_ODDS = 0x8950
internal const val BET_TO_ONE = 0x8960

/** 18-byte menu descriptors: chariot type, preparation, bet, skulduggery. */
internal const val MENU_CHARIOT = 0x88E6
internal const val MENU_PREP = 0x88F8
internal const val MENU_BET = 0x890A
internal const val MENU_SKUL = 0x891C

/** [RACE_SKILL_BASE] change by place (4 × s8; `ov4:CB59`). */
internal const val T_PLACE_S = 0x8966

/** Track waypoints (72 × (x, y) s16, x = -1 a gap; `ov4:CC19`). */
internal const val RACE_WAYPOINTS = 0x896A

/** Prep card corners (4 × (x, y) s16; `ov4:CDDF`). */
internal const val RACE_CARD_XY = 0x8A8A

/** Turn speed loss by lateral / 16 (20 × u8; `ov4:D234`). */
internal const val T_TURNLOSS = 0x8AA0

/** Contact rects (6), horse box and chariot box, relative to the chariot (4 × s16 each; `ov4:D676`, `D613`, `D639`). */
internal const val T_RECTS = 0x8AB4
internal const val T_HIT_H = 0x8AE4
internal const val T_HIT_C = 0x8AEC

/** Medics' two endings: `MED` frame (28 and 26 × u8) and offset (dx, dy s8) per step (`ov4:D753..D776`, `D904..D91E`). */
internal const val MED_SEQ0_FRAMES = 0x8B04
internal const val MED_SEQ1_FRAMES = 0x8B20
internal const val MED_SEQ0_XY = 0x8B3A
internal const val MED_SEQ1_XY = 0x8B72

/** "S", "H", "C" beside the panel's bars: 3 strings of 2 bytes, `87D8`, `87DA`, `87DC` (`ov4:C674..C692`). */
internal const val RACE_PANEL_LETTERS = 0x87D8

/** Dust pattern masks by rows left above the clip rect's last (16 × u16; `ov4:DE97`). */
internal const val DUST_CLIP_MASK = 0x8BB8

// Typed accessors; i = chariot 0..3.

private fun ch(i: Int, field: Int) = RACE_CHARIOTS + CHARIOT_SIZE * i + field

internal fun DsImage.raceAcc(i: Int): Int = u16(ch(i, CH_ACC))
internal fun DsImage.setRaceAcc(i: Int, v: Int) = w16(ch(i, CH_ACC), v)

internal fun DsImage.raceAct(i: Int): Int = u16(ch(i, CH_ACT))
internal fun DsImage.setRaceAct(i: Int, v: Int) = w16(ch(i, CH_ACT), v)

internal fun DsImage.raceLap(i: Int): Int = s8(ch(i, CH_LAP))
internal fun DsImage.setRaceLap(i: Int, v: Int) = w8(ch(i, CH_LAP), v)

internal fun DsImage.raceProv(i: Int): Int = u8(ch(i, CH_PROV))
internal fun DsImage.setRaceProv(i: Int, v: Int) = w8(ch(i, CH_PROV), v)

internal fun DsImage.raceType(i: Int): Int = u8(ch(i, CH_TYPE))
internal fun DsImage.setRaceType(i: Int, v: Int) = w8(ch(i, CH_TYPE), v)

internal fun DsImage.raceTop(i: Int): Int = u8(ch(i, CH_TOP))
internal fun DsImage.setRaceTop(i: Int, v: Int) = w8(ch(i, CH_TOP), v)

internal fun DsImage.raceSpd(i: Int): Int = u8(ch(i, CH_SPD))
internal fun DsImage.setRaceSpd(i: Int, v: Int) = w8(ch(i, CH_SPD), v)

internal fun DsImage.raceVel(i: Int): Int = u8(ch(i, CH_VEL))
internal fun DsImage.setRaceVel(i: Int, v: Int) = w8(ch(i, CH_VEL), v)

internal fun DsImage.raceSkid(i: Int): Int = s8(ch(i, CH_SKID))
internal fun DsImage.setRaceSkid(i: Int, v: Int) = w8(ch(i, CH_SKID), v)

internal fun DsImage.raceState(i: Int): Int = u8(ch(i, CH_STATE))
internal fun DsImage.setRaceState(i: Int, v: Int) = w8(ch(i, CH_STATE), v)

internal fun DsImage.raceOrder(i: Int): Int = u8(ch(i, CH_ORDER))
internal fun DsImage.setRaceOrder(i: Int, v: Int) = w8(ch(i, CH_ORDER), v)

internal fun DsImage.raceCdmg(i: Int): Int = s8(ch(i, CH_CDMG))
internal fun DsImage.setRaceCdmg(i: Int, v: Int) = w8(ch(i, CH_CDMG), v)

internal fun DsImage.raceHorse(i: Int): Int = s8(ch(i, CH_HORSE))
internal fun DsImage.setRaceHorse(i: Int, v: Int) = w8(ch(i, CH_HORSE), v)

internal fun DsImage.raceWrk(i: Int): Int = u8(ch(i, CH_WRK))
internal fun DsImage.setRaceWrk(i: Int, v: Int) = w8(ch(i, CH_WRK), v)

internal fun DsImage.racePrevPos(i: Int): Int = u16(RACE_POS + 4 * i)
internal fun DsImage.setRacePrevPos(i: Int, v: Int) = w16(RACE_POS + 4 * i, v)

internal fun DsImage.racePos(i: Int): Int = u16(RACE_POS + 4 * i + 2)
internal fun DsImage.setRacePos(i: Int, v: Int) = w16(RACE_POS + 4 * i + 2, v)

internal fun DsImage.raceFin(i: Int): Int = u16(RACE_FIN + 2 * i)
internal fun DsImage.setRaceFin(i: Int, v: Int) = w16(RACE_FIN + 2 * i, v)

internal fun DsImage.raceRegen(i: Int): Int = u16(RACE_REGEN + 2 * i)
internal fun DsImage.setRaceRegen(i: Int, v: Int) = w16(RACE_REGEN + 2 * i, v)

internal fun DsImage.raceLat(i: Int): Int = s16(RACE_LAT + 4 * i)
internal fun DsImage.setRaceLat(i: Int, v: Int) = w16(RACE_LAT + 4 * i, v)

internal fun DsImage.raceVy(i: Int): Int = s16(RACE_VY + 4 * i)
internal fun DsImage.setRaceVy(i: Int, v: Int) = w16(RACE_VY + 4 * i, v)
