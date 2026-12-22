package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage

/** A byte as the original's `cbw` sees it. */
internal fun s8(v: Int) = v.toByte().toInt()

/** `359B` / `5901` key byte. */
internal const val KEY = 0xC07F

/** Keypad bits held (`PcKeyboard`), last pressed bit, press counter. */
internal const val HELD = 0xA2
internal const val LAST = 0xA3
internal const val COUNTER = 0xA5

/** Map panel rects (x1, y1, x2, y2 words). */
internal const val END_TURN_RECT = 0x3C42
internal const val DATE_RECT = 0x3C4A

/** Current location / province (`DS:C080`). */
internal const val CURRENT = 0xC080

/** Font height and leading (`9B5C` / `9B5D`). */
internal const val FONT_H = 0x9B5C
internal const val FONT_L = 0x9B5D

/** Graphics colours: text, fill, panel face, ground. */
internal const val TEXT_COLOUR = 0x9B69
internal const val FILL_COLOUR = 0x9AFA
internal const val PANEL_COLOUR = 0x6346
internal const val GROUND_COLOUR = 0x6344

/** Shared `sprintf` buffer. */
internal const val MESSAGE = 0xAC60

/** `6738`'s Roman numeral buffer. */
internal const val ROMAN_BUF = 0xC072

/** `DS:3E40`: "Click to continue" (`3E2E`), or "Hit any key to continue" (`3E16`) without a mouse. */
internal const val FOOTER = 0x3E40

/** Legion / fleet pick lists. */
internal const val ACTIVE_LEGIONS = 0xA6AE
internal const val READY_LEGIONS = 0xA6AF
internal const val LEGIONS_HERE = 0xA6A2
internal const val FLEETS_ALIVE = 0xA6A1
internal const val READY_FLEETS = 0xA69C
internal const val FLEETS_HERE = 0xA69E
internal const val LIST_SHOWN = 0x1B90
internal const val LIST_RECT = 0x1B4C
internal const val PICK_MENU = 0x1B7E

/** Fleet list header line (`2DB2`, `2F5A`, `2FD6`). */
internal const val FLEET_HEADER = 0x1314

/** Empty slot / no location / no pick / dead fleet: the 0xFF byte the original tests against. */
internal const val NONE = 0xFF

/** 8 neighbour bytes per location, 0xFF = none. */
internal const val NEIGHBOURS = 0x50EC

/** Pointer tables. */
internal const val TYPE_NAMES = 0x1C64
internal const val FLEET_NAMES = 0x1100
internal const val PLACE_NAMES = 0x5222
internal const val COURAGE_NAMES = 0x7486

/** Legion and fleet status names (`DS:1B54[status]`). */
internal const val STATUS_NAMES = 0x1B54

/** Province status names (`DS:57B2[status]`) and mood words (`DS:5734[mood]`): province panel and Province List. */
internal const val PROVINCE_STATUS_NAMES = 0x57B2
internal const val MOOD_NAMES = 0x5734

/** Difficulty bytes (`048E..0491`) and their names table. */
internal const val LEVELS = 0x048E
internal const val LEVEL_NAMES = 0x0484

/** Legion tables by type: raise cost (u8), infantry and cavalry caps (u16). */
internal const val RAISE_COST = 0x1EC8
internal const val INFANTRY_CAP = 0x1AAC
internal const val CAVALRY_CAP = 0x1AB2

/** Short province names (" Ital"), legion names copy them. */
internal const val SHORT_NAMES = 0x1C2E

/** Men per ship by kind (u8). */
internal const val SHIP_MEN = 0x8EDE

/** "What type of ships?" (`2458`, `2A32`, mode 1) and the ships bought this visit by kind (u16, `26D0`). */
internal const val SHIP_MENU = 0x11DC
internal const val SHIPS_BOUGHT = 0x12D4

/** Fleets allowed by rank (u8): 0 0 1 1 2 2 3 3 3. */
internal const val FLEET_LIMIT = 0x5968

