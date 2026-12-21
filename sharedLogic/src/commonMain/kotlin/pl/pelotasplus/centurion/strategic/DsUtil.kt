package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage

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

/** All 8 bytes at `50EC + 8·loc`, 0xFF included. */
internal fun neighbours(ds: DsImage, loc: Int): List<Int> = List(8) { ds.u8(NEIGHBOURS + 8 * loc + it) }

/** C strcpy of [s] into `DS:at`. */
internal fun DsImage.strcpy(at: Int, s: CharSequence) {
    s.forEachIndexed { i, c -> w8(at + i, c.code) }
    w8(at + s.length, 0)
}

/** C `toupper` (`9DDC`; ctype `DS:A435` bit 2 is set for 'a'..'z' only). */
internal fun toUpper(c: Int) = if (c in 0x61..0x7A) c - 0x20 else c