/** Box texts: "There are not enough recruits…", "You do not have enough talents…", "Legion is already at full strength". */
internal const val NO_RECRUITS = 0x1E98
internal const val NO_TALENTS = 0x1D6A
internal const val FULL_STRENGTH = 0x1E74

/** "You cannot command a\nCavalry Legion at this rank" / "… Consular Army …" (`3F97`, `412E` / `411E`). */
internal const val CAVALRY_RANK = 0x1D9E
internal const val CONSULAR_RANK = 0x1DD0

internal const val LEGION_SLOTS = 12

/** Foreign armies `DS:C112` 0..10 (`4B3F` stops at `C1B4`). */
internal const val ARMY_SLOTS = 11
internal const val ROME_FLEETS = 3

/** Foreign navies, fleet slots 3..5. */
internal val NAVIES = 3..5
internal const val SHIP_KINDS = 3

/** Games demand: show chance (s8, chani L1654/L1658), % chance a governor demands games (s8), the asking province (u8), Rome's demand flag (u16), the governor's demand flag (u16). */
internal const val SHOW_ODDS = 0x0ED4
internal const val DEMAND_CHANCE = 0x0ED5
internal const val DEMAND_PROVINCE = 0x0ED6
internal const val SHOW_DEMAND = 0x0ED8
internal const val DEMAND = 0x0EDA

/** Random events: done flags (u16 ×19), table (3 bytes each), text pointers. */
internal const val EVENTS_DONE = 0x0EDC
internal const val EVENT_TABLE = 0x0F02
internal const val EVENT_TEXTS = 0x0F48

/** Career counters (u32): enemy soldiers slain (`ov2:E583`), legionnaires killed (`ov2:E575`), enemy ships sunk (`ov5:B440`, `DEA4`), own ships sunk (`ov5:B42C`, `DDC4`). */
internal const val CAREER_ENEMY_LOST = 0xC082
internal const val CAREER_ROMAN_LOST = 0xC086
internal const val CAREER_SHIPS_SUNK = 0xC08A
internal const val CAREER_SHIPS_LOST = 0xC08E

/** Career fleet battle counters (u16): fought (`ov5:B155`) and won (`ov5:B618`). */
internal const val CAREER_FLEET_BATTLES = 0xC0FC
internal const val CAREER_FLEET_WON = 0xC0FE

/** Career counters: games sponsored (u16), talents in tribute (u32), chariot bets won (u32, `ov4:CB15`, `ov4:E2D6`), races entered & won (u16, `ov4:C6FE`/`CB2C`/`E222`/`E259`). */
internal const val GAMES_HELD = 0xC100
internal const val TRIBUTE_TOTAL = 0xC092
internal const val CAREER_BETS = 0xC096
internal const val CAREER_RACES = 0xC102
internal const val CAREER_RACES_WON = 0xC104

/** Turn of the last gladiator show (u16, `017f:34E7`, `ov3:B316`). */
internal const val LAST_SHOW = 0x154C

/** Turn of the last chariot race (u16, `017f:3484`, `ov4:D0A1`). */
internal const val LAST_RACE = 0x154E

/**
 * Land battles fought and won (u16 each, career; chani L1106: `DF24` bumps fought on every battle), the battle's Roman
 * commander (u8) and its enemy army record (`+02..+0D`, `ov2:DF24`).
 */
internal const val BATTLES_FOUGHT = 0xC0F8
internal const val BATTLES_WON = 0xC0FA
internal const val BATTLE_COMMANDER = 0xC28C
internal const val BATTLE_ENEMY = 0xC29A

/** Rank names (pointers), prestige thresholds (s16 ×8, `72E8`), legions allowed by rank (u8: 1 2 3 4 6 8 10 12 12). */
internal const val RANK_NAMES = 0x5972
internal const val RANK_THRESHOLDS = 0x594E
internal const val LEGION_LIMIT = 0x595E
internal const val MAX_PRESTIGE = 0x100

/** "Sic Transit Gloria Mundi…" box text. */
internal const val FALLEN = 0x017F

/** Invasion chance (u8) and the sea march weights (`[3D55 + location]`). */
internal const val INVASION_ODDS = 0x3D9C
internal const val SEA_WEIGHTS = 0x3D55

/** Invasion weights by era (u8 7×5), rebel odds by provinces held / 5 (u8 ×6), invaders' start and nation (u8 ×7). */
internal const val INVASION_WEIGHTS = 0x3D2E
internal const val REBEL_ODDS = 0x3D52
internal const val INVADER_STARTS = 0x3D58
internal const val INVADER_NATIONS = 0x3D60

/** Foreign navies by slot: ship kind (u16 ×3: 1, 2, 1) and ship cap (u16 ×3: 50, 100, 30). */
internal const val NAVY_KINDS = 0x3D90
internal const val NAVY_SHIPS = 0x3D96

/** All 8 bytes at `50EC + 8·loc`, 0xFF included. */
internal fun neighbours(ds: DsImage, loc: Int): List<Int> = List(8) { ds.u8(NEIGHBOURS + 8 * loc + it) }

/** C strcpy of [s] into `DS:at`. */
internal fun DsImage.strcpy(at: Int, s: CharSequence) {
    s.forEachIndexed { i, c -> w8(at + i, c.code) }
    w8(at + s.length, 0)
}

/** C `toupper` (`9DDC`; ctype `DS:A435` bit 2 is set for 'a'..'z' only). */
internal fun toUpper(c: Int) = if (c in 0x61..0x7A) c - 0x20 else c

/**
 * Negotiation tables by province (`602E`): rank and popularity to be heard, highest tribute accepted (u8 ×27); option
 * and matrix tables (u16 ×27); matrix row (u8 ×27).
 */
internal const val NEGO_RANK = 0x4092
internal const val NEGO_POPULARITY = 0x40AE
internal const val NEGO_ACCEPT = 0x40CA
internal const val NEGO_OPTIONS = 0x42EC
internal const val NEGO_MATRIX = 0x455A
internal const val NEGO_ROW = 0x4322

/** By option code (u8 ×62): action, matrix column; the player's line (u16 ×62, `61DD`). */
internal const val NEGO_ACTIONS = 0x40E6
internal const val NEGO_COLUMNS = 0x4124
internal const val NEGO_LINES = 0x4C92

/** By action: label pointer (u16 ×17), hotkey (u8 ×17). */
internal const val NEGO_LABELS = 0x4028
internal const val NEGO_HOTKEYS = 0x404A

/** The talk menu (count byte at `+0x0E` = `408E`) and its 3 items of 12 bytes. */
internal const val NEGO_MENU = 0x4080
internal const val NEGO_ITEMS = 0x405C

/** Leader names by province (u16 ×27). */
internal const val LEADER_NAMES = 0x5F1C

/** Career alliances (u16, `6251`). */
internal const val ALLIANCES = 0xC106

/** Option code that cuts the menu to two items (`6122`); first tribute action, Low (`61FB`). */
internal const val TWO_ITEMS = 0x3D
internal const val LOW = 14

/** Dialogue panel (`5AE4`): next line y (u16), quote byte (u8, NUL after it), scroll source rect (s16 x1, y1, x2, y2). */
internal const val TEXT_Y = 0xC1D8
internal const val QUOTE = 0x3E72
internal const val SCROLL_RECT = 0x3E74

/** The scroll rect's y1, written by each `5AE4` call (lh + 0x56). */
internal const val SCROLL_Y = SCROLL_RECT + 2

/** "" (`5AC2`'s blank line). */
internal const val EMPTY_TEXT = 0x3E02

/** Erase colour of `7CB2`'s prompt (u16, set to 0x10C by `ov1:B18A`). */
internal const val PROMPT_ERASE = 0x6348

/**
 * MNEGO names (`6570`): "textA.lzw" (letter at +4), "leaderA.cbm" (letter at +6), "scout.lzw", and the sprite-set
 * prefixes "love1", "love2", "tab".
 */
internal const val TEXT_NAME = 0x4EE4
internal const val LEADER_NAME = 0x4EEE
internal const val SCOUT_NAME = 0x5EA1
internal const val LOVE1_NAME = 0x4ED4
internal const val LOVE2_NAME = 0x4EDA
internal const val TAB_NAME = 0x4EE0

/**
 * Scouts' report (`7B56`): "The wealth of ", " is ", ", the army is ", " and the soldiers are known for their ";
 * ", the leader of ", ", offers a greeting:".
 */
internal const val SCOUT_WEALTH = 0x5EAB
internal const val SCOUT_IS = 0x5EBA
internal const val SCOUT_ARMY = 0x5EBF
internal const val SCOUT_COURAGE = 0x5ECE
internal const val LEADER_OF = 0x5EF5
internal const val GREETING = 0x5F06

/** Scouts' words (pointers ×4 each, read past the end unchecked): wealth, army, courage. */
internal const val WEALTH_WORDS = 0x5F52
internal const val ARMY_WORDS = 0x5F5A
internal const val COURAGE_WORDS = 0x5F62

/** Cleopatra's banquet (`62F9`, `630D`), guards (`639D`) texts, and `4852` / `48EF` sprite x positions (u8 ×28). */
internal const val BANQUET = 0x4DD4
internal const val TARRY = 0x4E28
internal const val GUARDS = 0x4D0C
internal const val LOVE_X = 0x3C26

/**
 * Save / Load strings and menu/clip descriptors (`762D..7B53`, `680F`):
 * version `"10A\0"` (`7AB2`), filename `"0.csv\0"` (`765E`, `7713`), menu titles (`77B2`, `7880`, `791E`),
 * 18-byte slot menu (`5BCC`, title ptr `+0x0C` = `5BD8`), clip rects (`77C3..77D0`, `792F..793C`, `680F`),
 * error boxes (`769B`, `76A0`, `7707`, `7776`), `"Untitled"` (`78D4`).
 */
internal const val SAVE_VERSION = 0x5B0E
internal const val SAVE_FILENAME = 0x5B12
internal const val SAVE_TITLE = 0x5B18
internal const val SAVE_DESC_TITLE = 0x5B30
internal const val LOAD_TITLE = 0x5B4A
internal const val SLOT_MENU = 0x5BCC
internal const val SLOT_CLIP = 0x5C42
internal const val CLIP_RECT = 0xC0DA
internal const val SCREEN_CLIP = 0x9AC0
internal const val SAVE_WRITE_ERR = 0x5C51
internal const val SAVE_CREATE_ERR = 0x5C72
internal const val LOAD_EMPTY_ERR = 0x5C95
internal const val LOAD_OPEN_ERR = 0x5CB4
internal const val UNTITLED = 0x5CDB

/**
 * Save / Load slot tables and scratch buffers:
 * 9 × 49-byte descriptions (`A6C0`, stride `0x31`; `77DC`, `786D`, `76FA`, `7ADD`),
 * 9 × 13-byte filenames (`A87A`, stride `0x0D`; `79B9`, `79D2`),
 * 48-byte save description chunk 1 (`A8F0`, len `0x30`; `785B`, `7871`, `78AC`),
 * 4-byte header read scratch (`A922..A925`; `7A9C`, `7AAE`; `A926` is a live Overlay 2 variable).
 */
internal const val SLOT_DESCS = 0xA6C0
internal const val SLOT_DESC_STRIDE = 0x31
internal const val SLOT_FILES = 0xA87A
internal const val SLOT_FILE_STRIDE = 0x0D
internal const val SAVE_DESC = 0xA8F0
internal const val SAVE_DESC_LEN = 0x30
internal const val SAVE_VER_BUF = 0xA922

/** Floppy-boot flag (u16; `1E02`, `763C`, `76D0`, `7B21`). */
internal const val FLOPPY_FLAG = 0x0698
